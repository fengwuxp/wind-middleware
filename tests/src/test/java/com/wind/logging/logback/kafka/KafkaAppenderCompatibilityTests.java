package com.wind.logging.logback.kafka;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.core.ContextBase;
import ch.qos.logback.core.encoder.EncoderBase;
import ch.qos.logback.core.read.ListAppender;
import ch.qos.logback.core.status.Status;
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

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class KafkaAppenderCompatibilityTests {

    private static final String ENABLED_PROPERTY = "spring.logging.logback.kafka-appender.enabled";

    private final List<KafkaAppender<?>> appenders = new ArrayList<>();

    private String previousEnabled;

    @BeforeEach
    void setUp() {
        previousEnabled = System.getProperty(ENABLED_PROPERTY);
        System.setProperty(ENABLED_PROPERTY, "true");
    }

    @AfterEach
    void tearDown() {
        try {
            for (KafkaAppender<?> appender : appenders) {
                appender.stop();
                appender.detachAndStopAllAppenders();
            }
        } finally {
            if (previousEnabled == null) {
                System.clearProperty(ENABLED_PROPERTY);
            } else {
                System.setProperty(ENABLED_PROPERTY, previousEnabled);
            }
        }
    }

    @Test
    void testMissingEnabledPropertyKeepsKafkaEnabled() {
        System.clearProperty(ENABLED_PROPERTY);
        MockProducer<byte[], byte[]> producer = producer(true);
        KafkaAppender<String> appender = configure(new TestKafkaAppender<>(producer), new RecordingEncoder<>(Function.identity()), "application");
        appender.start();

        appender.doAppend("默认启用");

        Assertions.assertEquals(1, producer.history().size());
        Assertions.assertEquals("application", producer.history().getFirst().topic());
    }

    @Test
    void testOnlyExactTrueEnablesKafka() {
        for (String value : List.of("false", "TRUE", "invalid")) {
            System.setProperty(ENABLED_PROPERTY, value);
            MockProducer<byte[], byte[]> producer = producer(true);
            KafkaAppender<String> appender = configure(new TestKafkaAppender<>(producer), new RecordingEncoder<>(Function.identity()), "application");
            ListAppender<String> fallback = fallback(appender, "fallback");
            appender.start();

            appender.doAppend("禁用时不输出");

            Assertions.assertTrue(producer.history().isEmpty(), value);
            Assertions.assertTrue(fallback.list.isEmpty(), value);
            Assertions.assertFalse(appender.isStarted(), value);
            fallback.stop();
        }
    }

    @Test
    void testEnabledPropertyIsCapturedAtConstruction() {
        MockProducer<byte[], byte[]> enabledProducer = producer(false);
        KafkaAppender<String> enabledAppender = configure(new TestKafkaAppender<>(enabledProducer), new RecordingEncoder<>(Function.identity()), "enabled");
        ListAppender<String> enabledFallback = fallback(enabledAppender, "enabled-fallback");
        System.setProperty(ENABLED_PROPERTY, "false");
        enabledAppender.start();

        enabledAppender.doAppend("构造时启用");

        Assertions.assertEquals(1, enabledProducer.history().size());
        Assertions.assertTrue(enabledProducer.errorNext(new IllegalStateException("模拟异步失败")));
        Assertions.assertEquals(List.of("构造时启用"), enabledFallback.list);

        MockProducer<byte[], byte[]> disabledProducer = producer(true);
        KafkaAppender<String> disabledAppender = configure(new TestKafkaAppender<>(disabledProducer), new RecordingEncoder<>(Function.identity()), "disabled");
        ListAppender<String> disabledFallback = fallback(disabledAppender, "disabled-fallback");
        System.setProperty(ENABLED_PROPERTY, "true");
        disabledAppender.start();

        disabledAppender.doAppend("构造时禁用");

        Assertions.assertTrue(disabledProducer.history().isEmpty());
        Assertions.assertTrue(disabledFallback.list.isEmpty());
        disabledFallback.stop();
    }

    @Test
    void testCustomEventReachesEncoderKeyingDeliveryAndTimestampExtension() {
        MockProducer<byte[], byte[]> producer = producer(true);
        RecordingEncoder<LogEntry> encoder = new RecordingEncoder<>(LogEntry::message);
        RoutingDeliveryStrategy delivery = new RoutingDeliveryStrategy();
        KafkaAppender<LogEntry> appender = new TestKafkaAppender<>(producer) {
            @Override
            protected Long getTimestamp(LogEntry event) {
                return event.timestamp();
            }
        };
        configure(appender, encoder, "application");
        LogEntry event = new LogEntry("订单已创建", 123456789L);
        List<LogEntry> keyedEvents = new ArrayList<>();
        appender.setKeyingStrategy(value -> {
            keyedEvents.add(value);
            return new byte[]{1, 2, 3};
        });
        appender.setDeliveryStrategy(delivery);
        appender.start();

        appender.doAppend(event);

        Assertions.assertEquals(1, producer.history().size());
        ProducerRecord<byte[], byte[]> record = producer.history().getFirst();
        Assertions.assertEquals("application.custom", record.topic());
        Assertions.assertArrayEquals(event.message().getBytes(StandardCharsets.UTF_8), record.value());
        Assertions.assertArrayEquals(new byte[]{1, 2, 3}, record.key());
        Assertions.assertEquals(event.timestamp(), record.timestamp());
        Assertions.assertSame(event, encoder.events.getFirst());
        Assertions.assertSame(event, keyedEvents.getFirst());
        Assertions.assertSame(event, delivery.event);
    }

    @Test
    void testMutableProducerConfigAndValueContainingEquals() {
        MockProducer<byte[], byte[]> producer = producer(true);
        KafkaAppender<String> appender = configure(new TestKafkaAppender<>(producer), new RecordingEncoder<>(Function.identity()), "application");
        Map<String, Object> properties = appender.getProducerConfig();
        properties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "replacement:9092");
        appender.addProducerConfig("sasl.jaas.config=token=abc==");
        appender.addProducerConfig("invalid-entry");
        appender.start();

        appender.doAppend("配置生效");

        Assertions.assertTrue(appender.isStarted());
        Assertions.assertSame(properties, appender.getProducerConfig());
        Assertions.assertEquals("replacement:9092", properties.get(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG));
        Assertions.assertEquals("token=abc==", properties.get("sasl.jaas.config"));
        Assertions.assertFalse(properties.containsKey("invalid-entry"));
        Assertions.assertEquals(1, producer.history().size());
    }

    @Test
    void testNegativePartitionUsesAutomaticSelection() {
        MockProducer<byte[], byte[]> producer = producer(true);
        KafkaAppender<String> appender = configure(new TestKafkaAppender<>(producer), new RecordingEncoder<>(Function.identity()), "application");
        appender.setPartition(-1);
        appender.start();

        appender.doAppend("自动分区");

        ProducerRecord<byte[], byte[]> record = producer.history().getFirst();
        Assertions.assertNull(record.partition());
        Assertions.assertNull(record.key());
    }

    @Test
    void testExplicitPartitionWithTimestampDisabled() {
        MockProducer<byte[], byte[]> producer = producer(true);
        KafkaAppender<String> appender = configure(new TestKafkaAppender<>(producer), new RecordingEncoder<>(Function.identity()), "application");
        appender.setPartition(2);
        appender.setAppendTimestamp(false);
        appender.start();

        appender.doAppend("指定分区");

        ProducerRecord<byte[], byte[]> record = producer.history().getFirst();
        Assertions.assertEquals(2, record.partition());
        Assertions.assertNull(record.timestamp());
        Assertions.assertFalse(appender.isAppendTimestamp());
    }

    @Test
    void testNonLoggingEventUsesCurrentTimeByDefault() {
        MockProducer<byte[], byte[]> producer = producer(true);
        KafkaAppender<String> appender = configure(new TestKafkaAppender<>(producer), new RecordingEncoder<>(Function.identity()), "application");
        appender.start();
        long before = System.currentTimeMillis();

        appender.doAppend("自定义事件");

        long after = System.currentTimeMillis();
        Long timestamp = producer.history().getFirst().timestamp();
        Assertions.assertTrue(appender.isAppendTimestamp());
        Assertions.assertNotNull(timestamp);
        Assertions.assertTrue(timestamp >= before);
        Assertions.assertTrue(timestamp <= after);
    }

    @Test
    void testLoggingEventKeepsOriginalTimestamp() {
        MockProducer<byte[], byte[]> producer = producer(true);
        KafkaAppender<ILoggingEvent> appender = configure(new TestKafkaAppender<>(producer), new RecordingEncoder<>(ILoggingEvent::getFormattedMessage), "application");
        LoggingEvent event = new LoggingEvent();
        event.setLoggerName("example.Application");
        event.setLevel(Level.INFO);
        event.setMessage("保留事件时间");
        event.setTimeStamp(123456789L);
        event.setMDCPropertyMap(Map.of());
        appender.start();

        appender.doAppend(event);

        Assertions.assertEquals(123456789L, producer.history().getFirst().timestamp());
    }

    @Test
    void testStartAndStopWithoutLogsDoNotCreateProducer() {
        KafkaAppender<String> appender = new KafkaAppender<>() {
            @Override
            protected Producer<byte[], byte[]> createProducer() {
                throw new AssertionError("未发送事件时不得创建 Producer");
            }
        };
        configure(appender, new RecordingEncoder<>(Function.identity()), "application");

        appender.start();
        Assertions.assertTrue(appender.isStarted());
        appender.stop();

        Assertions.assertFalse(appender.isStarted());
    }

    @Test
    void testMultipleTopicsAndProducerLifecyclesRemainIndependent() {
        MockProducer<byte[], byte[]> firstProducer = producer(true);
        MockProducer<byte[], byte[]> secondProducer = producer(true);
        KafkaAppender<String> first = configure(new TestKafkaAppender<>(firstProducer), new RecordingEncoder<>(Function.identity()), "first-topic");
        KafkaAppender<String> second = configure(new TestKafkaAppender<>(secondProducer), new RecordingEncoder<>(Function.identity()), "second-topic");
        first.start();
        second.start();

        first.doAppend("第一条");
        first.stop();
        second.doAppend("第二条");

        Assertions.assertEquals("first-topic", firstProducer.history().getFirst().topic());
        Assertions.assertEquals("second-topic", secondProducer.history().getFirst().topic());
        Assertions.assertTrue(firstProducer.closed());
        Assertions.assertFalse(secondProducer.closed());
        second.stop();
        Assertions.assertTrue(secondProducer.closed());
    }

    @Test
    void testSynchronousFailureDeliversOriginalEventToAttachedFallbacks() {
        MockProducer<byte[], byte[]> producer = producer(false);
        producer.sendException = new IllegalStateException("模拟同步提交失败");
        KafkaAppender<LogEntry> appender = configure(new TestKafkaAppender<>(producer), new RecordingEncoder<>(LogEntry::message), "application");
        ListAppender<LogEntry> first = fallback(appender, "first");
        ListAppender<LogEntry> second = fallback(appender, "second");
        LogEntry event = new LogEntry("待保留的事件", 1L);
        appender.start();

        appender.doAppend(event);

        Assertions.assertTrue(producer.history().isEmpty());
        Assertions.assertEquals(1, first.list.size());
        Assertions.assertEquals(1, second.list.size());
        Assertions.assertSame(event, first.list.getFirst());
        Assertions.assertSame(event, second.list.getFirst());
    }

    @Test
    void testAsynchronousFailureUsesOnlyStillAttachedFallback() {
        MockProducer<byte[], byte[]> producer = producer(false);
        KafkaAppender<LogEntry> appender = configure(new TestKafkaAppender<>(producer), new RecordingEncoder<>(LogEntry::message), "application");
        ListAppender<LogEntry> removed = fallback(appender, "removed");
        ListAppender<LogEntry> retained = fallback(appender, "retained");
        Assertions.assertTrue(appender.detachAppender("removed"));
        LogEntry event = new LogEntry("异步失败事件", 1L);
        appender.start();
        appender.doAppend(event);
        Assertions.assertTrue(retained.list.isEmpty());

        Assertions.assertTrue(producer.errorNext(new IllegalStateException("模拟异步投递失败")));

        Assertions.assertTrue(removed.list.isEmpty());
        Assertions.assertEquals(1, retained.list.size());
        Assertions.assertSame(event, retained.list.getFirst());
        removed.stop();
    }

    @Test
    void testProducerCreationFailureUsesFallbackWithoutStoppingAppender() {
        KafkaAppender<LogEntry> appender = new KafkaAppender<>() {
            @Override
            protected Producer<byte[], byte[]> createProducer() {
                throw new IllegalStateException("模拟 Producer 创建失败");
            }
        };
        configure(appender, new RecordingEncoder<>(LogEntry::message), "application");
        ListAppender<LogEntry> fallback = fallback(appender, "fallback");
        LogEntry event = new LogEntry("创建失败事件", 1L);
        appender.start();

        appender.doAppend(event);

        Assertions.assertTrue(appender.isStarted());
        Assertions.assertEquals(1, fallback.list.size());
        Assertions.assertSame(event, fallback.list.getFirst());
        Assertions.assertEquals(1, errors(appender).size());
        Assertions.assertEquals("error creating producer", errors(appender).getFirst().getMessage());
    }

    @Test
    void testSynchronousFailureHasDiagnosticWithoutFallback() {
        MockProducer<byte[], byte[]> producer = producer(false);
        producer.sendException = new IllegalStateException("不应进入诊断的异常原文");
        KafkaAppender<String> appender = configure(new TestKafkaAppender<>(producer), new RecordingEncoder<>(Function.identity()), "application");
        appender.addProducerConfigValue("sasl.jaas.config", "不应进入诊断的凭据");
        appender.start();

        appender.doAppend("不应进入诊断的原始事件");

        Assertions.assertEquals(1, errors(appender).size());
        Status status = errors(appender).getFirst();
        Assertions.assertSame(appender, status.getOrigin());
        Assertions.assertTrue(status.getMessage().contains(IllegalStateException.class.getName()));
        Assertions.assertFalse(status.getMessage().contains("不应进入诊断"));
        Assertions.assertNull(status.getThrowable());
    }

    @Test
    void testAsynchronousFailureHasDiagnosticWithoutFallback() {
        MockProducer<byte[], byte[]> producer = producer(false);
        KafkaAppender<String> appender = configure(new TestKafkaAppender<>(producer), new RecordingEncoder<>(Function.identity()), "application");
        appender.start();
        appender.doAppend("异步失败事件");
        Assertions.assertTrue(errors(appender).isEmpty());

        Assertions.assertTrue(producer.errorNext(new IllegalArgumentException("模拟异步失败")));

        Assertions.assertEquals(1, errors(appender).size());
        Assertions.assertTrue(errors(appender).getFirst().getMessage().contains(IllegalArgumentException.class.getName()));
    }

    @Test
    void testRepeatedFailureDiagnosticsAreLimitedWithoutLimitingFallback() {
        MockProducer<byte[], byte[]> producer = producer(false);
        KafkaAppender<String> appender = configure(new TestKafkaAppender<>(producer), new RecordingEncoder<>(Function.identity()), "application");
        ListAppender<String> fallback = fallback(appender, "fallback");
        List<String> expected = new ArrayList<>();
        appender.start();

        for (int i = 0; i < 20; i++) {
            String event = "失败事件-" + i;
            expected.add(event);
            appender.doAppend(event);
            Assertions.assertTrue(producer.errorNext(new IllegalStateException("持续失败")));
        }

        Assertions.assertEquals(expected, fallback.list);
        Assertions.assertEquals(2, errors(appender).size());
    }

    @Test
    void testStatusListenerFailureDoesNotChangeFallbackResult() {
        MockProducer<byte[], byte[]> producer = producer(false);
        KafkaAppender<String> appender = configure(new TestKafkaAppender<>(producer), new RecordingEncoder<>(Function.identity()), "application");
        ListAppender<String> fallback = fallback(appender, "fallback");
        appender.start();
        appender.doAppend("原事件");
        List<Status> observed = new ArrayList<>();
        appender.getContext().getStatusManager().add(status -> {
            observed.add(status);
            Assertions.assertEquals(List.of("原事件"), fallback.list);
            throw new IllegalStateException("用户 StatusListener 失败");
        });
        Assertions.assertTrue(producer.errorNext(new IllegalArgumentException("发送失败")));

        Assertions.assertEquals(List.of("原事件"), fallback.list);
        Assertions.assertEquals(1, observed.size());
    }

    @Test
    void testDiagnosticFailureDoesNotHideFallbackException() {
        MockProducer<byte[], byte[]> producer = producer(false);
        KafkaAppender<String> appender = configure(new TestKafkaAppender<>(producer), new RecordingEncoder<>(Function.identity()), "application");
        IllegalStateException fallbackFailure = new IllegalStateException("原 fallback 异常");
        List<String> attemptedEvents = new ArrayList<>();
        appender.addAppender(new ListAppender<>() {
            @Override
            public void doAppend(String event) {
                attemptedEvents.add(event);
                throw fallbackFailure;
            }
        });
        appender.start();
        appender.doAppend("原事件");
        List<Status> observed = new ArrayList<>();
        appender.getContext().getStatusManager().add(status -> {
            observed.add(status);
            throw new IllegalArgumentException("用户 StatusListener 异常");
        });
        IllegalStateException actual = Assertions.assertThrows(IllegalStateException.class,
                () -> producer.errorNext(new IllegalArgumentException("发送失败")));

        Assertions.assertSame(fallbackFailure, actual);
        Assertions.assertEquals(List.of("原事件"), attemptedEvents);
        Assertions.assertEquals(1, observed.size());
    }

    @Test
    void testSuccessfulSendHasNoFailureDiagnostic() {
        MockProducer<byte[], byte[]> producer = producer(true);
        KafkaAppender<String> appender = configure(new TestKafkaAppender<>(producer), new RecordingEncoder<>(Function.identity()), "application");
        appender.start();

        appender.doAppend("发送成功");

        Assertions.assertEquals(1, producer.history().size());
        Assertions.assertTrue(errors(appender).isEmpty());
    }

    @Test
    void testFailureDiagnosticLimitBelongsToEachAppender() {
        for (String name : List.of("first-topic", "second-topic")) {
            MockProducer<byte[], byte[]> producer = producer(false);
            producer.sendException = new IllegalStateException("发送失败");
            KafkaAppender<String> appender = configure(new TestKafkaAppender<>(producer), new RecordingEncoder<>(Function.identity()), name);
            appender.start();

            for (int i = 0; i < 3; i++) {
                appender.doAppend("失败事件");
            }

            Assertions.assertEquals(2, errors(appender).size());
        }
    }

    private List<Status> errors(KafkaAppender<?> appender) {
        return appender.getContext().getStatusManager().getCopyOfStatusList().stream()
                .filter(status -> status.getLevel() == Status.ERROR)
                .toList();
    }

    private <E> KafkaAppender<E> configure(KafkaAppender<E> appender, RecordingEncoder<E> encoder, String topic) {
        ContextBase context = new ContextBase();
        appender.setContext(context);
        appender.setName(topic);
        appender.setTopic(topic);
        appender.addProducerConfigValue(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "unused:9092");
        encoder.setContext(context);
        encoder.start();
        appender.setEncoder(encoder);
        appenders.add(appender);
        return appender;
    }

    private <E> ListAppender<E> fallback(KafkaAppender<E> appender, String name) {
        ListAppender<E> fallback = new ListAppender<>();
        fallback.setContext(appender.getContext());
        fallback.setName(name);
        fallback.start();
        appender.addAppender(fallback);
        return fallback;
    }

    private MockProducer<byte[], byte[]> producer(boolean autoComplete) {
        return new MockProducer<>(autoComplete, new ByteArraySerializer(), new ByteArraySerializer());
    }

    private record LogEntry(String message, long timestamp) {
    }

    private static class TestKafkaAppender<E> extends KafkaAppender<E> {

        private final Producer<byte[], byte[]> producer;

        private TestKafkaAppender(Producer<byte[], byte[]> producer) {
            this.producer = producer;
        }

        @Override
        protected Producer<byte[], byte[]> createProducer() {
            return producer;
        }
    }

    private static class RecordingEncoder<E> extends EncoderBase<E> {

        private final Function<E, String> formatter;

        private final List<E> events = new ArrayList<>();

        private RecordingEncoder(Function<E, String> formatter) {
            this.formatter = formatter;
        }

        @Override
        public byte[] headerBytes() {
            return new byte[0];
        }

        @Override
        public byte[] encode(E event) {
            events.add(event);
            return formatter.apply(event).getBytes(StandardCharsets.UTF_8);
        }

        @Override
        public byte[] footerBytes() {
            return new byte[0];
        }
    }

    private static class RoutingDeliveryStrategy implements DeliveryStrategy {

        private Object event;

        @Override
        public <K, V, E> boolean send(Producer<K, V> producer, ProducerRecord<K, V> record, E event, FailedDeliveryCallback<E> callback) {
            this.event = event;
            producer.send(new ProducerRecord<>(record.topic() + ".custom", record.partition(), record.timestamp(), record.key(), record.value()));
            return true;
        }
    }
}
