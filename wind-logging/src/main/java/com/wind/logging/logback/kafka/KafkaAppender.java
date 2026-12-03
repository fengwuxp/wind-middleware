package com.wind.logging.logback.kafka;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggerContextListener;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.spi.AppenderAttachableImpl;
import ch.qos.logback.core.spi.DeferredProcessingAware;
import ch.qos.logback.core.util.ReentryGuard;
import ch.qos.logback.core.util.ReentryGuardFactory;
import ch.qos.logback.core.util.SimpleTimeBasedGuard;
import com.wind.logging.logback.kafka.delivery.FailedDeliveryCallback;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.serialization.ByteArraySerializer;

import java.util.HashMap;
import java.util.Iterator;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 将原始日志事件编码为 Kafka 记录，并管理本 Appender 拥有的 Producer 与失败输出。
 * Encoder、分区键及发送策略保持可配置；异步排队由外层 Appender 或 Producer 负责。
 * <p>
 * Kafka 自身的日志不进入本输出，避免客户端诊断再次触发客户端发送；其他 Appender 的路由不受影响。
 * 同线程处理过程中再次进入本 Appender 的日志也被跳过，防止自定义工厂、策略或失败处理重入。
 * 收到非空发送失败原因时限频报告 Logback Status，不依赖是否挂接失败 Appender；Status 不等同于外部告警。
 * 自建延迟处理事件须满足其准备契约；手动构造 LoggingEvent 时应提供 LoggerContext 或 MDC 快照。
 * 本组件不提供持久补投、业务事务一致性或端到端恰好一次保证。
 *
 * @param <E> 原始事件类型，继续传给用户的 Encoder、策略和失败 Appender
 * @author wuxp
 */
public class KafkaAppender<E> extends KafkaAppenderConfig<E> {

    private static final String KAFKA_APPENDER_ENABLED_KEY = "spring.logging.logback.kafka-appender.enabled";

    private static final String KAFKA_LOGGER_PREFIX = "org.apache.kafka";

    private final boolean enabled = isEnabled();

    // 重启仍复用同一线程保护，旧调用栈恢复后不能借新 guard 再次进入当前输出。
    private final ReentryGuard reentryGuard = ReentryGuardFactory.makeGuard(ReentryGuardFactory.GuardType.THREAD_LOCAL);

    // 启停状态与当前代次一起切换；不能仅依靠原子引用保护这组操作。
    private final Object lifecycleLock = new Object();
    private final AtomicReference<ProducerLifecycle> producerLifecycle = new AtomicReference<>();
    private final AppenderAttachableImpl<E> aai = new AppenderAttachableImpl<>();

    // 复用 Logback 默认诊断窗口（当前为每 30 分钟最多两次），只限诊断，不限制失败事件分发。
    private final SimpleTimeBasedGuard deliveryFailureStatusGuard = new SimpleTimeBasedGuard();
    private final FailedDeliveryCallback<E> failedDeliveryCallback = this::onFailedDelivery;

    private final LoggerContextListener fallbackLifecycleListener = new LoggerContextListener() {
        @Override
        public boolean isResetResistant() {
            return false;
        }

        @Override
        public void onStart(LoggerContext loggerContext) {
        }

        @Override
        public void onReset(LoggerContext loggerContext) {
            stopFallbackAppenders();
        }

        @Override
        public void onStop(LoggerContext loggerContext) {
            stopFallbackAppenders();
        }

        @Override
        public void onLevelChange(Logger logger, Level level) {
        }
    };

    public KafkaAppender() {
        // 编码器默认输出字节；保留调用方通过 producerConfig 覆盖序列化器的既有能力。
        addProducerConfigValue(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class.getName());
        addProducerConfigValue(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class.getName());
    }

    @Override
    public void doAppend(E e) {
        if (!enabled) {
            return;
        }
        if (e instanceof ILoggingEvent event) {
            String loggerName = event.getLoggerName();
            if (KAFKA_LOGGER_PREFIX.equals(loggerName)
                    || (loggerName != null && loggerName.startsWith(KAFKA_LOGGER_PREFIX + "."))) {
                // 这是出口隔离，不是发送失败；不重投或转发 fallback，以免重复本地输出。
                return;
            }
        }
        super.doAppend(e);
    }

    @Override
    protected ReentryGuard buildReentryGuard() {
        // 基类当前默认无操作保护；用户工厂中的普通业务日志也可能重入并等待自己的创建结果。
        return reentryGuard;
    }

    /**
     * 校验配置并建立一个新的资源代次，Producer 在首次实际发送时才创建。
     * 已启动实例重复调用不会替换其 Producer；配置失败只使本 Appender 保持未启动。
     */
    @Override
    public void start() {
        if (!enabled) {
            return;
        }
        // 保留校验覆写入口；不在启停锁内执行用户的校验逻辑。
        if (!checkPrerequisites()) {
            return;
        }

        if (partition != null && partition < 0) {
            partition = null;
        }

        if (context instanceof LoggerContext loggerContext) {
            // Context 复位先关闭根日志目标再通知监听器，仅作为子目标的失败输出可承接 Producer 关闭期间的回调。
            loggerContext.getConfigurationLock().lock();
            try {
                if (!loggerContext.getCopyOfListenerList().contains(fallbackLifecycleListener)) {
                    loggerContext.addListener(fallbackLifecycleListener);
                }
                startProducerLifecycle();
            } finally {
                loggerContext.getConfigurationLock().unlock();
            }
        } else {
            startProducerLifecycle();
        }
    }

    private void startProducerLifecycle() {
        synchronized (lifecycleLock) {
            if (isStarted()) {
                return;
            }
            producerLifecycle.set(new ProducerLifecycle());
            super.start();
        }
    }

    private void stopFallbackAppenders() {
        Iterator<Appender<E>> appenders = aai.iteratorForAppenders();
        while (appenders.hasNext()) {
            Appender<E> appender = appenders.next();
            try {
                if (appender.isStarted()) {
                    appender.stop();
                }
            } catch (RuntimeException failure) {
                try {
                    addWarn("Kafka 失败输出停止失败，异常类型=" + failure.getClass().getName());
                } catch (RuntimeException ignored) {
                    // 单个输出或 StatusListener 失败不能阻断 Context 对其他资源的关闭。
                }
            }
        }
    }

    /**
     * 停止接入并关闭摘下代次拥有的 Producer；创建中晚到的结果由旧代次自行关闭。
     * 沿用 Producer 原关闭等待，不承诺排空外层异步队列或使已取得 Producer 的发送必然成功。
     * 普通停止不关闭可能共享的失败 Appender；LoggerContext 复位或停止时统一关闭仍挂接的目标。
     * 其他 Context 类型不提供该关闭通知，失败目标由调用方管理。
     */
    @Override
    public void stop() {
        if (!enabled) {
            return;
        }
        ProducerLifecycle stopping;
        synchronized (lifecycleLock) {
            super.stop();
            stopping = producerLifecycle.getAndSet(null);
        }
        if (stopping != null) {
            stopping.close();
        }
    }

    @Override
    public void addAppender(Appender<E> newAppender) {
        if (!enabled) {
            return;
        }
        aai.addAppender(newAppender);
    }

    @Override
    public Iterator<Appender<E>> iteratorForAppenders() {
        return aai.iteratorForAppenders();
    }

    @Override
    public Appender<E> getAppender(String name) {
        return aai.getAppender(name);
    }

    @Override
    public boolean isAttached(Appender<E> appender) {
        return aai.isAttached(appender);
    }

    @Override
    public void detachAndStopAllAppenders() {
        aai.detachAndStopAllAppenders();
    }

    @Override
    public boolean detachAppender(Appender<E> appender) {
        return aai.detachAppender(appender);
    }

    @Override
    public boolean detachAppender(String name) {
        return aai.detachAppender(name);
    }

    @Override
    protected void append(E e) {
        if (!enabled) {
            return;
        }
        ProducerLifecycle currentLifecycle = producerLifecycle.get();
        if (e instanceof DeferredProcessingAware deferredEvent) {
            // 原事件随后可能交给异步策略及失败回调，延迟字段必须在当前调用线程内完成取值。
            deferredEvent.prepareForDeferredProcessing();
        }
        final byte[] payload = encoder.encode(e);
        final byte[] key = keyingStrategy.createKey(e);

        final Long timestamp = isAppendTimestamp() ? getTimestamp(e) : null;

        final ProducerRecord<byte[], byte[]> producerRecord = new ProducerRecord<>(topic, partition, timestamp, key, payload);

        final Producer<byte[], byte[]> producer = currentLifecycle == null ? null : currentLifecycle.get();
        if (producer != null) {
            deliveryStrategy.send(producer, producerRecord, e, failedDeliveryCallback);
        } else {
            failedDeliveryCallback.onFailedDelivery(e, null);
        }
    }

    private void onFailedDelivery(E event, Throwable failure) {
        try {
            aai.appendLoopOnAppenders(event);
        } finally {
            // 诊断不能使原事件错过 fallback；fallback 抛异常时也保留 Kafka 失败事实。
            reportDeliveryFailure(failure);
        }
    }

    private void reportDeliveryFailure(Throwable failure) {
        // null 表示没有取得 Producer，创建失败已有诊断；不能据此虚构一次 broker 发送失败。
        if (failure == null || !deliveryFailureStatusGuard.allow()) {
            return;
        }
        try {
            // Status 的 origin 关联本 Appender；不携带事件、配置或可能含敏感内容的异常原文。
            addError("Kafka 日志发送失败，异常类型=" + failure.getClass().getName());
        } catch (RuntimeException ignored) {
            // StatusListener 同步执行；其异常不能改变 fallback 结果，也不能递归报告诊断自身失败。
        }
    }

    /**
     * 计算 Kafka 记录时间戳，保留子类自定义入口。
     *
     * @param e 原始事件
     * @return Logback 事件的发生时间；其他事件使用当前时间，单位为毫秒
     */
    protected Long getTimestamp(E e) {
        if (e instanceof ILoggingEvent ev) {
            return ev.getTimeStamp();
        } else {
            return System.currentTimeMillis();
        }
    }

    /**
     * 按当前配置创建 Producer；覆写返回的资源也由本 Appender 负责关闭。
     * 在私有资源状态锁外调用，创建失败允许后续事件再次尝试。
     *
     * @return 当前启动代次拥有的 Producer
     */
    protected Producer<byte[], byte[]> createProducer() {
        return new KafkaProducer<>(new HashMap<>(producerConfig));
    }

    /**
     * 每次启动独立持有资源，停止期间晚到的创建结果不能回流到下一次启动。
     * 可变状态统一由本对象监视器保护；工厂、关闭和用户发送均在锁外执行。
     */
    private final class ProducerLifecycle {

        private Producer<byte[], byte[]> producer;

        private boolean creating;

        private boolean stopped;

        private Producer<byte[], byte[]> get() {
            synchronized (this) {
                boolean interrupted = false;
                try {
                    while (creating && !stopped) {
                        try {
                            wait();
                        } catch (InterruptedException exception) {
                            interrupted = true;
                        }
                    }
                    if (stopped) {
                        return null;
                    }
                    if (producer != null) {
                        return producer;
                    }
                    creating = true;
                } finally {
                    // 保留原锁等待的语义，不把等待期间的中断改成新的投递失败。
                    if (interrupted) {
                        Thread.currentThread().interrupt();
                    }
                }
            }

            Producer<byte[], byte[]> created = null;
            Producer<byte[], byte[]> published = null;
            boolean closeCreated;
            try {
                created = createProducer();
            } catch (Exception exception) {
                try {
                    addError("error creating producer", exception);
                } catch (RuntimeException ignored) {
                    // 诊断监听器失败不能跳过原事件的 fallback，也不递归报告诊断自身异常。
                }
            } finally {
                synchronized (this) {
                    creating = false;
                    closeCreated = stopped;
                    if (!stopped) {
                        producer = created;
                        published = created;
                    }
                    notifyAll();
                }
                if (closeCreated) {
                    closeProducer(created);
                }
            }
            return published;
        }

        private void close() {
            Producer<byte[], byte[]> closing;
            synchronized (this) {
                if (stopped) {
                    return;
                }
                stopped = true;
                closing = producer;
                producer = null;
                notifyAll();
            }
            closeProducer(closing);
        }

        private void closeProducer(Producer<byte[], byte[]> closing) {
            if (closing == null) {
                return;
            }
            // 工厂与关闭操作均可触发用户代码，不能持有资源状态锁执行。
            try {
                closing.close();
            } catch (KafkaException exception) {
                addWarn("Failed to shut down kafka producer: " + exception.getMessage(), exception);
            }
        }
    }

    private static boolean isEnabled() {
        String property = System.getProperty(KAFKA_APPENDER_ENABLED_KEY);
        return property == null || Boolean.TRUE.toString().equals(property);
    }
}
