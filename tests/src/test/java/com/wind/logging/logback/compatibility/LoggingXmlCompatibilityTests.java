package com.wind.logging.logback.compatibility;

import ch.qos.logback.classic.AsyncAppender;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.encoder.Encoder;
import ch.qos.logback.core.rolling.RollingFileAppender;
import ch.qos.logback.core.rolling.TimeBasedRollingPolicy;
import ch.qos.logback.core.spi.AppenderAttachable;
import ch.qos.logback.core.status.Status;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wind.common.WindConstants;
import com.wind.logging.logback.kafka.KafkaAppender;
import com.wind.logging.logback.kafka.KafkaAppenderConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.logging.LoggingInitializationContext;
import org.springframework.boot.logging.logback.LogbackLoggingSystem;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 使用原资源和真实 Boot 日志初始化验证输出，不连接 Kafka broker。
 */
@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock(Resources.SYSTEM_PROPERTIES)
@ResourceLock("logback")
class LoggingXmlCompatibilityTests {

    private static final String APPLICATION_NAME = "compat-app";

    private static final String RESOURCE_ROOT = "com/wind/logging/logback/";

    private static final Set<String> KAFKA_FIELDS = Set.of(
            "date", "A-TraceId", "spanId", "parentSpanId", "tenant", "tenantId", "userId", "appName", "env",
            "requestUrl", "requestSourceIp", "requestSourceHost", "requestSourceReferer", "userAgent", "podIp",
            "middlewareType", "thread", "virtualThreadId", "logger", "message", "level", "stack_trace");

    @TempDir
    Path logDirectory;

    private Properties previousSystemProperties;

    private Map<String, String> previousMdc;

    private PrintStream previousOutput;

    private ByteArrayOutputStream consoleOutput;

    private PrintStream capturedOutput;

    private LoggerContext loggerContext;

    private LogbackLoggingSystem loggingSystem;

    @BeforeEach
    void setUp() {
        previousSystemProperties = (Properties) System.getProperties().clone();
        previousMdc = MDC.getCopyOfContextMap();
        previousOutput = System.out;
        consoleOutput = new ByteArrayOutputStream();
        capturedOutput = new PrintStream(consoleOutput, true, StandardCharsets.UTF_8);
        System.setOut(capturedOutput);
        System.setProperty("spring.logging.logback.kafka-appender.enabled", "false");
        loggerContext = (LoggerContext) LoggerFactory.getILoggerFactory();
        loggingSystem = new LogbackLoggingSystem(getClass().getClassLoader());
        loggingSystem.cleanUp();
        loggerContext.stop();
        loggerContext.reset();
        MDC.clear();
    }

    @AfterEach
    void tearDown() throws Exception {
        try {
            stopConfiguredAppenders();
            assertNoLogbackErrors();
        } finally {
            try {
                loggerContext.stop();
                loggingSystem.cleanUp();
                loggerContext.reset();
            } finally {
                System.setProperties(previousSystemProperties);
                System.setOut(previousOutput);
                capturedOutput.close();
                if (previousMdc == null) {
                    MDC.clear();
                } else {
                    MDC.setContextMap(previousMdc);
                }
                JoranConfigurator configurator = new JoranConfigurator();
                configurator.setContext(loggerContext);
                configurator.doConfigure(getClass().getClassLoader().getResource("logback.xml"));
                loggerContext.start();
            }
        }
    }

    @Test
    void testAllLegacyResourcesHaveOneClasspathOwner() throws Exception {
        List<String> resources = List.of("wind.xml", "app-appender.xml", "kafka-appender.xml",
                "middleware-appender.xml", "async-appender.xml", "logback-safety.xml",
                "profiles/logback-dev.xml", "profiles/logback-sit.xml", "profiles/logback-pre.xml",
                "profiles/logback-prod.xml");
        for (String resource : resources) {
            var locations = Collections.list(getClass().getClassLoader().getResources(RESOURCE_ROOT + resource));
            assertEquals(1, locations.size(), resource + " 必须可引用且只有一个资源所有者");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"dev", "sit", "pre", "prod"})
    void testProfilesKeepApplicationAndMiddlewareRoutes(String profile) throws Exception {
        configure("logback-profiles.xml", profile);
        var root = loggerContext.getLogger(Logger.ROOT_LOGGER_NAME);
        assertEquals(Level.INFO, root.getLevel());
        for (String name : List.of("DISRUPTOR_CONSOLE", "DISRUPTOR_APP", "DISRUPTOR_APP_ERROR", "DISRUPTOR_KAFKA")) {
            assertNotNull(root.getAppender(name), "原 profile 必须保留 " + name);
        }
        assertNotNull(childAppender("DISRUPTOR_KAFKA", "KAFKA"));
        assertEquals(Level.WARN, loggerContext.getLogger("org.apache.http.wire").getEffectiveLevel());
        assertEquals(Level.WARN, loggerContext.getLogger("okhttp3.logging").getEffectiveLevel());

        var application = loggerContext.getLogger("compatibility.application");
        MDC.put(WindConstants.TRACE_ID_NAME, "trace-profile");
        application.debug("application-debug");
        application.info("application-info");
        application.error("application-error", new IllegalStateException("application-failure"));
        Map<String, String> middleware = Map.of(
                "com.aliyun.oss.client", "oss",
                "com.aliyun.kms20160120.client", "kms",
                "org.apache.shardingsphere.elasticjob.worker", "elasticjob",
                "com.wind.elasticjob.worker", "elasticjob",
                "org.redisson.client", "redisson");
        middleware.forEach((name, type) -> loggerContext.getLogger(name).error("middleware-event {}", name,
                new IllegalArgumentException("middleware-failure " + name)));
        stopConfiguredAppenders();
        assertNoLogbackErrors();

        String applicationLog = Files.readString(logDirectory.resolve(APPLICATION_NAME + ".log"));
        String errorLog = Files.readString(logDirectory.resolve(APPLICATION_NAME + "-error.log"));
        assertTrue(applicationLog.contains("application-info"));
        assertTrue(applicationLog.contains("application-error"));
        assertTrue(applicationLog.contains("IllegalStateException: application-failure"));
        assertTrue(applicationLog.contains("trace-profile"));
        assertFalse(applicationLog.contains("PARSER_ERROR"));
        assertFalse(applicationLog.contains("application-debug"));
        assertFalse(applicationLog.contains("middleware-event"));
        assertTrue(errorLog.contains("application-error"));
        assertTrue(errorLog.contains("IllegalStateException: application-failure"));
        assertFalse(errorLog.contains("PARSER_ERROR"));
        assertFalse(errorLog.contains("application-info"));
        assertFalse(errorLog.contains("middleware-event"));
        for (Map.Entry<String, String> entry : middleware.entrySet()) {
            String middlewareLog = Files.readString(logDirectory.resolve(entry.getValue() + ".log"));
            assertTrue(middlewareLog.contains("middleware-event " + entry.getKey()));
            assertTrue(middlewareLog.contains("IllegalArgumentException: middleware-failure " + entry.getKey()));
            assertTrue(middlewareLog.contains("testProfilesKeepApplicationAndMiddlewareRoutes"));
            assertFalse(middlewareLog.contains("PARSER_ERROR"));
            assertFalse(middlewareLog.contains("application-info"));
        }
        String console = consoleOutput.toString(StandardCharsets.UTF_8);
        assertTrue(console.contains("application-info"));
        assertTrue(console.contains("application-error"));
        assertTrue(console.contains("middleware-event org.redisson.client"));
        assertTrue(console.contains("IllegalStateException: application-failure"));
        assertFalse(console.contains("PARSER_ERROR"));
    }

    @Test
    void testNativeAsyncResourceKeepsOutputAndQueueConfiguration() throws Exception {
        configure("logback-native-async.xml", "dev");
        var root = loggerContext.getLogger(Logger.ROOT_LOGGER_NAME);
        for (String name : List.of("ASYNC_CONSOLE", "ASYNC_APP", "ASYNC_APP_ERROR")) {
            AsyncAppender appender = assertInstanceOf(AsyncAppender.class, root.getAppender(name));
            assertEquals(4096, appender.getQueueSize());
            assertEquals(0, appender.getDiscardingThreshold());
            assertTrue(appender.isNeverBlock());
        }
        var logger = loggerContext.getLogger("compatibility.nativeAsync");
        logger.info("native-async-info");
        logger.error("native-async-error", new IllegalStateException("native-async-failure"));
        stopConfiguredAppenders();
        assertNoLogbackErrors();

        String applicationLog = Files.readString(logDirectory.resolve(APPLICATION_NAME + ".log"));
        String errorLog = Files.readString(logDirectory.resolve(APPLICATION_NAME + "-error.log"));
        assertTrue(applicationLog.contains("native-async-info"));
        assertTrue(applicationLog.contains("native-async-error"));
        assertTrue(errorLog.contains("native-async-error"));
        assertTrue(errorLog.contains("IllegalStateException: native-async-failure"));
        assertFalse(errorLog.contains("native-async-info"));
        assertFalse(applicationLog.contains("PARSER_ERROR"));
        assertFalse(errorLog.contains("PARSER_ERROR"));
        assertTrue(consoleOutput.toString(StandardCharsets.UTF_8).contains("native-async-info"));
    }

    @Test
    void testDefaultProducerAndFileConfigurationRemainAvailable() throws Exception {
        configure("logback-profiles.xml", "prod");
        KafkaAppender<?> kafka = assertInstanceOf(KafkaAppender.class, childAppender("DISRUPTOR_KAFKA", "KAFKA"));
        Map<String, Object> properties = kafka.getProducerConfig();
        assertEquals("all", properties.get("acks"));
        assertEquals("3", properties.get("retries"));
        assertEquals("zstd", properties.get("compression.type"));
        assertEquals("32768", properties.get("batch.size"));
        assertEquals("10", properties.get("linger.ms"));
        assertEquals("33554432", properties.get("buffer.memory"));
        assertEquals("2097152", properties.get("max.request.size"));
        assertEquals("true", properties.get("enable.idempotence"));
        assertEquals("120000", properties.get("delivery.timeout.ms"));
        assertFalse(properties.containsKey("max.block.ms"));
        assertTrue(kafka.isAppendTimestamp());
        assertEquals("compatibility-logs", loggerContext.getProperty("KAFKA_TOPIC"));

        RollingFileAppender<?> application = assertInstanceOf(RollingFileAppender.class, childAppender("DISRUPTOR_APP", "APP"));
        TimeBasedRollingPolicy<?> rolling = assertInstanceOf(TimeBasedRollingPolicy.class, application.getRollingPolicy());
        assertEquals(30, rolling.getMaxHistory());
        assertFalse(rolling.isCleanHistoryOnStart());
        assertEquals(logDirectory.resolve(APPLICATION_NAME + ".log").toString(), application.getFile());
        assertTrue(rolling.getFileNamePattern().endsWith(APPLICATION_NAME + ".log.%d{yyyy-MM-dd}.%i.gz"));
    }

    @Test
    void testOriginalKafkaEncoderPreservesFieldsEscapingAndThrowable() throws Exception {
        configure("logback-kafka-json.xml", "prod");
        Encoder<ILoggingEvent> encoder = configuredKafkaEncoder();
        String argument = "订单\"42\\分支\n下一行";
        IllegalStateException failure = new IllegalStateException("失败\"原因\\路径\n详情");
        LoggingEvent event = new LoggingEvent(getClass().getName(), loggerContext.getLogger("compatibility.json"),
                Level.ERROR, "处理结果 {}", failure, new Object[]{argument});
        event.setThreadName("compatibility-thread");
        event.setTimeStamp(1700000000123L);
        event.setMDCPropertyMap(Map.ofEntries(
                Map.entry(WindConstants.TRACE_ID_NAME, "trace-42"), Map.entry(WindConstants.SPAND_ID_NAME, "span-7"),
                Map.entry(WindConstants.PARENT_SPAND_ID_NAME, "span-1"),
                Map.entry("tenant", "租户"), Map.entry("tenantId", "tenant-1"), Map.entry("userId", "user-2"),
                Map.entry("requestUrl", "/orders?value=\"42\""), Map.entry("requestSourceIp", "192.0.2.1"),
                Map.entry("requestSourceHost", "example.test"), Map.entry("requestSourceReferer", "https://example.test/"),
                Map.entry("userAgent", "compatibility-client"), Map.entry("localhostIpv4", "192.0.2.2"),
                Map.entry(WindConstants.MIDDLEWARE_MDC_VARIABLE_NAME, "oss"), Map.entry("virtualThreadId", "v-3")));

        JsonNode json = new ObjectMapper().readTree(encoder.encode(event));
        Set<String> fields = new LinkedHashSet<>();
        json.fieldNames().forEachRemaining(fields::add);
        assertEquals(KAFKA_FIELDS, fields);
        assertEquals("处理结果 " + argument, json.path("message").asText());
        assertEquals("trace-42", json.path("A-TraceId").asText());
        assertEquals("span-7", json.path("spanId").asText());
        assertEquals("span-1", json.path("parentSpanId").asText());
        assertEquals("oss", json.path("middlewareType").asText());
        assertEquals("192.0.2.2", json.path("podIp").asText());
        assertEquals(APPLICATION_NAME, json.path("appName").asText());
        assertEquals("prod", json.path("env").asText());
        assertEquals("compatibility-thread", json.path("thread").asText());
        assertEquals("ERROR", json.path("level").asText());
        assertEquals("compatibility.json", json.path("logger").asText());
        assertEquals(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withZone(ZoneId.systemDefault())
                .format(Instant.ofEpochMilli(1700000000123L)), json.path("date").asText());
        for (Map.Entry<String, String> entry : event.getMDCPropertyMap().entrySet()) {
            if (!Set.of(WindConstants.TRACE_ID_NAME, WindConstants.SPAND_ID_NAME,
                    WindConstants.PARENT_SPAND_ID_NAME, WindConstants.MIDDLEWARE_MDC_VARIABLE_NAME, "localhostIpv4").contains(entry.getKey())) {
                assertEquals(entry.getValue(), json.path(entry.getKey()).asText(), entry.getKey());
            }
        }
        assertTrue(json.path("stack_trace").asText().contains("IllegalStateException: " + failure.getMessage()));
        assertTrue(json.path("stack_trace").asText().contains("testOriginalKafkaEncoderPreservesFieldsEscapingAndThrowable"));
    }

    @Test
    void testOriginalKafkaEncoderKeepsEmptyContextAndUnknownEnvironment() throws Exception {
        configure("logback-kafka-json.xml", null);
        LoggingEvent event = new LoggingEvent(getClass().getName(), loggerContext.getLogger("compatibility.empty"),
                Level.INFO, "without-context", null, null);
        event.setMDCPropertyMap(Map.of());
        JsonNode json = new ObjectMapper().readTree(configuredKafkaEncoder().encode(event));

        assertEquals("unkown", json.path("env").asText());
        assertEquals("", json.path("A-TraceId").asText());
        assertEquals("", json.path("spanId").asText());
        assertEquals("", json.path("parentSpanId").asText());
        assertEquals("", json.path("tenantId").asText());
        assertEquals("", json.path("podIp").asText());
        assertEquals("", json.path("stack_trace").asText());
        assertEquals("without-context", json.path("message").asText());
    }

    private void configure(String resource, String profile) {
        Map<String, Object> properties = new HashMap<>();
        properties.put("spring.application.name", APPLICATION_NAME);
        properties.put("logging.file.path", logDirectory.toString());
        properties.put("spring.kafka.log.bootstrap-servers", "127.0.0.1:1");
        properties.put("spring.kafka.log.topic", "compatibility-logs");
        properties.put("spring.output.ansi.enabled", "never");
        if (profile != null) {
            properties.put("spring.profiles.active", profile);
        }
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("compatibility", properties));
        loggingSystem.beforeInitialize();
        loggingSystem.initialize(new LoggingInitializationContext(environment), "classpath:compatibility/" + resource, null);
    }

    /**
     * 先排空真实输出组件，保持动态 SiftingAppender 初始化时的转换器仍可用。
     * LoggerContext.stop 会先清理上下文属性，不适合作为正常输出测试的完成屏障。
     */
    private void stopConfiguredAppenders() {
        Set<Appender<ILoggingEvent>> appenders = Collections.newSetFromMap(new IdentityHashMap<>());
        loggerContext.getLoggerList().forEach(logger -> logger.iteratorForAppenders().forEachRemaining(appenders::add));
        appenders.forEach(Appender::stop);
    }

    private void assertNoLogbackErrors() {
        List<String> errors = loggerContext.getStatusManager().getCopyOfStatusList().stream()
                .filter(status -> status.getEffectiveLevel() >= Status.ERROR)
                .map(Object::toString)
                .toList();
        assertTrue(errors.isEmpty(), () -> "原 XML 的装配和输出不能存在 Logback ERROR: " + errors);
    }

    @SuppressWarnings("unchecked")
    private Appender<ILoggingEvent> childAppender(String parent, String child) {
        Appender<ILoggingEvent> wrapper = loggerContext.getLogger(Logger.ROOT_LOGGER_NAME).getAppender(parent);
        AppenderAttachable<ILoggingEvent> attachable = assertInstanceOf(AppenderAttachable.class, wrapper);
        Appender<ILoggingEvent> appender = attachable.getAppender(child);
        assertNotNull(appender, parent + " 必须保留可引用目标 " + child);
        return appender;
    }

    /**
     * 原 Encoder 仅有 setter 和受保护字段；读取已装配实例以验证原 XML 的实际输出。
     */
    @SuppressWarnings("unchecked")
    private Encoder<ILoggingEvent> configuredKafkaEncoder() throws ReflectiveOperationException {
        KafkaAppender<?> kafka = assertInstanceOf(KafkaAppender.class, childAppender("DISRUPTOR_KAFKA", "KAFKA"));
        Field field = KafkaAppenderConfig.class.getDeclaredField("encoder");
        field.setAccessible(true);
        Encoder<ILoggingEvent> encoder = (Encoder<ILoggingEvent>) field.get(kafka);
        assertNotNull(encoder);
        assertTrue(encoder.isStarted());
        return encoder;
    }
}
