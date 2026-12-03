package com.wind.logging.logback.middleware;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.AppenderBase;
import ch.qos.logback.core.encoder.Encoder;
import ch.qos.logback.core.filter.Filter;
import ch.qos.logback.core.spi.AppenderAttachable;
import ch.qos.logback.core.spi.FilterReply;
import ch.qos.logback.core.status.Status;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wind.common.WindConstants;
import com.wind.logging.logback.kafka.KafkaAppenderConfig;
import com.wind.server.logging.WindLoggingApplicationListener;
import com.wind.trace.WindTraceContext;
import com.wind.trace.WindTracer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.spi.MDCAdapter;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.boot.logging.LoggingInitializationContext;
import org.springframework.boot.logging.logback.LogbackLoggingSystem;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 使用消费者相同的原 XML 组合验证分类快照；只替代 Kafka 传输，不替代编码和异步组件。
 */
@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock(Resources.SYSTEM_PROPERTIES)
@ResourceLock("logback")
class MiddlewareClassificationIntegrationTests {

    @TempDir
    Path logDirectory;

    private Properties previousProperties;

    private Map<String, String> previousMdc;

    private LoggerContext context;

    private MDCAdapter previousReader;

    private LogbackLoggingSystem loggingSystem;

    private final CountDownLatch releaseOutputs = new CountDownLatch(1);

    @BeforeEach
    void setUp() {
        previousProperties = (Properties) System.getProperties().clone();
        previousMdc = MDC.getCopyOfContextMap();
        System.setProperty("spring.logging.logback.kafka-appender.enabled", "false");
        context = (LoggerContext) LoggerFactory.getILoggerFactory();
        previousReader = context.getMDCAdapter();
        context.setMDCAdapter(MDC.getMDCAdapter());
        loggingSystem = new LogbackLoggingSystem(getClass().getClassLoader());
        loggingSystem.cleanUp();
        context.stop();
        context.reset();
        MDC.clear();
    }

    @AfterEach
    void tearDown() throws Exception {
        releaseOutputs.countDown();
        try {
            stopOutputAppenders();
            assertNoLogbackErrors();
        } finally {
            context.stop();
            loggingSystem.cleanUp();
            context.reset();
            context.setMDCAdapter(previousReader);
            System.setProperties(previousProperties);
            if (previousMdc == null) {
                MDC.clear();
            } else {
                MDC.setContextMap(previousMdc);
            }
            JoranConfigurator configurator = new JoranConfigurator();
            configurator.setContext(context);
            configurator.doConfigure(getClass().getClassLoader().getResource("logback.xml"));
            context.start();
        }
    }

    /**
     * 两个异步消费端等待全部调用结束后才继续，验证后续分类和 MDC 清理不会串入已提交事件。
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testAlternatingEventsKeepClassificationForSiftingAndJson(boolean scoped) throws Exception {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("classification-test", Map.of(
                "spring.application.name", "compat-app", "spring.profiles.active", "prod",
                "logging.file.path", logDirectory.toString(), "spring.kafka.log.bootstrap-servers", "127.0.0.1:1",
                "spring.kafka.log.topic", "classification-test", "spring.output.ansi.enabled", "never")));
        loggingSystem.beforeInitialize();
        loggingSystem.initialize(new LoggingInitializationContext(environment),
                "classpath:compatibility/logback-profiles.xml", null);
        if (scoped) {
            new WindLoggingApplicationListener().onApplicationEvent(new ApplicationEnvironmentPreparedEvent(
                    new DefaultBootstrapContext(), new SpringApplication(getClass()), new String[0], environment));
        }

        CountDownLatch middlewareWaiting = new CountDownLatch(1);
        Appender<ILoggingEvent> middleware = attached(context.getLogger("org.redisson"), "DISRUPTOR_MIDDLEWARE", "MIDDLEWARE");
        middleware.addFilter(new Filter<>() {
            @Override
            public FilterReply decide(ILoggingEvent event) {
                middlewareWaiting.countDown();
                awaitOutputRelease();
                return FilterReply.NEUTRAL;
            }
        });

        Appender<ILoggingEvent> kafka = attached(context.getLogger(Logger.ROOT_LOGGER_NAME), "DISRUPTOR_KAFKA", "KAFKA");
        Field encoderField = KafkaAppenderConfig.class.getDeclaredField("encoder");
        encoderField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Encoder<ILoggingEvent> encoder = (Encoder<ILoggingEvent>) encoderField.get(kafka);
        assertNotNull(encoder);
        ObjectMapper mapper = new ObjectMapper();
        List<JsonNode> encoded = new ArrayList<>();
        CountDownLatch jsonWaiting = new CountDownLatch(1);
        AppenderBase<ILoggingEvent> jsonOutput = new AppenderBase<>() {
            @Override
            protected void append(ILoggingEvent event) {
                // 安装诊断可能仍在异步队列中，本用例只统计安装后的业务分类序列。
                if (WindLoggingApplicationListener.class.getName().equals(event.getLoggerName())) {
                    return;
                }
                jsonWaiting.countDown();
                awaitOutputRelease();
                try {
                    encoded.add(mapper.readTree(encoder.encode(event)));
                } catch (Exception failure) {
                    throw new IllegalStateException("原 Kafka Encoder 输出无法解析", failure);
                }
            }
        };
        jsonOutput.setContext(context);
        jsonOutput.setName("classification-json-observer");
        jsonOutput.start();
        @SuppressWarnings("unchecked")
        AppenderAttachable<ILoggingEvent> kafkaAsync = (AppenderAttachable<ILoggingEvent>)
                context.getLogger(Logger.ROOT_LOGGER_NAME).getAppender("DISRUPTOR_KAFKA");
        kafkaAsync.addAppender(jsonOutput);

        String unmappedRoute = "compatibility.middleware.classificationOnly";
        MiddlewareTagTurboFilter.mapping("custom-sdk", unmappedRoute);
        var application = context.getLogger("compatibility.application.Alternating");
        var redisson = context.getLogger("org.redisson.client.Client");
        var oss = context.getLogger("com.aliyun.oss.Client");
        var classificationOnly = context.getLogger(unmappedRoute + ".Client");
        try {
            inRequest(scoped, "A", () -> {
                redisson.info("redisson-A");
                assertTrue(middlewareWaiting.await(5, TimeUnit.SECONDS));
                assertTrue(jsonWaiting.await(5, TimeUnit.SECONDS));
                application.info("app-A");
                oss.info("oss-A");
                classificationOnly.info("custom-A");
                context.getLogger("com.alibaba.nacos.client.naming").info("nacos-A");
                context.getLogger("RocketmqClient").info("rocketmq-A");
                context.getLogger("org.apache.kafka.clients.NetworkClient").info("kafka-A");
                context.getLogger("sentinelRecordLogger").info("sentinel-A");
                assertTrue(classificationOnly.isAdditive());
                assertFalse(classificationOnly.iteratorForAppenders().hasNext());
                return null;
            });

            inRequest(scoped, "B", () -> {
                application.info("app-B");
                redisson.info("redisson-B");
                application.info("app-after-B");
                return null;
            });
            assertEquals("unknown", MDC.get(WindConstants.MIDDLEWARE_MDC_VARIABLE_NAME));

            assertEquals(Level.INFO, oss.getEffectiveLevel());
            assertFalse(oss.isDebugEnabled());
            assertEquals("oss", MDC.get(WindConstants.MIDDLEWARE_MDC_VARIABLE_NAME), "保留等级探测写 MDC 的兼容限制");
            assertEquals(scoped ? null : "tenant-B", MDC.get("tenantId"));
            MDC.clear();
        } finally {
            releaseOutputs.countDown();
        }
        stopOutputAppenders();
        assertNoLogbackErrors();

        Map<String, String> expectedTypes = Map.ofEntries(Map.entry("redisson-A", "redisson"), Map.entry("redisson-B", "redisson"),
                Map.entry("oss-A", "oss"), Map.entry("custom-A", "custom-sdk"), Map.entry("app-A", "unknown"),
                Map.entry("app-B", "unknown"), Map.entry("app-after-B", "unknown"), Map.entry("nacos-A", "nacos"),
                Map.entry("rocketmq-A", "rocketmq"), Map.entry("kafka-A", "kafka"), Map.entry("sentinel-A", "sentinel"));
        assertEquals(expectedTypes.size(), encoded.size(), () -> encoded.stream().map(record -> record.path("message").asText()).toList().toString());
        Map<String, JsonNode> byMessage = encoded.stream()
                .collect(Collectors.toMap(record -> record.path("message").asText(), Function.identity()));
        assertEquals(expectedTypes.keySet(), byMessage.keySet());
        expectedTypes.forEach((message, type) -> {
            JsonNode record = byMessage.get(message);
            assertEquals(type, record.path("middlewareType").asText(), message);
            String request = message.endsWith("A") ? "A" : "B";
            assertEquals("trace-" + request, record.path("A-TraceId").asText(), message);
            assertEquals("tenant-" + request, record.path("tenantId").asText(), message);
        });
        assertFileMessages("compat-app.log", Set.of("app-A", "app-B", "app-after-B", "custom-A",
                "nacos-A", "rocketmq-A", "kafka-A", "sentinel-A"), expectedTypes.keySet());
        assertFileMessages("redisson.log", Set.of("redisson-A", "redisson-B"), expectedTypes.keySet());
        assertFileMessages("oss.log", Set.of("oss-A"), expectedTypes.keySet());
        assertFalse(Files.exists(logDirectory.resolve("custom-sdk.log")), "只有 mapping 不会新增文件路由");
        for (String middlewareType : List.of("nacos", "rocketmq", "kafka", "sentinel")) {
            assertFalse(Files.exists(logDirectory.resolve(middlewareType + ".log")), "新增分类沿用现有应用日志路由");
        }
    }

    private void inRequest(boolean scoped, String request, Callable<Void> action) throws Exception {
        if (scoped) {
            WindTraceContext trace = WindTraceContext.withTrace("trace-" + request, Map.of("tenantId", "tenant-" + request));
            WindTracer.TRACER.callWithContext(trace, action);
        } else {
            MDC.put("tenantId", "tenant-" + request);
            MDC.put(WindConstants.TRACE_ID_NAME, "trace-" + request);
            action.call();
        }
    }

    private void assertFileMessages(String name, Set<String> expected, Set<String> allMessages) throws Exception {
        List<String> lines = Files.readAllLines(logDirectory.resolve(name));
        assertFalse(lines.stream().anyMatch(line -> line.contains("PARSER_ERROR")), name);
        for (String message : allMessages) {
            long occurrences = lines.stream().filter(line -> line.endsWith(" : " + message)).count();
            assertEquals(expected.contains(message) ? 1L : 0L, occurrences, name + ": " + message);
        }
    }

    private void awaitOutputRelease() {
        try {
            if (!releaseOutputs.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("等待测试释放异步输出超时");
            }
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("异步输出测试被中断", failure);
        }
    }

    @SuppressWarnings("unchecked")
    private Appender<ILoggingEvent> attached(Logger logger, String wrapperName, String targetName) {
        AppenderAttachable<ILoggingEvent> wrapper = assertInstanceOf(AppenderAttachable.class, logger.getAppender(wrapperName));
        Appender<ILoggingEvent> target = wrapper.getAppender(targetName);
        assertNotNull(target, targetName);
        return target;
    }

    private void stopOutputAppenders() {
        Set<Appender<ILoggingEvent>> appenders = Collections.newSetFromMap(new IdentityHashMap<>());
        context.getLoggerList().forEach(logger -> logger.iteratorForAppenders().forEachRemaining(appenders::add));
        appenders.forEach(Appender::stop);
    }

    private void assertNoLogbackErrors() {
        List<String> errors = context.getStatusManager().getCopyOfStatusList().stream()
                .filter(status -> status.getEffectiveLevel() >= Status.ERROR).map(Object::toString).toList();
        assertTrue(errors.isEmpty(), () -> "分类与输出过程中不应出现 Logback ERROR: " + errors);
    }
}
