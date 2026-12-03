package com.wind.logging.logback.kafka;

import ch.qos.logback.core.UnsynchronizedAppenderBase;
import ch.qos.logback.core.encoder.Encoder;
import ch.qos.logback.core.spi.AppenderAttachable;
import com.wind.logging.logback.kafka.delivery.AsynchronousDeliveryStrategy;
import com.wind.logging.logback.kafka.delivery.DeliveryStrategy;
import com.wind.logging.logback.kafka.keying.KeyingStrategy;
import com.wind.logging.logback.kafka.keying.NoKeyKeyingStrategy;

import java.util.HashMap;
import java.util.Map;

import static org.apache.kafka.clients.producer.ProducerConfig.BOOTSTRAP_SERVERS_CONFIG;

/**
 * 承接 Logback XML 与既有 Java 配置入口，补齐缺失配置并检查启动前提。
 * 此类不创建 Producer，也不承担网络重试；生产者参数仍由 Kafka Client 或用户实现解释。
 * <p>
 * protected 字段和可变配置 Map 是已有扩展契约，保留供子类使用。
 * 配置应在发送前完成，不支持与创建 Producer 或发送线程并发重配；修改参数不会重建已创建的 Producer。
 *
 * @param <E> 原始日志事件类型
 */
public abstract class KafkaAppenderConfig<E> extends UnsynchronizedAppenderBase<E> implements AppenderAttachable<E> {

    private static final String SERVERS_NAME = "spring.kafka.log.bootstrap-servers";
    private static final String TOPIC_NAME = "spring.kafka.log.topic";

    protected String topic = null;

    protected Encoder<E> encoder = null;

    protected KeyingStrategy<? super E> keyingStrategy = null;

    protected DeliveryStrategy deliveryStrategy;

    protected Integer partition = null;

    protected boolean appendTimestamp = true;

    protected Map<String, Object> producerConfig = new HashMap<String, Object>();

    /**
     * 补读缺失的 topic/servers，校验必要配置并安装默认策略；保留子类覆写入口。
     *
     * @return 配置完整时为 true，否则报告 Logback 状态并返回 false
     */
    protected boolean checkPrerequisites() {
        resolveMissingConfiguration();
        boolean errorFree = true;

        if (producerConfig.get(BOOTSTRAP_SERVERS_CONFIG) == null) {
            addError("No \"" + BOOTSTRAP_SERVERS_CONFIG + "\" set for the appender named [\""
                    + name + "\"].");
            errorFree = false;
        }

        if (topic == null || topic.trim().isEmpty()) {
            addError("No topic set for the appender named [\"" + name + "\"].");
            errorFree = false;
        }

        if (encoder == null) {
            addError("No encoder set for the appender named [\"" + name + "\"].");
            errorFree = false;
        }

        if (keyingStrategy == null) {
            addInfo("No explicit keyingStrategy set for the appender named [\"" + name + "\"]. Using default NoKeyKeyingStrategy.");
            keyingStrategy = new NoKeyKeyingStrategy();
        }

        if (deliveryStrategy == null) {
            addInfo("No explicit deliveryStrategy set for the appender named [\"" + name + "\"]. Using default asynchronous strategy.");
            deliveryStrategy = new AsynchronousDeliveryStrategy();
        }

        return errorFree;
    }

    private void resolveMissingConfiguration() {
        if (producerConfig.get(BOOTSTRAP_SERVERS_CONFIG) == null) {
            producerConfig.put(BOOTSTRAP_SERVERS_CONFIG, getSystemConfig(SERVERS_NAME));
        }
        if (topic == null || topic.trim().isEmpty()) {
            topic = getSystemConfig(TOPIC_NAME);
        }
    }

    /**
     * 设置原始事件编码器；保留任意事件类型与自定义编码格式。
     *
     * @param encoder 启动前必须提供的编码器
     */
    public void setEncoder(Encoder<E> encoder) {
        this.encoder = encoder;
    }

    public void setTopic(String topic) {
        this.topic = topic;
    }

    /**
     * 配置消息键生成策略，不配置时使用无键策略。
     *
     * @param keyingStrategy 原始事件的分区键策略，可为 null
     */
    public void setKeyingStrategy(KeyingStrategy<? super E> keyingStrategy) {
        this.keyingStrategy = keyingStrategy;
    }

    /**
     * 添加 XML producerConfig 项；只按首个等号分割，不裁剪空白。
     *
     * @param keyValue key=value 文本，值可以继续包含等号；不含等号时忽略
     */
    public void addProducerConfig(String keyValue) {
        String[] split = keyValue.split("=", 2);
        if (split.length == 2) {
            addProducerConfigValue(split[0], split[1]);
        }
    }

    public void addProducerConfigValue(String key, Object value) {
        this.producerConfig.put(key, value);
    }

    /**
     * 取得实际可变配置，兼容原调用方直接修改参数的方式。
     * 不应与日志发送并发修改，也不会自动更新已创建的 Producer。
     *
     * @return 当前配置 Map，不是只读副本
     */
    public Map<String, Object> getProducerConfig() {
        return producerConfig;
    }

    /**
     * 配置提交与失败处理策略，不配置时使用内置异步提交。
     *
     * @param deliveryStrategy 发送策略，可为 null
     */
    public void setDeliveryStrategy(DeliveryStrategy deliveryStrategy) {
        this.deliveryStrategy = deliveryStrategy;
    }

    /**
     * 设置显式目标分区，保留旧配置将负值按自动选择处理的约定。
     *
     * @param partition 分区号；null 或负值在启动时归为自动选择
     */
    public void setPartition(Integer partition) {
        this.partition = partition;
    }

    public boolean isAppendTimestamp() {
        return appendTimestamp;
    }

    /**
     * 选择是否携带事件时间戳；关闭后由 Producer/Broker 的配置决定记录时间。
     *
     * @param appendTimestamp 是否调用事件时间戳扩展并写入记录
     */
    public void setAppendTimestamp(boolean appendTimestamp) {
        this.appendTimestamp = appendTimestamp;
    }

    private String getSystemConfig(String name) {
        // 兼容旧属性名称与优先级，不引入 Spring 绑定或环境变量重命名。
        String property = System.getProperty(name);
        if (property == null) {
            return System.getenv(name);
        }
        return property;
    }
}
