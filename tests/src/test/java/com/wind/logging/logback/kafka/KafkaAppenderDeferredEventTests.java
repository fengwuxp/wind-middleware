package com.wind.logging.logback.kafka;

import ch.qos.logback.classic.AsyncAppender;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.AppenderBase;
import ch.qos.logback.core.encoder.EncoderBase;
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
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class KafkaAppenderDeferredEventTests {

    private static final String ENABLED_PROPERTY = "spring.logging.logback.kafka-appender.enabled";

    private final LoggerContext context = new LoggerContext();

    private final LogbackMDCAdapter mdc = new LogbackMDCAdapter();

    private AppenderBase<ILoggingEvent> fallback;

    private String previousEnabled;

    @BeforeEach
    void setUp() {
        previousEnabled = System.getProperty(ENABLED_PROPERTY);
        System.setProperty(ENABLED_PROPERTY, "true");
        context.setMDCAdapter(mdc);
    }

    @AfterEach
    void tearDown() {
        try {
            context.stop();
            if (fallback != null) {
                fallback.stop();
            }
        } finally {
            mdc.clear();
            if (previousEnabled == null) {
                System.clearProperty(ENABLED_PROPERTY);
            } else {
                System.setProperty(ENABLED_PROPERTY, previousEnabled);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Dispatch.class)
    void testDelayedFailureKeepsOriginalContextAndEventIdentity(Dispatch dispatch) throws Exception {
        CountDownLatch submitted = new CountDownLatch(1);
        MockProducer<byte[], byte[]> producer = new MockProducer<>(false, new ByteArraySerializer(), new ByteArraySerializer()) {
            @Override
            public synchronized Future<RecordMetadata> send(ProducerRecord<byte[], byte[]> record, Callback callback) {
                Future<RecordMetadata> result = super.send(record, callback);
                submitted.countDown();
                return result;
            }
        };
        AtomicReference<ILoggingEvent> encoded = new AtomicReference<>();
        AtomicReference<ILoggingEvent> failed = new AtomicReference<>();
        AtomicReference<Map<String, String>> failedMdc = new AtomicReference<>();
        AtomicReference<String> failedThread = new AtomicReference<>();
        KafkaAppender<ILoggingEvent> kafka = new KafkaAppender<>() {
            @Override
            protected Producer<byte[], byte[]> createProducer() {
                return producer;
            }
        };
        kafka.setContext(context);
        kafka.setName("kafka");
        kafka.setTopic("logs");
        kafka.addProducerConfigValue(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "unused:9092");
        EncoderBase<ILoggingEvent> encoder = new EncoderBase<>() {
            @Override
            public byte[] headerBytes() {
                return new byte[0];
            }

            @Override
            public byte[] encode(ILoggingEvent event) {
                encoded.set(event);
                return event.getFormattedMessage().getBytes(StandardCharsets.UTF_8);
            }

            @Override
            public byte[] footerBytes() {
                return new byte[0];
            }
        };
        encoder.setContext(context);
        encoder.start();
        kafka.setEncoder(encoder);
        fallback = new AppenderBase<>() {
            @Override
            protected void append(ILoggingEvent event) {
                failed.set(event);
                failedMdc.set(Map.copyOf(event.getMDCPropertyMap()));
                failedThread.set(event.getThreadName());
            }
        };
        fallback.setContext(context);
        fallback.start();
        kafka.addAppender(fallback);
        kafka.start();
        Appender<ILoggingEvent> entry = entry(dispatch, kafka);
        context.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(entry);
        mdc.put("traceId", "original-request");
        String originalThread = Thread.currentThread().getName();
        LoggingEvent event = new LoggingEvent();
        event.setLoggerContext(context);
        event.setLoggerName("example.Application");
        event.setLevel(Level.INFO);
        event.setMessage("原始请求日志");

        entry.doAppend(event);
        Assertions.assertTrue(submitted.await(5, TimeUnit.SECONDS));
        mdc.clear();
        try (var executor = Executors.newSingleThreadExecutor()) {
            boolean completed = executor.submit(() -> {
                mdc.put("traceId", "callback-context");
                try {
                    return producer.errorNext(new IllegalStateException("模拟延迟投递失败"));
                } finally {
                    mdc.clear();
                }
            }).get(5, TimeUnit.SECONDS);
            Assertions.assertTrue(completed);
        }

        Assertions.assertSame(event, encoded.get());
        Assertions.assertSame(event, failed.get());
        Assertions.assertEquals(Map.of("traceId", "original-request"), failedMdc.get());
        Assertions.assertEquals(originalThread, failedThread.get());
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
