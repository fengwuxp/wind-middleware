package com.wind.logging.logback.mdc;

import ch.qos.logback.classic.AsyncAppender;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.PatternLayout;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.AppenderBase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wind.common.WindConstants;
import com.wind.logging.logback.middleware.MiddlewareTagTurboFilter;
import com.wind.trace.WindTraceContext;
import com.wind.trace.WindTracer;
import com.wind.trace.task.ContextPropagationTaskDecorator;
import net.logstash.logback.appender.LoggingEventAsyncDisruptorAppender;
import net.logstash.logback.composite.loggingevent.LoggingEventJsonProviders;
import net.logstash.logback.composite.loggingevent.LoggingEventPatternJsonProvider;
import net.logstash.logback.encoder.LoggingEventCompositeJsonEncoder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.spi.MDCAdapter;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.boot.context.logging.LoggingApplicationListener;
import org.springframework.context.ApplicationListener;
import org.springframework.core.Ordered;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.support.SpringFactoriesLoader;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
@ResourceLock("logback")
class WindTraceLoggingTests {

    private static final String LISTENER_CLASS = "com.wind.server.logging.WindLoggingApplicationListener";

    private final List<CaptureAppender> captures = new ArrayList<>();

    private LoggerContext context;

    private MDCAdapter previousReader;

    private MDCAdapter nativeAdapter;

    private Map<String, String> previousMdc;

    private Properties previousProperties;

    private ApplicationEnvironmentPreparedEvent environmentEvent;

    @BeforeEach
    void setUp() throws Exception {
        context = (LoggerContext) LoggerFactory.getILoggerFactory();
        previousReader = context.getMDCAdapter();
        nativeAdapter = MDC.getMDCAdapter();
        previousMdc = MDC.getCopyOfContextMap();
        previousProperties = (Properties) System.getProperties().clone();
        context.stop();
        context.reset();
        context.setMDCAdapter(nativeAdapter);
        context.start();
        MDC.clear();
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("mdc-test", Map.of(
                "logging.config", "classpath:compatibility/mdc/logback-context.xml")));
        environmentEvent = new ApplicationEnvironmentPreparedEvent(new DefaultBootstrapContext(),
                new SpringApplication(WindTraceLoggingTests.class), new String[0], environment);
        new LoggingApplicationListener().onApplicationEvent(environmentEvent);
        installIfAvailable();
    }

    @AfterEach
    void tearDown() throws Exception {
        try {
            captures.forEach(CaptureAppender::release);
            context.stop();
            captures.forEach(CaptureAppender::stop);
            context.reset();
        } finally {
            context.setMDCAdapter(previousReader);
            System.setProperties(previousProperties);
            nativeAdapter.clearDequeByKey("wind-native-stack-test");
            nativeAdapter.setContextMap(previousMdc);
            JoranConfigurator configurator = new JoranConfigurator();
            configurator.setContext(context);
            configurator.doConfigure(getClass().getClassLoader().getResource("logback.xml"));
            context.start();
        }
    }

    @Test
    void testListenerIsDiscoveredAfterBootAndInstallationSurvivesReset() throws Exception {
        List<String> names = SpringFactoriesLoader.loadFactoryNames(ApplicationListener.class, getClass().getClassLoader());
        Assertions.assertTrue(names.contains(LISTENER_CLASS));
        Object listener = Class.forName(LISTENER_CLASS).getConstructor().newInstance();
        Assertions.assertEquals(LoggingApplicationListener.DEFAULT_ORDER + 1, ((Ordered) listener).getOrder());
        MDCAdapter installed = context.getMDCAdapter();
        Assertions.assertNotSame(nativeAdapter, installed);
        Assertions.assertSame(nativeAdapter, MDC.getMDCAdapter());

        installIfAvailable();
        Assertions.assertSame(installed, context.getMDCAdapter());
        context.reset();
        context.start();
        installIfAvailable();

        Assertions.assertSame(installed, context.getMDCAdapter());
        MDC.put("nativeOnly", "kept");
        CaptureAppender capture = capture(Dispatch.DIRECT);
        logger(capture, "example.after-reset").info("重置后日志");
        Assertions.assertEquals("kept", capture.records.getFirst().mdc().get("nativeOnly"));
    }

    @Test
    void testNoScopeUsesNativeMdcWithoutCreatingTrace() {
        MDC.put("nativeOnly", "outside");
        CaptureAppender capture = capture(Dispatch.DIRECT);

        logger(capture, "example.no-scope").info("无范围日志");

        Assertions.assertTrue(WindTracer.TRACER.currentContext().isEmpty());
        Assertions.assertEquals(Map.of("nativeOnly", "outside"), capture.records.getFirst().mdc());
        Assertions.assertEquals("outside", MDC.get("nativeOnly"));
    }

    @Test
    void testNativeVariablesOverrideAllSourceFieldsWithoutChangingTraceAccessors() {
        Map<String, String> nativeValues = Map.of("nativeOnly", "kept", "shared", "native",
                WindConstants.TRACE_ID_NAME, "native-trace", WindConstants.SPAND_ID_NAME, "native-span", WindConstants.PARENT_SPAND_ID_NAME, "native-parent");
        MDC.setContextMap(nativeValues);
        MiddlewareTagTurboFilter filter = new MiddlewareTagTurboFilter();
        filter.setContext(context);
        filter.start();
        context.addTurboFilter(filter);
        CaptureAppender capture = capture(Dispatch.DIRECT);
        Logger logger = logger(capture, "org.redisson.mdc-test");

        WindTracer.TRACER.runWithNewContext(() -> {
            WindTraceContext trace = WindTracer.TRACER.requireContext();
            String traceId = trace.traceId();
            String spanId = trace.spanId();
            WindTracer.TRACER.putVariable("shared", "scope");
            WindTracer.TRACER.putVariable("scopeOnly", "visible");
            WindTracer.TRACER.putVariable(WindConstants.TRACE_ID_NAME, "source-trace");
            WindTracer.TRACER.putVariable(WindConstants.SPAND_ID_NAME, "source-span");
            WindTracer.TRACER.putVariable(WindConstants.PARENT_SPAND_ID_NAME, "source-parent");
            WindTracer.TRACER.putVariable(WindConstants.MIDDLEWARE_MDC_VARIABLE_NAME, "source-middleware");
            logger.info("本地覆盖日志");

            Captured record = capture.records.getLast();
            Assertions.assertEquals("native", record.mdc().get("shared"));
            Assertions.assertEquals("scope", WindTracer.TRACER.getContextVariable("shared"));
            Assertions.assertEquals("visible", record.mdc().get("scopeOnly"));
            Assertions.assertEquals("kept", record.mdc().get("nativeOnly"));
            Assertions.assertEquals("redisson", record.mdc().get(WindConstants.MIDDLEWARE_MDC_VARIABLE_NAME));
            Assertions.assertEquals("native-trace", record.mdc().get(WindConstants.TRACE_ID_NAME));
            Assertions.assertEquals("native-span", record.mdc().get(WindConstants.SPAND_ID_NAME));
            Assertions.assertEquals("native-parent", record.mdc().get(WindConstants.PARENT_SPAND_ID_NAME));
            Assertions.assertEquals("native-trace|native-span|native-parent|redisson|本地覆盖日志", record.text());
            Assertions.assertEquals("native-trace", record.json().path("A-TraceId").asText());
            Assertions.assertEquals("redisson", record.json().path("middlewareType").asText());

            MDC.remove(WindConstants.TRACE_ID_NAME);
            MDC.remove(WindConstants.SPAND_ID_NAME);
            MDC.remove(WindConstants.PARENT_SPAND_ID_NAME);
            logger.info("恢复源副本日志");
            Map<String, String> sourceFields = capture.records.getLast().mdc();
            Assertions.assertEquals("source-trace", sourceFields.get(WindConstants.TRACE_ID_NAME));
            Assertions.assertEquals("source-span", sourceFields.get(WindConstants.SPAND_ID_NAME));
            Assertions.assertEquals("source-parent", sourceFields.get(WindConstants.PARENT_SPAND_ID_NAME));

            WindTracer.TRACER.removeVariable(WindConstants.TRACE_ID_NAME);
            WindTracer.TRACER.removeVariable(WindConstants.SPAND_ID_NAME);
            WindTracer.TRACER.removeVariable(WindConstants.PARENT_SPAND_ID_NAME);
            logger.info("删除源身份副本日志");
            Map<String, String> removedFields = capture.records.getLast().mdc();
            Assertions.assertFalse(removedFields.containsKey(WindConstants.TRACE_ID_NAME));
            Assertions.assertFalse(removedFields.containsKey(WindConstants.SPAND_ID_NAME));
            Assertions.assertFalse(removedFields.containsKey(WindConstants.PARENT_SPAND_ID_NAME));
            Assertions.assertEquals("", capture.records.getLast().json().path("A-TraceId").asText());
            Assertions.assertEquals(traceId, trace.traceId());
            Assertions.assertEquals(spanId, trace.spanId());
            Assertions.assertNull(trace.parentSpanId());
        });

        Assertions.assertEquals(3, capture.records.size());
        Assertions.assertNull(MDC.get(WindConstants.TRACE_ID_NAME));
        Assertions.assertNull(MDC.get(WindConstants.SPAND_ID_NAME));
        Assertions.assertNull(MDC.get(WindConstants.PARENT_SPAND_ID_NAME));
        Assertions.assertEquals("kept", MDC.get("nativeOnly"));
    }

    @Test
    void testSharedUpdatesRemovalAndNestedFailureRestoreScopeWithoutClearingNative() {
        MDC.setContextMap(Map.of("nativeOnly", "kept"));
        CaptureAppender capture = capture(Dispatch.DIRECT);
        Logger logger = logger(capture, "example.changes");
        IllegalArgumentException failure = new IllegalArgumentException("子范围失败");

        WindTracer.TRACER.runWithNewContext(() -> {
            WindTraceContext parent = WindTracer.TRACER.requireContext();
            WindTracer.TRACER.putVariable("order", "first");
            logger.info("第一条");
            WindTracer.TRACER.putVariable("order", "second");
            logger.info("第二条");
            parent.writeView().putVariable("order", "from-view").putVariable("batch", 2);
            logger.info("链式写视图");
            Assertions.assertEquals("2", capture.records.getLast().mdc().get("batch"));
            WindTracer.TRACER.removeVariable("order");
            logger.info("删除后");
            WindTracer.TRACER.putVariable("order", "parent");
            Assertions.assertSame(failure, Assertions.assertThrows(IllegalArgumentException.class, () -> WindTracer.TRACER.run(() -> {
                WindTracer.TRACER.putVariable("order", "child");
                logger.info("子范围");
                throw failure;
            })));
            logger.info("返回父范围");
            Assertions.assertSame(parent, WindTracer.TRACER.requireContext());
            Assertions.assertEquals(parent.spanId(), capture.records.getLast().mdc().get(WindConstants.SPAND_ID_NAME));
            Assertions.assertFalse(capture.records.getLast().mdc().containsKey(WindConstants.PARENT_SPAND_ID_NAME));
        });

        Assertions.assertEquals(List.of("first", "second", "from-view", "<absent>", "child", "parent"),
                capture.records.stream().map(record -> record.mdc().getOrDefault("order", "<absent>")).toList());
        Assertions.assertEquals(Map.of("nativeOnly", "kept"), MDC.getCopyOfContextMap());
        Assertions.assertTrue(WindTracer.TRACER.currentContext().isEmpty());
    }

    @Test
    void testNativeRemovalAndClearRevealSourceWithoutChangingIt() {
        CaptureAppender capture = capture(Dispatch.DIRECT);
        Logger logger = logger(capture, "example.local-overrides");
        WindTracer.TRACER.runWithNewContext(() -> {
            WindTracer.TRACER.putVariable("order", "source-order");
            Map<String, Object> source = Map.copyOf(WindTracer.TRACER.getContextVariables());
            MDC.put("order", "local-order");
            logger.info("本地覆盖");
            Assertions.assertEquals("local-order", capture.records.getLast().mdc().get("order"));
            MDC.remove("order");
            logger.info("移除覆盖");
            Assertions.assertEquals("source-order", capture.records.getLast().mdc().get("order"));
            MDC.setContextMap(Map.of("order", "replacement", "localOnly", "temporary"));
            logger.info("替换本地变量");
            Assertions.assertEquals("replacement", capture.records.getLast().mdc().get("order"));
            Assertions.assertEquals("temporary", capture.records.getLast().mdc().get("localOnly"));
            MDC.clear();
            logger.info("清空本地变量");
            Assertions.assertEquals("source-order", capture.records.getLast().mdc().get("order"));
            Assertions.assertFalse(capture.records.getLast().mdc().containsKey("localOnly"));
            Assertions.assertEquals(source, WindTracer.TRACER.getContextVariables());
        });
    }

    @Test
    void testStandardAdapterMethodsUseOnlyNativeStorage() {
        MDCAdapter reader = context.getMDCAdapter();
        WindTracer.TRACER.runWithNewContext(() -> {
            WindTracer.TRACER.putVariable("business", "scope-value");
            Map<String, Object> source = Map.copyOf(WindTracer.TRACER.getContextVariables());
            reader.put("native", "one");
            Assertions.assertEquals("one", MDC.get("native"));
            Assertions.assertEquals("one", reader.get("native"));
            Assertions.assertNull(reader.get("business"));
            Assertions.assertEquals(Map.of("native", "one"), reader.getCopyOfContextMap());
            reader.remove("native");
            Assertions.assertNull(MDC.get("native"));
            reader.setContextMap(Map.of("replacement", "two"));
            Assertions.assertEquals(Map.of("replacement", "two"), MDC.getCopyOfContextMap());
            Assertions.assertEquals(Set.of("replacement"), ((LogbackMDCAdapter) reader).getKeys());
            reader.pushByKey("wind-native-stack-test", "bottom");
            reader.pushByKey("wind-native-stack-test", "top");
            Assertions.assertEquals("top", nativeAdapter.getCopyOfDequeByKey("wind-native-stack-test").peek());
            Assertions.assertEquals("top", reader.popByKey("wind-native-stack-test"));
            Assertions.assertEquals("bottom", reader.getCopyOfDequeByKey("wind-native-stack-test").peek());
            reader.clearDequeByKey("wind-native-stack-test");
            Assertions.assertTrue(reader.getCopyOfDequeByKey("wind-native-stack-test").isEmpty());
            Assertions.assertThrows(NoSuchElementException.class, () -> reader.popByKey("wind-native-stack-test"));
            reader.clear();
            Assertions.assertTrue(reader.getCopyOfContextMap() == null || reader.getCopyOfContextMap().isEmpty());
            Assertions.assertEquals(source, WindTracer.TRACER.getContextVariables());
        });
        Assertions.assertSame(nativeAdapter, MDC.getMDCAdapter());
    }

    @Test
    void testExplicitTaskDecoratorPropagatesChildAndRestoresWorker() throws Exception {
        CaptureAppender capture = capture(Dispatch.DIRECT);
        Logger logger = logger(capture, "example.worker");
        Map<String, String> workerMdc = Map.of("worker", "preserved");
        try (var executor = Executors.newSingleThreadExecutor()) {
            executor.submit(() -> MDC.setContextMap(workerMdc)).get(5, TimeUnit.SECONDS);
            WindTracer.TRACER.callWithNewContext(() -> {
                WindTracer.TRACER.putVariable("order", "submitted");
                WindTraceContext parent = WindTracer.TRACER.requireContext();
                executor.submit(() -> {
                    Assertions.assertTrue(WindTracer.TRACER.currentContext().isEmpty());
                    logger.info("未包装任务");
                }).get(5, TimeUnit.SECONDS);
                Assertions.assertEquals(workerMdc, capture.records.getLast().mdc());
                Runnable decorated = ContextPropagationTaskDecorator.of().decorate(() -> {
                    WindTraceContext child = WindTracer.TRACER.requireContext();
                    Assertions.assertEquals(parent.traceId(), child.traceId());
                    Assertions.assertEquals(parent.spanId(), child.parentSpanId());
                    Assertions.assertNotEquals(parent.spanId(), child.spanId());
                    WindTracer.TRACER.putVariable("taskOnly", "child");
                    logger.info("包装任务");
                });

                executor.submit(decorated).get(5, TimeUnit.SECONDS);

                Map<String, String> task = capture.records.getLast().mdc();
                Assertions.assertEquals(parent.traceId(), task.get(WindConstants.TRACE_ID_NAME));
                Assertions.assertEquals(parent.spanId(), task.get(WindConstants.PARENT_SPAND_ID_NAME));
                Assertions.assertNotEquals(parent.spanId(), task.get(WindConstants.SPAND_ID_NAME));
                Assertions.assertEquals("submitted", task.get("order"));
                Assertions.assertEquals("child", task.get("taskOnly"));
                Assertions.assertEquals("preserved", task.get("worker"));
                Assertions.assertNull(WindTracer.TRACER.getContextVariable("taskOnly"));
                return null;
            });
            executor.submit(() -> {
                Assertions.assertTrue(WindTracer.TRACER.currentContext().isEmpty());
                Assertions.assertEquals(workerMdc, MDC.getCopyOfContextMap());
                logger.info("复用工作线程");
            }).get(5, TimeUnit.SECONDS);

            Assertions.assertEquals(workerMdc, capture.records.getLast().mdc());
            Assertions.assertEquals(3, capture.records.size());
        }
    }

    @Test
    void testFormattingErrorKeepsTraceAndOtherFields() {
        IllegalStateException failure = new IllegalStateException("字段格式化失败");
        MDC.put("nativeOnly", "kept");
        WindTracer.TRACER.runWithNewContext(() -> {
            WindTracer.TRACER.putVariable("broken", new Object() {
                @Override
                public String toString() {
                    throw failure;
                }
            });

            Map<String, String> snapshot = ((LogbackMDCAdapter) context.getMDCAdapter()).getPropertyMap();
            Assertions.assertEquals("[MDC_VALUE_UNAVAILABLE]", snapshot.get("broken"));
            Assertions.assertEquals(WindTracer.TRACER.requireTraceId(), snapshot.get(WindConstants.TRACE_ID_NAME));
            Assertions.assertEquals("kept", snapshot.get("nativeOnly"));
        });
        Assertions.assertEquals("kept", MDC.get("nativeOnly"));
    }

    @ParameterizedTest
    @EnumSource(Dispatch.class)
    void testLoggingSnapshotSurvivesScopeExitBeforeDeferredConsumption(Dispatch dispatch) throws Exception {
        MDC.put("nativeOnly", "at-log");
        CaptureAppender capture = capture(dispatch);
        Logger logger = logger(capture, "example.deferred");
        AtomicReference<WindTraceContext> original = new AtomicReference<>();
        try {
            WindTracer.TRACER.runWithNewContext(() -> {
                original.set(WindTracer.TRACER.requireContext());
                WindTracer.TRACER.putVariable("order", "at-log");
                logger.info("等待消费");
                WindTracer.TRACER.putVariable("order", "after-log");
            });
            Assertions.assertTrue(WindTracer.TRACER.currentContext().isEmpty());
            MDC.put("nativeOnly", "after-scope");
        } finally {
            capture.release();
        }
        Assertions.assertTrue(capture.consumed.await(5, TimeUnit.SECONDS));

        Captured record = capture.records.getFirst();
        Assertions.assertEquals(original.get().traceId(), record.mdc().get(WindConstants.TRACE_ID_NAME));
        Assertions.assertEquals(original.get().spanId(), record.mdc().get(WindConstants.SPAND_ID_NAME));
        Assertions.assertFalse(record.mdc().containsKey(WindConstants.PARENT_SPAND_ID_NAME));
        Assertions.assertEquals("at-log", record.mdc().get("order"));
        Assertions.assertEquals("at-log", record.mdc().get("nativeOnly"));
        Assertions.assertThrows(UnsupportedOperationException.class, () -> record.mdc().put("invalid", "value"));
        Assertions.assertEquals("after-scope", MDC.get("nativeOnly"));
    }

    @SuppressWarnings("unchecked")
    private void installIfAvailable() throws Exception {
        List<String> names = SpringFactoriesLoader.loadFactoryNames(ApplicationListener.class, getClass().getClassLoader());
        if (names.contains(LISTENER_CLASS)) {
            ApplicationListener<ApplicationEnvironmentPreparedEvent> listener =
                    (ApplicationListener<ApplicationEnvironmentPreparedEvent>) Class.forName(LISTENER_CLASS).getConstructor().newInstance();
            listener.onApplicationEvent(environmentEvent);
        }
    }

    private CaptureAppender capture(Dispatch dispatch) {
        CaptureAppender capture = new CaptureAppender(dispatch);
        capture.setContext(context);
        capture.setName("capture-" + captures.size());
        capture.start();
        captures.add(capture);
        return capture;
    }

    private Logger logger(CaptureAppender capture, String name) {
        Appender<ILoggingEvent> entry = capture;
        if (capture.deferred) {
            if (capture.dispatch == Dispatch.ASYNC) {
                AsyncAppender async = new AsyncAppender();
                async.setContext(context);
                async.setName("async-" + name);
                async.addAppender(capture);
                async.start();
                entry = async;
            } else {
                LoggingEventAsyncDisruptorAppender disruptor = new LoggingEventAsyncDisruptorAppender();
                disruptor.setContext(context);
                disruptor.setName("disruptor-" + name);
                disruptor.setAddDefaultStatusListener(false);
                disruptor.addAppender(capture);
                disruptor.start();
                entry = disruptor;
            }
        }
        var logger = context.getLogger(name);
        logger.setLevel(Level.INFO);
        logger.setAdditive(false);
        logger.addAppender(entry);
        return logger;
    }

    private record Captured(Map<String, String> mdc, String text, JsonNode json) {
    }

    private enum Dispatch {
        DIRECT, ASYNC, DISRUPTOR
    }

    private final class CaptureAppender extends AppenderBase<ILoggingEvent> {

        private final boolean deferred;

        private final Dispatch dispatch;

        private final CountDownLatch released;

        private final CountDownLatch consumed = new CountDownLatch(1);

        private final List<Captured> records = new CopyOnWriteArrayList<>();

        private final PatternLayout text = new PatternLayout();

        private final LoggingEventCompositeJsonEncoder json = new LoggingEventCompositeJsonEncoder();

        private CaptureAppender(Dispatch dispatch) {
            this.dispatch = dispatch;
            this.deferred = dispatch != Dispatch.DIRECT;
            released = new CountDownLatch(deferred ? 1 : 0);
        }

        @Override
        public void start() {
            text.setContext(context);
            text.setPattern("%X{__traceId__}|%X{__spanId__}|%X{__parentSpanId__}|%X{__middlewareType__}|%msg");
            text.start();
            LoggingEventPatternJsonProvider pattern = new LoggingEventPatternJsonProvider();
            pattern.setContext(context);
            pattern.setPattern("{\"A-TraceId\":\"%X{__traceId__}\",\"spanId\":\"%X{__spanId__}\",\"parentSpanId\":\"%X{__parentSpanId__}\"," +
                    "\"middlewareType\":\"%X{__middlewareType__}\"," +
                    "\"message\":\"%msg\"}");
            LoggingEventJsonProviders providers = new LoggingEventJsonProviders();
            providers.addPattern(pattern);
            json.setContext(context);
            json.setProviders(providers);
            json.start();
            super.start();
        }

        @Override
        protected void append(ILoggingEvent event) {
            try {
                Assertions.assertTrue(released.await(5, TimeUnit.SECONDS), "未释放日志消费屏障");
                String rendered = text.doLayout(event);
                JsonNode encoded = new ObjectMapper().readTree(new String(json.encode(event), StandardCharsets.UTF_8));
                records.add(new Captured(event.getMDCPropertyMap(), rendered, encoded));
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            } finally {
                consumed.countDown();
            }
        }

        private void release() {
            released.countDown();
        }

        @Override
        public void stop() {
            super.stop();
            text.stop();
            json.stop();
        }
    }
}
