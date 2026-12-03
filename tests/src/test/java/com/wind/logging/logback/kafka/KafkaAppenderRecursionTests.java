package com.wind.logging.logback.kafka;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.encoder.EncoderBase;
import ch.qos.logback.core.read.ListAppender;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.slf4j.Logger;
import org.slf4j.MDC;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class KafkaAppenderRecursionTests {

    private static final String ENABLED_PROPERTY = "spring.logging.logback.kafka-appender.enabled";

    private final LoggerContext context = new LoggerContext();

    private final ListAppender<ILoggingEvent> local = new ListAppender<>();

    private String previousEnabled;

    private KafkaAppender<ILoggingEvent> appender;

    @BeforeEach
    void setUp() {
        previousEnabled = System.getProperty(ENABLED_PROPERTY);
        System.setProperty(ENABLED_PROPERTY, "true");
        context.setMDCAdapter(MDC.getMDCAdapter());
        context.getLogger(Logger.ROOT_LOGGER_NAME).setLevel(Level.DEBUG);
        local.setContext(context);
        local.start();
        context.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(local);
    }

    @AfterEach
    void tearDown() {
        if (appender != null) {
            appender.stop();
            appender.detachAndStopAllAppenders();
        }
        context.stop();
        if (previousEnabled == null) {
            System.clearProperty(ENABLED_PROPERTY);
        } else {
            System.setProperty(ENABLED_PROPERTY, previousEnabled);
        }
    }

    @Test
    void testKafkaDiagnosticsStayLocalAndAreNotReplayedToKafka() {
        var producer = producer();
        appender = install(() -> producer);
        ListAppender<ILoggingEvent> fallback = new ListAppender<>();
        fallback.setContext(context);
        fallback.start();
        appender.addAppender(fallback);

        for (String name : List.of("org.apache.kafka", "org.apache.kafka.clients.NetworkClient",
                "org.apache.kafka.common.network.Selector")) {
            context.getLogger(name).warn("诊断 {}", name);
        }
        context.getLogger("org.apache.kafkautils.Application").info("相似前缀业务日志");
        context.getLogger("example.Application").info("普通业务日志");

        Assertions.assertEquals(List.of("相似前缀业务日志", "普通业务日志"), sentMessages(producer));
        Assertions.assertEquals(5, local.list.size());
        Assertions.assertTrue(fallback.list.isEmpty());
    }

    @Test
    void testProducerConstructionDiagnosticsDoNotReenterCreation() throws Exception {
        var producer = producer();
        AtomicInteger creations = new AtomicInteger();
        appender = install(() -> {
            creations.incrementAndGet();
            context.getLogger("org.apache.kafka.clients.producer.KafkaProducer").debug("开始创建");
            context.getLogger("org.apache.kafka.common.metrics.Metrics").debug("初始化指标");
            return producer;
        });

        logWithDeadline("触发创建");

        Assertions.assertEquals(1, creations.get());
        Assertions.assertEquals(List.of("触发创建"), sentMessages(producer));
        Assertions.assertEquals(3, local.list.size());
    }

    @Test
    void testUserFactoryLoggingCannotWaitForItsOwnProducer() throws Exception {
        var producer = producer();
        appender = install(() -> {
            context.getLogger("example.Credentials").debug("读取凭据");
            return producer;
        });

        logWithDeadline("业务日志");

        Assertions.assertEquals(List.of("业务日志"), sentMessages(producer));
        Assertions.assertEquals(List.of("业务日志", "读取凭据"), local.list.stream()
                .map(ILoggingEvent::getFormattedMessage).toList());
    }

    @Test
    void testDiagnosticsAfterStopCannotBeReplayedAfterRestart() {
        var first = producer();
        var second = producer();
        AtomicInteger creations = new AtomicInteger();
        appender = install(() -> creations.getAndIncrement() == 0 ? first : second);
        context.getLogger("example.Application").info("第一次启动");
        appender.stop();
        context.getLogger("org.apache.kafka.clients.producer.KafkaProducer").info("关闭诊断");

        appender.start();
        context.getLogger("example.Application").info("第二次启动");

        Assertions.assertTrue(first.closed());
        Assertions.assertEquals(List.of("第一次启动"), sentMessages(first));
        Assertions.assertEquals(List.of("第二次启动"), sentMessages(second));
        Assertions.assertEquals(3, local.list.size());
    }

    @Test
    void testRestartKeepsReentryProtectionForPreviousCallStack() throws Exception {
        var producer = producer();
        appender = install(() -> producer);
        CountDownLatch preparing = new CountDownLatch(1);
        CountDownLatch releasePreparation = new CountDownLatch(1);
        appender.setKeyingStrategy(event -> {
            if ("旧事件".equals(event.getMessage())) {
                preparing.countDown();
                try {
                    Assertions.assertTrue(releasePreparation.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(exception);
                }
                context.getLogger("example.CustomKeying").info("旧调用栈中的诊断");
            }
            return null;
        });

        try (var executor = Executors.newSingleThreadExecutor()) {
            var oldCall = executor.submit(() -> context.getLogger("example.Application").info("旧事件"));
            try {
                Assertions.assertTrue(preparing.await(5, TimeUnit.SECONDS));
                appender.stop();
                appender.start();
                context.getLogger("example.Application").info("新事件");
            } finally {
                releasePreparation.countDown();
            }
            oldCall.get(2, TimeUnit.SECONDS);
        }

        Assertions.assertEquals(List.of("新事件"), sentMessages(producer));
        Assertions.assertEquals(List.of("旧事件", "新事件", "旧调用栈中的诊断"), local.list.stream()
                .map(ILoggingEvent::getFormattedMessage).toList());
    }

    private void logWithDeadline(String message) throws Exception {
        try (var executor = Executors.newSingleThreadExecutor()) {
            var result = executor.submit(() -> context.getLogger("example.Application").info(message));
            try {
                Assertions.assertDoesNotThrow(() -> result.get(2, TimeUnit.SECONDS),
                        "日志处理不能因再次进入同一 Appender 而等待自身创建完成");
            } finally {
                // 旧实现自等待时，停止生命周期唤醒等待者，确保失败测试不会挂住。
                appender.stop();
                result.get(2, TimeUnit.SECONDS);
            }
        }
    }

    private KafkaAppender<ILoggingEvent> install(Supplier<Producer<byte[], byte[]>> factory) {
        KafkaAppender<ILoggingEvent> result = new KafkaAppender<>() {
            @Override
            protected Producer<byte[], byte[]> createProducer() {
                return factory.get();
            }
        };
        result.setContext(context);
        result.setName("kafka-recursion");
        result.setTopic("logs");
        result.addProducerConfigValue(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "unused:9092");
        EncoderBase<ILoggingEvent> encoder = new EncoderBase<>() {
            @Override
            public byte[] headerBytes() {
                return new byte[0];
            }

            @Override
            public byte[] encode(ILoggingEvent event) {
                return event.getFormattedMessage().getBytes(StandardCharsets.UTF_8);
            }

            @Override
            public byte[] footerBytes() {
                return new byte[0];
            }
        };
        encoder.setContext(context);
        encoder.start();
        result.setEncoder(encoder);
        result.start();
        context.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(result);
        return result;
    }

    private MockProducer<byte[], byte[]> producer() {
        return new MockProducer<>(true, new ByteArraySerializer(), new ByteArraySerializer());
    }

    private List<String> sentMessages(MockProducer<byte[], byte[]> producer) {
        return producer.history().stream()
                .map(record -> new String(record.value(), StandardCharsets.UTF_8)).toList();
    }
}
