package com.wind.logging.logback.mdc;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import ch.qos.logback.core.util.OptionHelper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wind.common.WindConstants;
import com.wind.server.logging.WindLoggingApplicationListener;
import com.wind.trace.WindTraceContext;
import com.wind.trace.WindTracer;
import com.wind.web.trace.TraceFilter;
import net.logstash.logback.composite.loggingevent.LoggingEventJsonProviders;
import net.logstash.logback.composite.loggingevent.LoggingEventPatternJsonProvider;
import net.logstash.logback.encoder.LoggingEventCompositeJsonEncoder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.spi.MDCAdapter;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.boot.context.logging.LoggingApplicationListener;
import org.springframework.boot.logging.logback.LogbackLoggingSystem;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathFactory;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/**
 * 从真实 HTTP Trace 入口验证日志事件快照及生产 Kafka JSON 的 User-Agent 字段。
 */
@ResourceLock(Resources.SYSTEM_PROPERTIES)
@ResourceLock("logback")
class HttpUserAgentLoggingTests {

    private static final String USER_AGENT = "Wind-Test-Client/1.0";

    private static final String TRACE_ID = "http-user-agent-test-trace";

    @TempDir
    Path logDirectory;

    private final CaptureAppender capture = new CaptureAppender();

    private LoggerContext context;

    private Logger logger;

    private MDCAdapter previousReader;

    private MDCAdapter nativeAdapter;

    private Map<String, String> previousMdc;

    private Properties previousProperties;

    private LogbackLoggingSystem loggingSystem;

    private LoggingEventCompositeJsonEncoder encoder;

    @BeforeEach
    void setUp() throws Exception {
        context = (LoggerContext) LoggerFactory.getILoggerFactory();
        previousReader = context.getMDCAdapter();
        nativeAdapter = MDC.getMDCAdapter();
        previousMdc = MDC.getCopyOfContextMap();
        previousProperties = (Properties) System.getProperties().clone();
        loggingSystem = new LogbackLoggingSystem(getClass().getClassLoader());
        loggingSystem.cleanUp();
        context.stop();
        context.reset();
        context.setMDCAdapter(nativeAdapter);
        context.start();
        MDC.clear();
        System.setProperty(WindConstants.SPRING_PROFILES_ACTIVE, WindConstants.PROD);
        System.setProperty("spring.logging.logback.kafka-appender.enabled", "false");
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("http-user-agent-test", Map.of(
                "spring.application.name", "compat-app",
                "spring.profiles.active", "prod",
                "logging.file.path", logDirectory.toString(),
                "logging.config", "classpath:compatibility/logback-kafka-json.xml",
                "spring.kafka.log.bootstrap-servers", "127.0.0.1:1",
                "spring.kafka.log.topic", "compatibility-logs")));
        ApplicationEnvironmentPreparedEvent event = new ApplicationEnvironmentPreparedEvent(new DefaultBootstrapContext(),
                new SpringApplication(HttpUserAgentLoggingTests.class), new String[0], environment);
        new LoggingApplicationListener().onApplicationEvent(event);
        new WindLoggingApplicationListener().onApplicationEvent(event);
        Assertions.assertNotSame(nativeAdapter, context.getMDCAdapter());
        Assertions.assertSame(nativeAdapter, MDC.getMDCAdapter());
        encoder = createKafkaJsonEncoder();
        capture.setContext(context);
        capture.start();
        logger = context.getLogger("http.user-agent.contract");
        logger.setLevel(Level.INFO);
        logger.setAdditive(false);
        logger.addAppender(capture);
    }

    @AfterEach
    void tearDown() throws Exception {
        try {
            capture.stop();
            if (encoder != null) {
                encoder.stop();
            }
            context.stop();
            loggingSystem.cleanUp();
            context.reset();
        } finally {
            context.setMDCAdapter(previousReader);
            System.setProperties(previousProperties);
            nativeAdapter.setContextMap(previousMdc);
            JoranConfigurator configurator = new JoranConfigurator();
            configurator.setContext(context);
            configurator.doConfigure(getClass().getClassLoader().getResource("logback.xml"));
            context.start();
        }
    }

    @Test
    void testUserAgentHeaderCaseAndEventSnapshotSurviveScopeExit() throws Exception {
        for (String headerName : List.of("User-Agent", "user-agent")) {
            capture.events.clear();
            MockHttpServletRequest request = request("/api/user-agent");
            request.addHeader(headerName, USER_AGENT);

            filter(request, () -> logger.info("请求内日志"));

            JsonNode json = capturedJson();
            Assertions.assertEquals(USER_AGENT, json.path("userAgent").asText());
            Assertions.assertEquals(TRACE_ID, json.path("A-TraceId").asText());
            Assertions.assertEquals("/api/user-agent", json.path("requestUrl").asText());
            Assertions.assertEquals("请求内日志", json.path("message").asText());
            Assertions.assertFalse(json.has("User-Agent"));
        }
    }

    @Test
    void testMissingHeaderKeepsTraceAndRequestWithEmptyUserAgent() throws Exception {
        filter(request("/api/no-user-agent"), () -> logger.info("无请求头日志"));

        JsonNode json = capturedJson();
        Assertions.assertTrue(json.has("userAgent"));
        Assertions.assertEquals("", json.path("userAgent").asText());
        Assertions.assertEquals(TRACE_ID, json.path("A-TraceId").asText());
        Assertions.assertEquals("/api/no-user-agent", json.path("requestUrl").asText());
    }

    @Test
    void testExplicitParentContextKeepsUserAgentInAsyncLog() throws Exception {
        MockHttpServletRequest request = request("/api/propagated-task");
        request.addHeader("User-Agent", USER_AGENT);

        filter(request, () -> {
            WindTraceContext parent = WindTracer.TRACER.requireContext();
            CompletableFuture.runAsync(WindTracer.wrap(parent, () -> logger.info("传递上下文的异步日志")))
                    .orTimeout(5, TimeUnit.SECONDS).join();
        });

        JsonNode json = capturedJson();
        Assertions.assertEquals(USER_AGENT, json.path("userAgent").asText());
        Assertions.assertEquals(TRACE_ID, json.path("A-TraceId").asText());
        Assertions.assertEquals("/api/propagated-task", json.path("requestUrl").asText());
    }

    @Test
    void testRawAsyncTaskDoesNotInheritHttpTraceVariables() throws Exception {
        MockHttpServletRequest request = request("/api/raw-task");
        request.addHeader("User-Agent", USER_AGENT);

        filter(request, () -> CompletableFuture.runAsync(() -> logger.info("未传递上下文的异步日志"))
                .orTimeout(5, TimeUnit.SECONDS).join());

        JsonNode json = capturedJson();
        Assertions.assertTrue(json.has("userAgent"));
        Assertions.assertEquals("", json.path("userAgent").asText());
        Assertions.assertEquals("", json.path("A-TraceId").asText());
        Assertions.assertEquals("", json.path("requestUrl").asText());
    }

    private MockHttpServletRequest request(String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        request.addHeader(WindConstants.WIND_TRANCE_ID_HEADER_NAME, TRACE_ID);
        return request;
    }

    private void filter(MockHttpServletRequest request, Runnable body) throws Exception {
        new TraceFilter().doFilter(request, new MockHttpServletResponse(), (req, resp) -> body.run());
        Assertions.assertTrue(WindTracer.TRACER.currentContext().isEmpty());
    }

    private JsonNode capturedJson() throws Exception {
        Assertions.assertEquals(1, capture.events.size());
        return new ObjectMapper().readTree(encoder.encode(capture.events.getFirst()));
    }

    private LoggingEventCompositeJsonEncoder createKafkaJsonEncoder() throws Exception {
        // 复用生产 XML 的字段定义；仅执行编码，不读取 Appender 的内部字段或发送 Kafka 消息。
        try (var source = getClass().getClassLoader().getResourceAsStream("com/wind/logging/logback/kafka-appender.xml")) {
            Assertions.assertNotNull(source);
            var document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(source);
            var xpath = XPathFactory.newInstance().newXPath();
            String encoderPath = "/included/appender[@name='KAFKA']/encoder";
            Assertions.assertEquals(LoggingEventCompositeJsonEncoder.class.getName(), xpath.evaluate(encoderPath + "/@class", document));
            String pattern = xpath.evaluate(encoderPath + "/providers/pattern/pattern", document);
            Assertions.assertFalse(pattern.isBlank());
            LoggingEventPatternJsonProvider provider = new LoggingEventPatternJsonProvider();
            provider.setPattern(OptionHelper.substVars(pattern, context));
            LoggingEventJsonProviders providers = new LoggingEventJsonProviders();
            providers.addPattern(provider);
            LoggingEventCompositeJsonEncoder result = new LoggingEventCompositeJsonEncoder();
            result.setContext(context);
            result.setProviders(providers);
            result.start();
            return result;
        }
    }

    private static final class CaptureAppender extends AppenderBase<ILoggingEvent> {

        private final List<ILoggingEvent> events = new CopyOnWriteArrayList<>();

        @Override
        protected void append(ILoggingEvent event) {
            event.prepareForDeferredProcessing();
            events.add(event);
        }
    }
}
