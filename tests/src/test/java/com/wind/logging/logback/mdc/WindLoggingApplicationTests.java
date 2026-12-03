package com.wind.logging.logback.mdc;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.PatternLayout;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.filter.Filter;
import ch.qos.logback.core.read.ListAppender;
import ch.qos.logback.core.spi.FilterReply;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wind.common.WindConstants;
import com.wind.trace.WindTraceContext;
import com.wind.trace.WindTracer;
import net.logstash.logback.composite.loggingevent.LoggingEventJsonProviders;
import net.logstash.logback.composite.loggingevent.LoggingEventPatternJsonProvider;
import net.logstash.logback.encoder.LoggingEventCompositeJsonEncoder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.spi.MDCAdapter;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
@ResourceLock("logback")
class WindLoggingApplicationTests {

    private LoggerContext loggerContext;

    private MDCAdapter previousReader;

    private MDCAdapter nativeAdapter;

    private Map<String, String> previousMdc;

    private Properties previousProperties;

    @BeforeEach
    void setUp() {
        loggerContext = (LoggerContext) LoggerFactory.getILoggerFactory();
        previousReader = loggerContext.getMDCAdapter();
        nativeAdapter = MDC.getMDCAdapter();
        previousMdc = MDC.getCopyOfContextMap();
        previousProperties = (Properties) System.getProperties().clone();
        loggerContext.stop();
        loggerContext.reset();
        loggerContext.setMDCAdapter(nativeAdapter);
        loggerContext.start();
        MDC.clear();
    }

    @AfterEach
    void tearDown() throws Exception {
        try {
            loggerContext.stop();
            loggerContext.reset();
        } finally {
            loggerContext.setMDCAdapter(previousReader);
            System.setProperties(previousProperties);
            nativeAdapter.setContextMap(previousMdc);
            JoranConfigurator configurator = new JoranConfigurator();
            configurator.setContext(loggerContext);
            configurator.doConfigure(getClass().getClassLoader().getResource("logback.xml"));
            loggerContext.start();
        }
    }

    @Test
    void testAutomaticListenerProjectsTraceAcrossTwoApplicationStarts() throws Exception {
        Map<String, String> nativeValues = Map.of("nativeOnly", "preserved", WindConstants.TRACE_ID_NAME, "native-trace", "orderId", "native-order");
        MDC.setContextMap(nativeValues);
        MDCAdapter installed = null;
        for (int index = 0; index < 2; index++) {
            String orderId = "scope-order-" + index;
            try (ConfigurableApplicationContext application = application().run()) {
                Assertions.assertTrue(application.isActive());
                Assertions.assertEquals(nativeValues, MDC.getCopyOfContextMap());
                Assertions.assertSame(nativeAdapter, MDC.getMDCAdapter());
                MDCAdapter current = loggerContext.getMDCAdapter();
                Assertions.assertNotSame(nativeAdapter, current);
                if (installed == null) {
                    installed = current;
                } else {
                    Assertions.assertSame(installed, current, "第二次启动不应再包装日志读取适配器");
                }
                ListAppender<ILoggingEvent> capture = captureAppender();
                capture.list.clear();
                AtomicReference<WindTraceContext> traced = new AtomicReference<>();

                WindTracer.TRACER.runWithNewContext(() -> {
                    traced.set(WindTracer.TRACER.requireContext());
                    WindTracer.TRACER.requireContext().writeView().putVariable("orderId", orderId).putVariable("scopeOnly", orderId);
                    Assertions.assertEquals(nativeValues, MDC.getCopyOfContextMap());
                    LoggerFactory.getLogger("mdc.application.contract").info("启动后的请求日志");
                    WindTracer.TRACER.putVariable("orderId", "after-log");
                    WindTracer.TRACER.putVariable("scopeOnly", "after-log");
                });

                Assertions.assertTrue(WindTracer.TRACER.currentContext().isEmpty());
                Assertions.assertEquals(1, capture.list.size());
                ILoggingEvent event = capture.list.getFirst();
                Assertions.assertEquals(traced.get().traceId(), event.getMDCPropertyMap().get(WindConstants.TRACE_ID_NAME));
                Assertions.assertEquals(traced.get().spanId(), event.getMDCPropertyMap().get(WindConstants.SPAND_ID_NAME));
                Assertions.assertFalse(event.getMDCPropertyMap().containsKey(WindConstants.PARENT_SPAND_ID_NAME));
                Assertions.assertEquals("native-order", event.getMDCPropertyMap().get("orderId"));
                Assertions.assertEquals(orderId, event.getMDCPropertyMap().get("scopeOnly"));
                Assertions.assertEquals("preserved", event.getMDCPropertyMap().get("nativeOnly"));
                assertPatternAndJson(event, traced.get().traceId(), orderId);
                Assertions.assertEquals(nativeValues, MDC.getCopyOfContextMap());
            }
            Assertions.assertEquals(nativeValues, MDC.getCopyOfContextMap());
            Assertions.assertSame(nativeAdapter, MDC.getMDCAdapter());
            Assertions.assertTrue(WindTracer.TRACER.currentContext().isEmpty());
        }
    }

    private SpringApplication application() {
        SpringApplication application = new SpringApplication(MinimalConfiguration.class);
        Set<String> excludedInfrastructureListeners = Set.of(
                "org.springframework.cloud.bootstrap.BootstrapApplicationListener",
                "com.wind.nacos.WindNacosBootstrapRegistryInitializer");
        // Bootstrap marker 会强制创建外部配置上下文；这里只移除两项基础设施入口，保留自动发现的日志监听器。
        application.setListeners(application.getListeners().stream()
                .filter(listener -> !excludedInfrastructureListeners.contains(listener.getClass().getName()))
                .toList());
        List<String> listenerNames = application.getListeners().stream().map(listener -> listener.getClass().getName()).toList();
        Assertions.assertTrue(listenerNames.contains("org.springframework.boot.context.logging.LoggingApplicationListener"));
        Assertions.assertTrue(listenerNames.contains("com.wind.server.logging.WindLoggingApplicationListener"));
        application.setWebApplicationType(WebApplicationType.NONE);
        application.setBannerMode(Banner.Mode.OFF);
        application.setLogStartupInfo(false);
        application.setRegisterShutdownHook(false);
        // 只验证自动发现的日志监听器；不让其他应用初始化器注册业务静态上下文。
        application.setInitializers(List.of());
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("wind-logging-application-test", Map.of(
                "logging.config", "classpath:compatibility/mdc/logback-context.xml",
                "logging.register-shutdown-hook", "false",
                "spring.config.location", "optional:classpath:compatibility/mdc/no-application.properties")));
        application.setEnvironment(environment);
        return application;
    }

    @SuppressWarnings("unchecked")
    private ListAppender<ILoggingEvent> captureAppender() {
        ListAppender<ILoggingEvent> capture = (ListAppender<ILoggingEvent>) Assertions.assertInstanceOf(ListAppender.class,
                loggerContext.getLogger(Logger.ROOT_LOGGER_NAME).getAppender("CAPTURE"));
        capture.addFilter(new Filter<>() {
            @Override
            public FilterReply decide(ILoggingEvent event) {
                // ListAppender 默认保留延迟事件，必须在真实 append 链路中冻结当前 scope。
                event.prepareForDeferredProcessing();
                return FilterReply.NEUTRAL;
            }
        });
        return capture;
    }

    private void assertPatternAndJson(ILoggingEvent event, String traceId, String orderId) throws Exception {
        PatternLayout layout = new PatternLayout();
        layout.setContext(loggerContext);
        layout.setPattern("%X{__traceId__}|%X{orderId}|%X{scopeOnly}|%X{nativeOnly}|%msg");
        layout.start();
        LoggingEventPatternJsonProvider pattern = new LoggingEventPatternJsonProvider();
        pattern.setContext(loggerContext);
        pattern.setPattern("{\"A-TraceId\":\"%X{__traceId__}\",\"orderId\":\"%X{orderId}\",\"scopeOnly\":\"%X{scopeOnly}\",\"nativeOnly\":\"%X{nativeOnly}\"}");
        LoggingEventJsonProviders providers = new LoggingEventJsonProviders();
        providers.addPattern(pattern);
        LoggingEventCompositeJsonEncoder encoder = new LoggingEventCompositeJsonEncoder();
        encoder.setContext(loggerContext);
        encoder.setProviders(providers);
        encoder.start();
        try {
            Assertions.assertEquals(traceId + "|native-order|" + orderId + "|preserved|启动后的请求日志", layout.doLayout(event));
            JsonNode json = new ObjectMapper().readTree(encoder.encode(event));
            Assertions.assertEquals(traceId, json.path("A-TraceId").asText());
            Assertions.assertEquals("native-order", json.path("orderId").asText());
            Assertions.assertEquals(orderId, json.path("scopeOnly").asText());
            Assertions.assertEquals("preserved", json.path("nativeOnly").asText());
        } finally {
            encoder.stop();
            layout.stop();
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class MinimalConfiguration {
    }
}
