package com.wind.logging.logback.kafka;

import ch.qos.logback.classic.AsyncAppender;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.FileAppender;
import ch.qos.logback.core.read.ListAppender;
import net.logstash.logback.appender.LoggingEventAsyncDisruptorAppender;
import org.apache.kafka.clients.producer.Callback;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.slf4j.Logger;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class KafkaFallbackLifecycleTests {

    private static final String ENABLED_PROPERTY = "spring.logging.logback.kafka-appender.enabled";

    private final LoggerContext context = new LoggerContext();

    private final List<Appender<ILoggingEvent>> fallbacks = new ArrayList<>();

    private String previousEnabled;

    @TempDir
    Path directory;

    @BeforeEach
    void setUp() {
        previousEnabled = System.getProperty(ENABLED_PROPERTY);
        System.setProperty(ENABLED_PROPERTY, "true");
        context.setMDCAdapter(new LogbackMDCAdapter());
    }

    @AfterEach
    void tearDown() {
        try {
            context.stop();
            fallbacks.forEach(Appender::stop);
        } finally {
            if (previousEnabled == null) {
                System.clearProperty(ENABLED_PROPERTY);
            } else {
                System.setProperty(ENABLED_PROPERTY, previousEnabled);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Dispatch.class)
    void testContextStopsNestedFileAfterProducerCloseCallbacks(Dispatch dispatch) throws Exception {
        CountDownLatch submitted = new CountDownLatch(1);
        MockProducer<byte[], byte[]> producer = new MockProducer<>(false, new ByteArraySerializer(), new ByteArraySerializer()) {
            @Override
            public synchronized Future<RecordMetadata> send(ProducerRecord<byte[], byte[]> record, Callback callback) {
                Future<RecordMetadata> result = super.send(record, callback);
                submitted.countDown();
                return result;
            }

            @Override
            public void close(Duration timeout) {
                errorNext(new IllegalStateException("关闭 Producer 时完成失败回调"));
                super.close(timeout);
            }
        };
        KafkaAppender<ILoggingEvent> kafka = kafka(() -> producer);
        Path file = directory.resolve("fallback.log");
        FileAppender<ILoggingEvent> fallback = new FileAppender<>();
        fallback.setContext(context);
        fallback.setName("fallback-file");
        fallback.setFile(file.toString());
        fallback.setEncoder(encoder());
        fallback.start();
        fallbacks.add(fallback);
        kafka.addAppender(fallback);
        kafka.start();
        context.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(entry(dispatch, kafka));
        context.getLogger("example.Application").info("关闭前的日志");
        Assertions.assertTrue(submitted.await(5, TimeUnit.SECONDS));

        context.stop();

        Assertions.assertTrue(producer.closed());
        Assertions.assertFalse(fallback.isStarted());
        Assertions.assertTrue(Files.readString(file).contains("关闭前的日志"));
    }

    @Test
    void testOrdinaryKafkaStopKeepsSharedFallbackUsableAcrossRestart() {
        MockProducer<byte[], byte[]> producer = new MockProducer<>(true, new ByteArraySerializer(), new ByteArraySerializer());
        KafkaAppender<ILoggingEvent> kafka = kafka(() -> producer);
        ListAppender<ILoggingEvent> fallback = listFallback();
        kafka.addAppender(fallback);
        context.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(fallback);
        kafka.start();

        kafka.stop();
        Assertions.assertTrue(fallback.isStarted());
        context.getLogger("example.Application").info("Kafka 停止后本地仍输出");
        kafka.start();
        kafka.stop();

        Assertions.assertTrue(kafka.isAttached(fallback));
        Assertions.assertTrue(fallback.isStarted());
        Assertions.assertEquals(List.of("Kafka 停止后本地仍输出"), fallback.list.stream().map(ILoggingEvent::getFormattedMessage).toList());
        context.stop();
        Assertions.assertFalse(fallback.isStarted());
    }

    @Test
    void testResetStopsNestedFallbackAndReusedAppenderRegistersAgain() {
        KafkaAppender<ILoggingEvent> kafka = kafka(() -> new MockProducer<>(true, new ByteArraySerializer(), new ByteArraySerializer()));
        ListAppender<ILoggingEvent> fallback = listFallback();
        kafka.addAppender(fallback);
        kafka.start();
        context.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(kafka);

        context.reset();

        Assertions.assertFalse(fallback.isStarted());
        Assertions.assertTrue(kafka.isAttached(fallback));
        fallback.start();
        kafka.start();
        context.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(kafka);
        context.stop();
        Assertions.assertFalse(fallback.isStarted());
    }

    @Test
    void testDetachedFallbackRemainsOwnedByCaller() {
        KafkaAppender<ILoggingEvent> kafka = kafka(() -> new MockProducer<>(true, new ByteArraySerializer(), new ByteArraySerializer()));
        ListAppender<ILoggingEvent> fallback = listFallback();
        kafka.addAppender(fallback);
        kafka.start();
        context.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(kafka);
        Assertions.assertTrue(kafka.detachAppender(fallback));

        context.stop();

        Assertions.assertTrue(fallback.isStarted());
    }

    @Test
    void testFailingFallbackStopDoesNotPreventOtherCleanup() {
        KafkaAppender<ILoggingEvent> kafka = kafka(() -> new MockProducer<>(true, new ByteArraySerializer(), new ByteArraySerializer()));
        ListAppender<ILoggingEvent> failing = new ListAppender<>() {
            @Override
            public void stop() {
                super.stop();
                throw new IllegalStateException("模拟失败输出关闭异常");
            }
        };
        failing.setContext(context);
        failing.start();
        ListAppender<ILoggingEvent> healthy = listFallback();
        kafka.addAppender(failing);
        kafka.addAppender(healthy);
        kafka.start();
        context.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(kafka);
        context.getStatusManager().add(status -> {
            throw new IllegalArgumentException("模拟诊断监听器异常");
        });

        Assertions.assertDoesNotThrow(context::stop);

        Assertions.assertFalse(context.isStarted());
        Assertions.assertFalse(failing.isStarted());
        Assertions.assertFalse(healthy.isStarted());
    }

    private KafkaAppender<ILoggingEvent> kafka(Supplier<Producer<byte[], byte[]>> factory) {
        KafkaAppender<ILoggingEvent> kafka = new KafkaAppender<>() {
            @Override
            protected Producer<byte[], byte[]> createProducer() {
                return factory.get();
            }
        };
        kafka.setContext(context);
        kafka.setName("kafka");
        kafka.setTopic("logs");
        kafka.addProducerConfigValue(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "unused:9092");
        kafka.setEncoder(encoder());
        return kafka;
    }

    private PatternLayoutEncoder encoder() {
        PatternLayoutEncoder encoder = new PatternLayoutEncoder();
        encoder.setContext(context);
        encoder.setPattern("%msg%n");
        encoder.start();
        return encoder;
    }

    private ListAppender<ILoggingEvent> listFallback() {
        ListAppender<ILoggingEvent> fallback = new ListAppender<>();
        fallback.setContext(context);
        fallback.start();
        fallbacks.add(fallback);
        return fallback;
    }

    private Appender<ILoggingEvent> entry(Dispatch dispatch, KafkaAppender<ILoggingEvent> kafka) {
        if (dispatch == Dispatch.DIRECT) {
            return kafka;
        }
        if (dispatch == Dispatch.ASYNC) {
            AsyncAppender async = new AsyncAppender();
            async.setContext(context);
            async.setName("async");
            async.addAppender(kafka);
            async.start();
            return async;
        }
        LoggingEventAsyncDisruptorAppender disruptor = new LoggingEventAsyncDisruptorAppender();
        disruptor.setContext(context);
        disruptor.setName("disruptor");
        disruptor.setAddDefaultStatusListener(false);
        disruptor.addAppender(kafka);
        disruptor.start();
        return disruptor;
    }

    private enum Dispatch {
        DIRECT, ASYNC, DISRUPTOR
    }
}
