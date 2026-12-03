package com.wind.logging.logback.compatibility;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.rolling.RollingFileAppender;
import ch.qos.logback.core.rolling.TimeBasedRollingPolicy;
import ch.qos.logback.core.spi.AppenderAttachable;
import ch.qos.logback.core.status.Status;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.logging.LogFile;
import org.springframework.boot.logging.LoggingInitializationContext;
import org.springframework.boot.logging.logback.LogbackLoggingSystem;
import org.springframework.boot.logging.logback.LogbackLoggingSystemProperties;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * 通过 Boot 的属性映射和原生产 XML 验证覆盖值、默认路径及实际滚动输出。
 */
@ResourceLock(Resources.SYSTEM_PROPERTIES)
@ResourceLock("logback")
class LoggingPropertyOverrideTests {

    private static final String APPLICATION_NAME = "compat-app";

    @TempDir
    Path directory;

    private final ByteArrayOutputStream consoleOutput = new ByteArrayOutputStream();

    private Properties previousProperties;

    private Map<String, String> previousMdc;

    private PrintStream previousOutput;

    private PrintStream capturedOutput;

    private LoggerContext context;

    private LogbackLoggingSystem loggingSystem;

    @BeforeEach
    void setUp() {
        previousProperties = (Properties) System.getProperties().clone();
        previousMdc = MDC.getCopyOfContextMap();
        MDC.clear();
        previousOutput = System.out;
        capturedOutput = new PrintStream(consoleOutput, true, StandardCharsets.UTF_8);
        System.setOut(capturedOutput);
        System.setProperty("spring.logging.logback.kafka-appender.enabled", "false");
        context = (LoggerContext) LoggerFactory.getILoggerFactory();
        loggingSystem = new LogbackLoggingSystem(getClass().getClassLoader());
        loggingSystem.cleanUp();
        context.stop();
        context.reset();
        context.getStatusManager().clear();
    }

    @AfterEach
    void tearDown() throws Exception {
        try {
            stopConfiguredAppenders();
            context.stop();
            loggingSystem.cleanUp();
            context.reset();
        } finally {
            System.setProperties(previousProperties);
            MDC.setContextMap(previousMdc);
            System.setOut(previousOutput);
            capturedOutput.close();
            JoranConfigurator configurator = new JoranConfigurator();
            configurator.setContext(context);
            var resource = getClass().getClassLoader().getResource("logback.xml");
            Assertions.assertNotNull(resource);
            configurator.doConfigure(resource);
            context.start();
        }
    }

    @Test
    void testDefaultsKeepApplicationPathsAndRollingHistory() {
        configure(Map.of());

        RollingFileAppender<ILoggingEvent> app = fileAppender("APP");
        RollingFileAppender<ILoggingEvent> error = fileAppender("APP_ERROR");
        Assertions.assertEquals(mainFile().toString(), app.getFile());
        Assertions.assertEquals(errorFile().toString(), error.getFile());
        Assertions.assertEquals(mainFile() + ".%d{yyyy-MM-dd}.%i.gz", policy(app).getFileNamePattern());
        Assertions.assertEquals(errorFile() + ".%d{yyyy-MM-dd}.%i.gz", policy(error).getFileNamePattern());
        Assertions.assertEquals(30, policy(app).getMaxHistory());
        Assertions.assertFalse(policy(app).isCleanHistoryOnStart());
    }

    @Test
    void testSpringPatternsControlRenderedFileAndConsole() throws Exception {
        configure(Map.of("logging.pattern.file", "CUSTOM-FILE|%msg%n",
                "logging.pattern.console", "CUSTOM-CONSOLE|%msg%n"));

        context.getLogger("property.output").info("configured-message");
        stopConfiguredAppenders();

        Assertions.assertEquals("CUSTOM-FILE|configured-message" + System.lineSeparator(), Files.readString(mainFile()));
        Assertions.assertTrue(consoleOutput.toString(StandardCharsets.UTF_8)
                .contains("CUSTOM-CONSOLE|configured-message" + System.lineSeparator()));
    }

    @Test
    void testSpringRollingPolicyChangesHistoryAndMaximumFileSize() throws Exception {
        configure(Map.of("logging.logback.rollingpolicy.max-history", "2",
                "logging.logback.rollingpolicy.max-file-size", "1KB"));
        RollingFileAppender<ILoggingEvent> app = fileAppender("APP");

        app.doAppend(event("first-" + "x".repeat(2048)));
        app.doAppend(event("after-size-roll"));
        app.stop();

        Assertions.assertEquals(2, policy(app).getMaxHistory());
        try (var paths = Files.list(directory)) {
            Assertions.assertTrue(paths.anyMatch(path -> path.getFileName().toString().startsWith(APPLICATION_NAME + ".log.")
                    && path.getFileName().toString().endsWith(".gz")), "1KB 上限必须触发真实归档");
        }
        Assertions.assertTrue(Files.readString(mainFile()).contains("after-size-roll"));
        Assertions.assertFalse(Files.readString(mainFile()).contains("first-"));
    }

    @Test
    void testSpringTotalSizeCapRemovesOldArchives() throws Exception {
        String archivePrefix = APPLICATION_NAME + ".log." + LocalDate.now().minusDays(1);
        Path first = directory.resolve(archivePrefix + ".0.gz");
        Path second = directory.resolve(archivePrefix + ".1.gz");
        Files.write(first, new byte[2048]);
        Files.write(second, new byte[2048]);
        configure(Map.of("logging.logback.rollingpolicy.max-history", "2",
                "logging.logback.rollingpolicy.max-file-size", "1KB",
                "logging.logback.rollingpolicy.total-size-cap", "3KB",
                "logging.logback.rollingpolicy.clean-history-on-start", "true"));
        RollingFileAppender<ILoggingEvent> app = fileAppender("APP");

        // 原生 stop 等待已经提交的清理任务，避免轮询或固定等待时间。
        app.stop();

        Assertions.assertTrue(policy(app).isCleanHistoryOnStart());
        long remaining = (Files.exists(first) ? Files.size(first) : 0) + (Files.exists(second) ? Files.size(second) : 0);
        Assertions.assertTrue(remaining <= 3072, "已有归档必须受 3KB 总量限制，实际字节=" + remaining);
    }

    @Test
    void testStandardArchivePatternDoesNotCollideWithErrorArchive() {
        String pattern = directory.resolve("archive/main.%d{yyyy-MM-dd}.%i.gz").toString();

        configure(Map.of("logging.logback.rollingpolicy.file-name-pattern", pattern));

        Assertions.assertEquals(pattern, policy(fileAppender("APP")).getFileNamePattern());
        Assertions.assertEquals(errorFile() + ".%d{yyyy-MM-dd}.%i.gz",
                policy(fileAppender("APP_ERROR")).getFileNamePattern());
    }

    @Test
    void testErrorArchivePatternCanBeConfiguredSeparately() {
        String pattern = directory.resolve("errors/error.%d{yyyy-MM-dd}.%i.gz").toString();

        configure(Map.of("logging.logback.rollingpolicy.error-file-name-pattern", pattern));

        Assertions.assertEquals(pattern, policy(fileAppender("APP_ERROR")).getFileNamePattern());
        Assertions.assertEquals(mainFile() + ".%d{yyyy-MM-dd}.%i.gz",
                policy(fileAppender("APP")).getFileNamePattern());
    }

    @Test
    void testLoggingFileNameOverridesOnlyMainFile() throws Exception {
        Path custom = directory.resolve("custom/service-output.log");
        configure(Map.of("logging.file.name", custom.toString()));
        RollingFileAppender<ILoggingEvent> app = fileAppender("APP");
        RollingFileAppender<ILoggingEvent> error = fileAppender("APP_ERROR");

        app.doAppend(event("custom-main-file"));
        error.doAppend(event("original-error-file"));
        stopConfiguredAppenders();

        Assertions.assertEquals(custom.toString(), app.getFile());
        Assertions.assertEquals(custom + ".%d{yyyy-MM-dd}.%i.gz", policy(app).getFileNamePattern());
        Assertions.assertEquals(errorFile().toString(), error.getFile());
        Assertions.assertTrue(Files.readString(custom).contains("custom-main-file"));
        Assertions.assertTrue(Files.readString(errorFile()).contains("original-error-file"));
    }

    private void configure(Map<String, Object> overrides) {
        Map<String, Object> properties = new HashMap<>();
        properties.put("spring.application.name", APPLICATION_NAME);
        properties.put("spring.profiles.active", "prod");
        properties.put("logging.file.path", directory.toString());
        properties.put("spring.output.ansi.enabled", "never");
        properties.putAll(overrides);
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("logging-property-overrides", properties));
        LogFile logFile = LogFile.get(environment);
        new LogbackLoggingSystemProperties(environment).apply(logFile);
        loggingSystem.beforeInitialize();
        Assertions.assertDoesNotThrow(() -> loggingSystem.initialize(new LoggingInitializationContext(environment),
                "classpath:compatibility/logback-profiles.xml", logFile), "生产 XML 必须能在覆盖属性后正常装配");
        List<String> errors = context.getStatusManager().getCopyOfStatusList().stream()
                .filter(status -> status.getEffectiveLevel() >= Status.ERROR).map(Object::toString).toList();
        Assertions.assertTrue(errors.isEmpty(), () -> "配置不能含 Logback ERROR: " + errors);
    }

    @SuppressWarnings("unchecked")
    private RollingFileAppender<ILoggingEvent> fileAppender(String name) {
        Appender<ILoggingEvent> wrapper = context.getLogger(Logger.ROOT_LOGGER_NAME).getAppender("DISRUPTOR_" + name);
        AppenderAttachable<ILoggingEvent> attachable = Assertions.assertInstanceOf(AppenderAttachable.class, wrapper);
        RollingFileAppender<ILoggingEvent> appender = Assertions.assertInstanceOf(RollingFileAppender.class, attachable.getAppender(name));
        Assertions.assertTrue(appender.isStarted());
        return appender;
    }

    private TimeBasedRollingPolicy<?> policy(RollingFileAppender<ILoggingEvent> appender) {
        return Assertions.assertInstanceOf(TimeBasedRollingPolicy.class, appender.getRollingPolicy());
    }

    private LoggingEvent event(String message) {
        LoggingEvent event = new LoggingEvent(getClass().getName(), context.getLogger("property.output"), Level.ERROR, message, null, null);
        event.setMDCPropertyMap(Map.of());
        return event;
    }

    private Path mainFile() {
        return directory.resolve(APPLICATION_NAME + ".log");
    }

    private Path errorFile() {
        return directory.resolve(APPLICATION_NAME + "-error.log");
    }

    private void stopConfiguredAppenders() {
        Set<Appender<ILoggingEvent>> appenders = Collections.newSetFromMap(new IdentityHashMap<>());
        context.getLoggerList().forEach(logger -> logger.iteratorForAppenders().forEachRemaining(appenders::add));
        appenders.forEach(Appender::stop);
    }
}
