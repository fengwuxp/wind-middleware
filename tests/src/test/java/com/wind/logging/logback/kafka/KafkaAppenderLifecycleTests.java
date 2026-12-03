package com.wind.logging.logback.kafka;

import ch.qos.logback.core.ContextBase;
import ch.qos.logback.core.encoder.EncoderBase;
import ch.qos.logback.core.read.ListAppender;
import ch.qos.logback.core.status.Status;
import com.wind.logging.logback.kafka.delivery.AsynchronousDeliveryStrategy;
import com.wind.logging.logback.kafka.delivery.DeliveryStrategy;
import com.wind.logging.logback.kafka.delivery.FailedDeliveryCallback;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class KafkaAppenderLifecycleTests {

    private static final String ENABLED_PROPERTY = "spring.logging.logback.kafka-appender.enabled";

    private static final String TOPIC_PROPERTY = "spring.kafka.log.topic";

    private static final String SERVERS_PROPERTY = "spring.kafka.log.bootstrap-servers";

    private final List<KafkaAppender<String>> appenders = new ArrayList<>();

    private final Map<String, String> previousProperties = new HashMap<>();

    @BeforeEach
    void setUp() {
        for (String name : List.of(ENABLED_PROPERTY, TOPIC_PROPERTY, SERVERS_PROPERTY)) {
            previousProperties.put(name, System.getProperty(name));
        }
        System.setProperty(ENABLED_PROPERTY, "true");
    }

    @AfterEach
    void tearDown() {
        try {
            appenders.forEach(KafkaAppender::stop);
        } finally {
            previousProperties.forEach((name, value) -> {
                if (value == null) {
                    System.clearProperty(name);
                } else {
                    System.setProperty(name, value);
                }
            });
        }
    }

    @Test
    void testConcurrentFirstAppendsShareProducerAndPreserveInterrupt() throws Exception {
        CountDownLatch creating = new CountDownLatch(1);
        CountDownLatch secondPrepared = new CountDownLatch(1);
        CountDownLatch releaseFactory = new CountDownLatch(1);
        AtomicInteger creationCount = new AtomicInteger();
        ClosingProducer producer = new ClosingProducer();
        KafkaAppender<String> appender = appender(() -> {
            creationCount.incrementAndGet();
            creating.countDown();
            await(releaseFactory);
            return producer;
        });
        appender.setKeyingStrategy(event -> {
            if ("second".equals(event)) {
                Thread.currentThread().interrupt();
                secondPrepared.countDown();
            }
            return null;
        });
        appender.start();

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> appender.doAppend("first"));
            try {
                Assertions.assertTrue(creating.await(5, TimeUnit.SECONDS));
                var second = executor.submit(() -> {
                    try {
                        appender.doAppend("second");
                        return Thread.currentThread().isInterrupted();
                    } finally {
                        Thread.interrupted();
                    }
                });
                try {
                    Assertions.assertTrue(secondPrepared.await(5, TimeUnit.SECONDS));
                } finally {
                    releaseFactory.countDown();
                }
                Assertions.assertTrue(second.get(5, TimeUnit.SECONDS));
            } finally {
                releaseFactory.countDown();
            }
            first.get(5, TimeUnit.SECONDS);
        }

        List<String> messages = producer.history().stream()
                .map(record -> new String(record.value(), StandardCharsets.UTF_8))
                .sorted()
                .toList();
        Assertions.assertEquals(List.of("first", "second"), messages);
        Assertions.assertEquals(1, creationCount.get());
        appender.stop();
        Assertions.assertTrue(producer.closed());
        Assertions.assertEquals(1, producer.closeCount.get());
    }

    @Test
    void testStopDuringCreationClosesLateProducerWithoutWaitingForFactory() throws Exception {
        CountDownLatch creating = new CountDownLatch(1);
        CountDownLatch releaseFactory = new CountDownLatch(1);
        ClosingProducer lateProducer = new ClosingProducer();
        KafkaAppender<String> appender = appender(() -> {
            creating.countDown();
            await(releaseFactory);
            return lateProducer;
        });
        appender.start();

        try (var executor = Executors.newFixedThreadPool(2)) {
            var sending = executor.submit(() -> appender.doAppend("停止前进入的事件"));
            try {
                Assertions.assertTrue(creating.await(5, TimeUnit.SECONDS));
                executor.submit(appender::stop).get(2, TimeUnit.SECONDS);
                Assertions.assertFalse(appender.isStarted());
            } finally {
                releaseFactory.countDown();
            }
            sending.get(5, TimeUnit.SECONDS);
        }

        Assertions.assertTrue(lateProducer.closed());
        Assertions.assertEquals(1, lateProducer.closeCount.get());
        Assertions.assertTrue(lateProducer.history().isEmpty());
    }

    @Test
    void testLateProducerCannotReplaceRestartedGeneration() throws Exception {
        CountDownLatch creating = new CountDownLatch(1);
        CountDownLatch releaseFactory = new CountDownLatch(1);
        AtomicBoolean firstCreation = new AtomicBoolean(true);
        ClosingProducer lateProducer = new ClosingProducer();
        ClosingProducer currentProducer = new ClosingProducer();
        KafkaAppender<String> appender = appender(() -> {
            if (firstCreation.compareAndSet(true, false)) {
                creating.countDown();
                await(releaseFactory);
                return lateProducer;
            }
            return currentProducer;
        });
        appender.start();

        try (var executor = Executors.newFixedThreadPool(2)) {
            var oldSending = executor.submit(() -> appender.doAppend("旧生命周期事件"));
            try {
                Assertions.assertTrue(creating.await(5, TimeUnit.SECONDS));
                executor.submit(appender::stop).get(2, TimeUnit.SECONDS);
                appender.start();
                appender.doAppend("新生命周期事件");
            } finally {
                releaseFactory.countDown();
            }
            oldSending.get(5, TimeUnit.SECONDS);
        }

        Assertions.assertTrue(lateProducer.closed());
        Assertions.assertEquals(1, lateProducer.closeCount.get());
        Assertions.assertTrue(lateProducer.history().isEmpty());
        Assertions.assertFalse(currentProducer.closed());
        Assertions.assertEquals(1, currentProducer.history().size());
        Assertions.assertArrayEquals("新生命周期事件".getBytes(StandardCharsets.UTF_8), currentProducer.history().getFirst().value());
        appender.stop();
        Assertions.assertEquals(1, currentProducer.closeCount.get());
    }

    /**
     * 编码期间停止并重启时，原事件仍归旧生命周期，不能借用重启后创建的 Producer。
     */
    @Test
    void testStopAndRestartDuringEncodingDoesNotMoveOldEventToNewProducer() throws Exception {
        CountDownLatch encoding = new CountDownLatch(1);
        CountDownLatch releaseEncoder = new CountDownLatch(1);
        AtomicInteger creationCount = new AtomicInteger();
        ClosingProducer currentProducer = new ClosingProducer();
        KafkaAppender<String> appender = appender(() -> {
            creationCount.incrementAndGet();
            return currentProducer;
        });
        String oldEvent = "编码中的旧事件";
        EncoderBase<String> encoder = new EncoderBase<>() {
            @Override
            public byte[] headerBytes() {
                return new byte[0];
            }

            @Override
            public byte[] encode(String event) {
                if (oldEvent.equals(event)) {
                    encoding.countDown();
                    await(releaseEncoder);
                }
                return event.getBytes(StandardCharsets.UTF_8);
            }

            @Override
            public byte[] footerBytes() {
                return new byte[0];
            }
        };
        encoder.setContext(appender.getContext());
        encoder.start();
        appender.setEncoder(encoder);
        ListAppender<String> fallback = new ListAppender<>();
        fallback.setContext(appender.getContext());
        fallback.start();
        appender.addAppender(fallback);
        appender.start();

        try (var executor = Executors.newFixedThreadPool(2)) {
            var oldSending = executor.submit(() -> appender.doAppend(oldEvent));
            try {
                Assertions.assertTrue(encoding.await(5, TimeUnit.SECONDS));
                executor.submit(appender::stop).get(2, TimeUnit.SECONDS);
                appender.start();
                appender.doAppend("重启后的事件");
            } finally {
                releaseEncoder.countDown();
            }
            oldSending.get(5, TimeUnit.SECONDS);
        } finally {
            fallback.stop();
        }

        Assertions.assertEquals(1, creationCount.get());
        Assertions.assertEquals(1, currentProducer.history().size());
        Assertions.assertArrayEquals("重启后的事件".getBytes(StandardCharsets.UTF_8), currentProducer.history().getFirst().value());
        Assertions.assertEquals(1, fallback.list.size());
        Assertions.assertSame(oldEvent, fallback.list.getFirst());
        Assertions.assertFalse(currentProducer.closed());
        appender.stop();
        Assertions.assertEquals(1, currentProducer.closeCount.get());
    }

    /**
     * 用户发送策略尚未提交时允许停止；随后向已关闭 Producer 发送只通知一次原事件失败。
     */
    @Test
    void testStopCanCloseProducerWhileDeliveryStrategyIsWaiting() throws Exception {
        CountDownLatch enteringStrategy = new CountDownLatch(1);
        CountDownLatch releaseStrategy = new CountDownLatch(1);
        AtomicInteger creationCount = new AtomicInteger();
        ClosingProducer producer = new ClosingProducer();
        KafkaAppender<String> appender = appender(() -> {
            creationCount.incrementAndGet();
            return producer;
        });
        appender.setDeliveryStrategy(new DeliveryStrategy() {
            @Override
            public <K, V, E> boolean send(Producer<K, V> target, ProducerRecord<K, V> record, E event,
                                          FailedDeliveryCallback<E> callback) {
                enteringStrategy.countDown();
                await(releaseStrategy);
                return new AsynchronousDeliveryStrategy().send(target, record, event, callback);
            }
        });
        ListAppender<String> fallback = new ListAppender<>();
        fallback.setContext(appender.getContext());
        fallback.start();
        appender.addAppender(fallback);
        appender.start();
        String originalEvent = "策略等待中的事件";

        try (var executor = Executors.newFixedThreadPool(2)) {
            var sending = executor.submit(() -> appender.doAppend(originalEvent));
            try {
                Assertions.assertTrue(enteringStrategy.await(5, TimeUnit.SECONDS));
                executor.submit(appender::stop).get(2, TimeUnit.SECONDS);
                Assertions.assertTrue(producer.closed());
                Assertions.assertFalse(appender.isStarted());
            } finally {
                releaseStrategy.countDown();
            }
            sending.get(5, TimeUnit.SECONDS);
            appender.doAppend("停止后的事件");
        } finally {
            fallback.stop();
        }

        Assertions.assertEquals(1, creationCount.get());
        Assertions.assertEquals(1, producer.closeCount.get());
        Assertions.assertTrue(producer.history().isEmpty());
        Assertions.assertEquals(1, fallback.list.size());
        Assertions.assertSame(originalEvent, fallback.list.getFirst());
    }

    @Test
    void testSequentialRestartOwnsIndependentProducer() {
        ClosingProducer first = new ClosingProducer();
        ClosingProducer second = new ClosingProducer();
        ArrayDeque<ClosingProducer> producers = new ArrayDeque<>(List.of(first, second));
        KafkaAppender<String> appender = appender(producers::removeFirst);
        appender.start();
        appender.doAppend("第一次运行");
        appender.stop();

        appender.start();
        appender.doAppend("第二次运行");

        Assertions.assertTrue(first.closed());
        Assertions.assertEquals(1, first.closeCount.get());
        Assertions.assertEquals(1, first.history().size());
        Assertions.assertFalse(second.closed());
        Assertions.assertEquals(1, second.history().size());
        Assertions.assertArrayEquals("第二次运行".getBytes(StandardCharsets.UTF_8), second.history().getFirst().value());
        appender.stop();
        Assertions.assertEquals(1, second.closeCount.get());
    }

    @Test
    void testRepeatedStopClosesOwnedProducerOnce() {
        ClosingProducer producer = new ClosingProducer();
        KafkaAppender<String> appender = appender(() -> producer);
        appender.start();
        appender.doAppend("需要关闭资源");

        appender.stop();
        appender.stop();

        Assertions.assertTrue(producer.closed());
        Assertions.assertEquals(1, producer.closeCount.get());
    }

    @Test
    void testRepeatedStartDoesNotAbandonOwnedProducer() {
        ClosingProducer producer = new ClosingProducer();
        KafkaAppender<String> appender = appender(() -> producer);
        appender.start();
        appender.doAppend("已创建资源");

        appender.start();
        appender.stop();

        Assertions.assertTrue(producer.closed());
        Assertions.assertEquals(1, producer.closeCount.get());
        Assertions.assertEquals(1, producer.history().size());
    }

    /**
     * 创建失败的诊断与原事件补救相互独立；监听器失败也不能跳过 fallback 或阻断后续创建重试。
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testProducerCreationFailureKeepsFallbackAndAllowsRetry(boolean listenerFails) {
        IllegalStateException creationFailure = new IllegalStateException("模拟 Producer 创建失败");
        ClosingProducer producer = new ClosingProducer();
        AtomicInteger attempts = new AtomicInteger();
        KafkaAppender<String> appender = appender(() -> {
            if (attempts.getAndIncrement() == 0) {
                throw creationFailure;
            }
            return producer;
        });
        ListAppender<String> fallback = new ListAppender<>();
        fallback.setContext(appender.getContext());
        fallback.start();
        appender.addAppender(fallback);
        appender.start();
        List<Status> creationStatuses = new ArrayList<>();
        appender.getContext().getStatusManager().add(status -> {
            if ("error creating producer".equals(status.getMessage())) {
                creationStatuses.add(status);
                if (listenerFails) {
                    throw new IllegalArgumentException("模拟诊断监听器失败");
                }
            }
        });
        String failedEvent = "首次创建失败事件";
        try {
            Assertions.assertDoesNotThrow(() -> appender.doAppend(failedEvent));
            appender.doAppend("后续重试事件");

            Assertions.assertEquals(List.of(failedEvent), fallback.list);
            Assertions.assertSame(failedEvent, fallback.list.getFirst());
            Assertions.assertEquals(1, creationStatuses.size());
            Assertions.assertEquals(Status.ERROR, creationStatuses.getFirst().getLevel());
            Assertions.assertSame(creationFailure, creationStatuses.getFirst().getThrowable());
            Assertions.assertTrue(appender.isStarted());
            Assertions.assertEquals(1, producer.history().size());
            Assertions.assertArrayEquals("后续重试事件".getBytes(StandardCharsets.UTF_8), producer.history().getFirst().value());
        } finally {
            fallback.stop();
        }
    }

    /**
     * 工厂或诊断监听器抛出的 Error 均原样传播；失败后仍释放创建状态，不能让下一事件永久等待。
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testProducerCreationErrorPropagatesAndAllowsRetry(boolean factoryFailsWithError) {
        AssertionError failure = new AssertionError("不得吞掉 Error");
        ClosingProducer producer = new ClosingProducer();
        AtomicInteger attempts = new AtomicInteger();
        KafkaAppender<String> appender = appender(() -> {
            if (attempts.getAndIncrement() == 0) {
                if (factoryFailsWithError) {
                    throw failure;
                }
                throw new IllegalStateException("触发创建失败诊断");
            }
            return producer;
        });
        ListAppender<String> fallback = new ListAppender<>();
        fallback.setContext(appender.getContext());
        fallback.start();
        appender.addAppender(fallback);
        appender.start();
        appender.getContext().getStatusManager().add(status -> {
            if ("error creating producer".equals(status.getMessage())) {
                throw failure;
            }
        });
        try {
            Assertions.assertSame(failure, Assertions.assertThrows(AssertionError.class, () -> appender.doAppend("Error 事件")));
            appender.doAppend("Error 后重试事件");

            Assertions.assertTrue(fallback.list.isEmpty());
            Assertions.assertTrue(appender.isStarted());
            Assertions.assertEquals(1, producer.history().size());
            Assertions.assertArrayEquals("Error 后重试事件".getBytes(StandardCharsets.UTF_8), producer.history().getFirst().value());
        } finally {
            fallback.stop();
        }
    }

    @Test
    void testValidSystemPropertiesCompleteMissingConfiguration() {
        System.setProperty(TOPIC_PROPERTY, "system-topic");
        System.setProperty(SERVERS_PROPERTY, "system-server:9092");
        ClosingProducer producer = new ClosingProducer();
        KafkaAppender<String> appender = appender(() -> producer);
        appender.setTopic(null);
        appender.getProducerConfig().remove(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG);

        appender.start();
        appender.doAppend("补读配置");

        Assertions.assertTrue(appender.isStarted());
        Assertions.assertEquals("system-server:9092", appender.getProducerConfig().get(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG));
        Assertions.assertEquals(1, producer.history().size());
        Assertions.assertEquals("system-topic", producer.history().getFirst().topic());
    }

    @Test
    void testExplicitConfigurationTakesPrecedenceOverSystemProperties() {
        System.setProperty(TOPIC_PROPERTY, "system-topic");
        System.setProperty(SERVERS_PROPERTY, "system-server:9092");
        ClosingProducer producer = new ClosingProducer();
        KafkaAppender<String> appender = appender(() -> producer);

        appender.start();
        appender.doAppend("显式配置优先");

        Assertions.assertTrue(appender.isStarted());
        Assertions.assertEquals("explicit-server:9092", appender.getProducerConfig().get(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG));
        Assertions.assertEquals("explicit-topic", producer.history().getFirst().topic());
    }

    @Test
    void testStillMissingTopicDoesNotStartOrCreateProducer() {
        System.setProperty(TOPIC_PROPERTY, "");
        KafkaAppender<String> appender = appender(() -> {
            throw new AssertionError("配置无效时不得创建 Producer");
        });
        appender.setTopic(null);

        appender.start();
        appender.doAppend("配置不完整");

        Assertions.assertFalse(appender.isStarted());
    }

    private KafkaAppender<String> appender(Supplier<Producer<byte[], byte[]>> factory) {
        KafkaAppender<String> appender = new KafkaAppender<>() {
            @Override
            protected Producer<byte[], byte[]> createProducer() {
                return factory.get();
            }
        };
        ContextBase context = new ContextBase();
        appender.setContext(context);
        appender.setName("lifecycle");
        appender.setTopic("explicit-topic");
        appender.addProducerConfigValue(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "explicit-server:9092");
        EncoderBase<String> encoder = new EncoderBase<>() {
            @Override
            public byte[] headerBytes() {
                return new byte[0];
            }

            @Override
            public byte[] encode(String event) {
                return event.getBytes(StandardCharsets.UTF_8);
            }

            @Override
            public byte[] footerBytes() {
                return new byte[0];
            }
        };
        encoder.setContext(context);
        encoder.start();
        appender.setEncoder(encoder);
        appenders.add(appender);
        return appender;
    }

    private static void await(CountDownLatch latch) {
        try {
            Assertions.assertTrue(latch.await(5, TimeUnit.SECONDS), "等待测试创建屏障超时");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    private static class ClosingProducer extends MockProducer<byte[], byte[]> {

        private final AtomicInteger closeCount = new AtomicInteger();

        private ClosingProducer() {
            super(true, new ByteArraySerializer(), new ByteArraySerializer());
        }

        @Override
        public void close(Duration timeout) {
            closeCount.incrementAndGet();
            super.close(timeout);
        }
    }
}
