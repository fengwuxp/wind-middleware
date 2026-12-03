package com.wind.logging.logback.mdc;

import ch.qos.logback.classic.AsyncAppender;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.OutputStreamAppender;
import ch.qos.logback.core.status.Status;
import com.wind.common.WindConstants;
import com.wind.server.logging.WindLoggingApplicationListener;
import com.wind.trace.WindTraceContext;
import com.wind.trace.WindTracer;
import net.logstash.logback.appender.LoggingEventAsyncDisruptorAppender;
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
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
@ResourceLock("logback")
class WindTraceLoggingFailureTests {

    private final List<ObservedOutput> outputs = new ArrayList<>();

    private LoggerContext context;

    private MDCAdapter previousReader;

    private MDCAdapter nativeAdapter;

    private Map<String, String> previousMdc;

    private Properties previousProperties;

    @BeforeEach
    void setUp() {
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
        environment.getPropertySources().addFirst(new MapPropertySource("mdc-failure-test", Map.of(
                "logging.config", "classpath:compatibility/mdc/logback-context.xml")));
        ApplicationEnvironmentPreparedEvent event = new ApplicationEnvironmentPreparedEvent(new DefaultBootstrapContext(),
                new SpringApplication(WindTraceLoggingFailureTests.class), new String[0], environment);
        new LoggingApplicationListener().onApplicationEvent(event);
        new WindLoggingApplicationListener().onApplicationEvent(event);
        context.getStatusManager().clear();
    }

    @AfterEach
    void tearDown() throws Exception {
        try {
            outputs.forEach(ObservedOutput::release);
            context.stop();
            outputs.forEach(ObservedOutput::stop);
            context.reset();
        } finally {
            context.setMDCAdapter(previousReader);
            System.setProperties(previousProperties);
            nativeAdapter.setContextMap(previousMdc);
            JoranConfigurator configurator = new JoranConfigurator();
            configurator.setContext(context);
            var configuration = getClass().getClassLoader().getResource("logback.xml");
            Assertions.assertNotNull(configuration, "测试日志配置必须存在");
            configurator.doConfigure(configuration);
            context.start();
        }
    }

    /**
     * 异步消费在 scope 退出后才放行，坏字段不能使事件掉回消费线程重新取上下文。
     */
    @ParameterizedTest
    @EnumSource(Dispatch.class)
    void testBadValueKeepsMessageAndCompleteSnapshot(Dispatch dispatch) throws Exception {
        MDC.put("native", "native-value");
        ObservedOutput output = output(dispatch, 1);
        Logger logger = logger(output, dispatch);
        ThrowingValue value = new ThrowingValue();
        AtomicReference<WindTraceContext> original = new AtomicReference<>();
        try {
            WindTracer.TRACER.runWithNewContext(() -> {
                original.set(WindTracer.TRACER.requireContext());
                WindTracer.TRACER.putVariable("good", "good-value");
                WindTracer.TRACER.putVariable("bad", value);
                logger.info("normal-business-message");
                Assertions.assertSame(value, WindTracer.TRACER.getContextVariable("bad"));
            });
            Assertions.assertTrue(WindTracer.TRACER.currentContext().isEmpty());
            MDC.put("native", "after-scope");
        } finally {
            output.release();
        }
        Assertions.assertTrue(output.consumed.await(5, TimeUnit.SECONDS), "正常日志必须进入真实输出端");

        Assertions.assertEquals(1, output.events.size());
        ILoggingEvent event = output.events.getFirst();
        Map<String, String> fields = event.getMDCPropertyMap();
        Assertions.assertEquals(original.get().traceId(), fields.get(WindConstants.TRACE_ID_NAME));
        Assertions.assertEquals(original.get().spanId(), fields.get(WindConstants.SPAND_ID_NAME));
        Assertions.assertEquals("native-value", fields.get("native"));
        Assertions.assertEquals("good-value", fields.get("good"));
        Assertions.assertEquals("[MDC_VALUE_UNAVAILABLE]", fields.get("bad"));
        Assertions.assertTrue(output.text().contains("normal-business-message"));
        Assertions.assertTrue(output.text().contains(original.get().traceId()));
        Assertions.assertEquals(1, value.calls.get());
    }

    /**
     * 原生 MDC 覆盖源中的同名值，包括身份副本；被覆盖对象不能触发格式化副作用。
     */
    @Test
    void testOverriddenSourceValuesAreNotFormatted() {
        ObservedOutput output = output(Dispatch.DIRECT, 1);
        Logger logger = logger(output, Dispatch.DIRECT);
        AtomicInteger calls = new AtomicInteger();
        Object hidden = new Object() {
            @Override
            public String toString() {
                calls.incrementAndGet();
                throw new AssertionError("被覆盖的源值不应参与格式化");
            }
        };
        Map<String, String> nativeValues = Map.of("bad", "safe", "native", "kept", WindConstants.TRACE_ID_NAME, "native-trace",
                WindConstants.SPAND_ID_NAME, "native-span", WindConstants.PARENT_SPAND_ID_NAME, "native-parent");
        MDC.setContextMap(nativeValues);

        WindTracer.TRACER.runWithNewContext(() -> {
            WindTraceContext trace = WindTracer.TRACER.requireContext();
            String traceId = trace.traceId();
            String spanId = trace.spanId();
            WindTracer.TRACER.putVariable("bad", hidden);
            WindTracer.TRACER.putVariable(WindConstants.TRACE_ID_NAME, hidden);
            WindTracer.TRACER.putVariable(WindConstants.SPAND_ID_NAME, hidden);
            WindTracer.TRACER.putVariable(WindConstants.PARENT_SPAND_ID_NAME, hidden);

            Assertions.assertDoesNotThrow(() -> logger.info("only-selected-values"));

            Assertions.assertEquals(0, calls.get());
            Assertions.assertEquals(1, output.events.size());
            Assertions.assertEquals(nativeValues, output.events.getFirst().getMDCPropertyMap());
            Assertions.assertEquals("native-trace|native-span|kept||safe|only-selected-values" + System.lineSeparator(), output.text());
            Assertions.assertEquals(traceId, trace.traceId());
            Assertions.assertEquals(spanId, trace.spanId());
            Assertions.assertNull(trace.parentSpanId());
            Assertions.assertSame(hidden, WindTracer.TRACER.getContextVariable("bad"));
            Assertions.assertSame(hidden, WindTracer.TRACER.getContextVariable(WindConstants.PARENT_SPAND_ID_NAME));
        });

        Assertions.assertEquals(nativeValues, MDC.getCopyOfContextMap());
    }

    @Test
    void testValueLoggingKeepsStringAndNullSourceFieldsDuringReentry() {
        MDC.put("native", "native-value");
        ObservedOutput output = output(Dispatch.DIRECT, 2);
        Logger logger = logger(output, Dispatch.DIRECT);
        AtomicInteger calls = new AtomicInteger();
        AtomicInteger objectCalls = new AtomicInteger();
        Object businessObject = new Object() {
            @Override
            public String toString() {
                objectCalls.incrementAndGet();
                return "business-value";
            }
        };
        WindTraceContext parent = WindTraceContext.root(Collections.singletonMap("nullable", null));
        WindTracer.TRACER.runWithContext(parent, () -> {
            WindTraceContext trace = WindTracer.TRACER.requireContext();
            WindTracer.TRACER.putVariable("good", "outer-good");
            WindTracer.TRACER.putVariable("number", 42);
            WindTracer.TRACER.putVariable("object", businessObject);
            Object value = new Object() {
                @Override
                public String toString() {
                    if (calls.incrementAndGet() > 8) {
                        throw new IllegalStateException("测试递归上限，避免失败用例耗尽栈");
                    }
                    logger.info("nested-diagnostic");
                    return "rendered-value";
                }
            };
            WindTracer.TRACER.putVariable("bad", value);

            logger.info("outer-business-message");

            Assertions.assertEquals(1, calls.get());
            Assertions.assertEquals(1, objectCalls.get());
            Assertions.assertEquals(2, output.events.size());
            ILoggingEvent nested = output.events.get(0);
            ILoggingEvent outer = output.events.get(1);
            Map<String, String> expected = new HashMap<>(Map.of("native", "native-value", "good", "outer-good",
                    WindConstants.TRACE_ID_NAME, trace.traceId(), WindConstants.SPAND_ID_NAME, trace.spanId(),
                    WindConstants.PARENT_SPAND_ID_NAME, parent.spanId()));
            expected.put("nullable", null);
            Assertions.assertEquals("nested-diagnostic", nested.getFormattedMessage());
            Assertions.assertEquals(expected, nested.getMDCPropertyMap());
            Assertions.assertFalse(nested.getMDCPropertyMap().containsKey("number"));
            Assertions.assertFalse(nested.getMDCPropertyMap().containsKey("object"));
            Assertions.assertFalse(nested.getMDCPropertyMap().containsKey("bad"));
            Assertions.assertEquals("outer-good", outer.getMDCPropertyMap().get("good"));
            Assertions.assertEquals("42", outer.getMDCPropertyMap().get("number"));
            Assertions.assertEquals("business-value", outer.getMDCPropertyMap().get("object"));
            Assertions.assertEquals("rendered-value", outer.getMDCPropertyMap().get("bad"));
            Assertions.assertTrue(outer.getMDCPropertyMap().containsKey("nullable"));
            Assertions.assertNull(outer.getMDCPropertyMap().get("nullable"));
            Assertions.assertSame(value, WindTracer.TRACER.getContextVariable("bad"));
        });
    }

    @Test
    void testDiagnosticsAreLimitedAndContainOnlyFailureType() {
        ObservedOutput output = output(Dispatch.DIRECT, 20);
        Logger logger = logger(output, Dispatch.DIRECT);
        ThrowingValue value = new ThrowingValue();
        WindTracer.TRACER.runWithNewContext(() -> {
            WindTracer.TRACER.putVariable("private-field-name", value);
            for (int i = 0; i < 20; i++) {
                logger.info("正常日志 {}", i);
            }
            Assertions.assertSame(value, WindTracer.TRACER.getContextVariable("private-field-name"));
        });

        Assertions.assertEquals(20, output.events.size());
        List<Status> statuses = context.getStatusManager().getCopyOfStatusList().stream()
                .filter(status -> status.getLevel() >= Status.WARN).toList();
        Assertions.assertFalse(statuses.isEmpty());
        Assertions.assertTrue(statuses.size() < 20, "字段错误不能按业务日志量无限重复诊断");
        for (Status status : statuses) {
            Assertions.assertTrue(status.getMessage().contains(IllegalArgumentException.class.getName()));
            Assertions.assertFalse(status.getMessage().contains("private-field-name"));
            Assertions.assertFalse(status.getMessage().contains("sensitive-source-detail"));
            Assertions.assertNull(status.getThrowable());
        }
    }

    /**
     * StatusListener 同步打日志并抛异常时，只降级重入事件，不能破坏原事件或遗留重入状态。
     */
    @Test
    void testStatusListenerLoggingAndFailurePreserveOuterEventAndLaterSnapshot() {
        MDC.put("native", "native-value");
        ObservedOutput output = output(Dispatch.DIRECT, 3);
        Logger logger = logger(output, Dispatch.DIRECT);
        AtomicInteger notifications = new AtomicInteger();
        context.getStatusManager().add(status -> {
            if (status.getLevel() == Status.WARN && status.getOrigin() == context.getMDCAdapter()) {
                notifications.incrementAndGet();
                logger.info("status-listener-diagnostic");
                throw new IllegalStateException("StatusListener 自身异常");
            }
        });
        ThrowingValue value = new ThrowingValue();
        WindTraceContext parent = WindTraceContext.root(Collections.singletonMap("nullable", null));
        WindTracer.TRACER.runWithContext(parent, () -> {
            WindTraceContext trace = WindTracer.TRACER.requireContext();
            WindTracer.TRACER.putVariable("good", "outer-good");
            WindTracer.TRACER.putVariable("bad", value);
            WindTracer.TRACER.putVariable("number", 42);

            logger.info("outer-with-unavailable-value");

            Assertions.assertEquals(1, notifications.get());
            Assertions.assertEquals(1, value.calls.get());
            Assertions.assertSame(value, WindTracer.TRACER.getContextVariable("bad"));
            Assertions.assertEquals(2, output.events.size());
            ILoggingEvent diagnostic = output.events.get(0);
            ILoggingEvent outer = output.events.get(1);
            Assertions.assertEquals("status-listener-diagnostic", diagnostic.getMessage());
            Map<String, String> expected = new HashMap<>(Map.of("native", "native-value", "good", "outer-good",
                    WindConstants.TRACE_ID_NAME, trace.traceId(), WindConstants.SPAND_ID_NAME, trace.spanId(),
                    WindConstants.PARENT_SPAND_ID_NAME, parent.spanId()));
            expected.put("nullable", null);
            Assertions.assertEquals(expected, diagnostic.getMDCPropertyMap());
            Assertions.assertFalse(diagnostic.getMDCPropertyMap().containsKey("bad"));
            Assertions.assertFalse(diagnostic.getMDCPropertyMap().containsKey("number"));
            Assertions.assertEquals("outer-with-unavailable-value", outer.getMessage());
            Assertions.assertEquals("outer-good", outer.getMDCPropertyMap().get("good"));
            Assertions.assertEquals("[MDC_VALUE_UNAVAILABLE]", outer.getMDCPropertyMap().get("bad"));
            Assertions.assertEquals(trace.traceId(), outer.getMDCPropertyMap().get(WindConstants.TRACE_ID_NAME));
            WindTracer.TRACER.removeVariable("bad");
            WindTracer.TRACER.putVariable("good", "after-listener-failure");

            logger.info("later-normal-message");

            Assertions.assertEquals(3, output.events.size());
            ILoggingEvent later = output.events.getLast();
            Assertions.assertEquals("later-normal-message", later.getMessage());
            Assertions.assertEquals("after-listener-failure", later.getMDCPropertyMap().get("good"));
            Assertions.assertEquals(trace.traceId(), later.getMDCPropertyMap().get(WindConstants.TRACE_ID_NAME));
            Assertions.assertFalse(later.getMDCPropertyMap().containsKey("bad"));
            Assertions.assertEquals(1, notifications.get());
        });
        Assertions.assertTrue(output.text().contains("outer-with-unavailable-value"));
        Assertions.assertTrue(output.text().contains("later-normal-message"));
        Assertions.assertEquals("native-value", MDC.get("native"));
    }

    @Test
    void testErrorStillPropagatesAndReentryGuardIsReleased() {
        ObservedOutput output = output(Dispatch.DIRECT, 2);
        Logger logger = logger(output, Dispatch.DIRECT);
        AssertionError failure = new AssertionError("不要吞掉 Error");
        WindTracer.TRACER.runWithNewContext(() -> {
            WindTracer.TRACER.putVariable("bad", new Object() {
                @Override
                public String toString() {
                    throw failure;
                }
            });
            Assertions.assertSame(failure, Assertions.assertThrows(AssertionError.class, () -> logger.info("失败事件")));
            WindTracer.TRACER.removeVariable("bad");
            WindTracer.TRACER.putVariable("good", "after-error");

            logger.info("恢复正常日志");

            Assertions.assertEquals(1, output.events.size());
            Assertions.assertEquals("after-error", output.events.getFirst().getMDCPropertyMap().get("good"));
        });
    }

    /**
     * 一个线程尚在格式化时，另一线程必须能读取自己的完整共享字段，不能被全局重入标记降级。
     */
    @Test
    void testReentryGuardDoesNotAffectAnotherThread() throws Exception {
        ObservedOutput output = output(Dispatch.DIRECT, 2);
        Logger logger = logger(output, Dispatch.DIRECT);
        CountDownLatch formatting = new CountDownLatch(1);
        CountDownLatch finishFormatting = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> WindTracer.TRACER.runWithNewContext(() -> {
                WindTracer.TRACER.putVariable("bad", new Object() {
                    @Override
                    public String toString() {
                        formatting.countDown();
                        await(finishFormatting);
                        return "first-value";
                    }
                });
                logger.info("first-thread");
            }));
            try {
                Assertions.assertTrue(formatting.await(5, TimeUnit.SECONDS));
                executor.submit(() -> WindTracer.TRACER.runWithNewContext(() -> {
                    WindTracer.TRACER.putVariable("good", "second-value");
                    logger.info("second-thread");
                })).get(5, TimeUnit.SECONDS);
            } finally {
                finishFormatting.countDown();
            }
            first.get(5, TimeUnit.SECONDS);
        }
        ILoggingEvent second = output.events.stream().filter(event -> "second-thread".equals(event.getMessage())).findFirst().orElseThrow();
        Assertions.assertEquals("second-value", second.getMDCPropertyMap().get("good"));
        Assertions.assertNotNull(second.getMDCPropertyMap().get(WindConstants.TRACE_ID_NAME));
        Assertions.assertEquals(2, output.events.size());
    }

    private ObservedOutput output(Dispatch dispatch, int expectedEvents) {
        ObservedOutput output = new ObservedOutput(dispatch != Dispatch.DIRECT, expectedEvents);
        output.setContext(context);
        output.setName("real-output-" + outputs.size());
        PatternLayoutEncoder encoder = new PatternLayoutEncoder();
        encoder.setContext(context);
        encoder.setPattern("%X{__traceId__}|%X{__spanId__}|%X{native}|%X{good}|%X{bad}|%msg%n");
        encoder.start();
        output.setEncoder(encoder);
        output.setOutputStream(output.bytes);
        output.start();
        outputs.add(output);
        return output;
    }

    private Logger logger(ObservedOutput output, Dispatch dispatch) {
        Appender<ILoggingEvent> entry = output;
        if (dispatch == Dispatch.ASYNC) {
            AsyncAppender async = new AsyncAppender();
            async.setContext(context);
            async.setName("async");
            async.addAppender(output);
            async.start();
            entry = async;
        } else if (dispatch == Dispatch.DISRUPTOR) {
            LoggingEventAsyncDisruptorAppender disruptor = new LoggingEventAsyncDisruptorAppender();
            disruptor.setContext(context);
            disruptor.setName("disruptor");
            disruptor.setAddDefaultStatusListener(false);
            disruptor.addAppender(output);
            disruptor.start();
            entry = disruptor;
        }
        var logger = context.getLogger("mdc.failure." + dispatch);
        logger.setLevel(Level.INFO);
        logger.setAdditive(false);
        logger.addAppender(entry);
        return logger;
    }

    private static void await(CountDownLatch latch) {
        try {
            Assertions.assertTrue(latch.await(5, TimeUnit.SECONDS), "等待日志消费闸门超时");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    private enum Dispatch {
        DIRECT, ASYNC, DISRUPTOR
    }

    private static final class ThrowingValue {
        private final AtomicInteger calls = new AtomicInteger();

        @Override
        public String toString() {
            calls.incrementAndGet();
            throw new IllegalArgumentException("sensitive-source-detail");
        }
    }

    private static final class ObservedOutput extends OutputStreamAppender<ILoggingEvent> {

        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        private final List<ILoggingEvent> events = new CopyOnWriteArrayList<>();

        private final CountDownLatch released;

        private final CountDownLatch consumed;

        private ObservedOutput(boolean deferred, int expectedEvents) {
            released = new CountDownLatch(deferred ? 1 : 0);
            consumed = new CountDownLatch(expectedEvents);
        }

        @Override
        protected void append(ILoggingEvent event) {
            try {
                await(released);
                super.append(event);
                events.add(event);
            } finally {
                consumed.countDown();
            }
        }

        private void release() {
            released.countDown();
        }

        private String text() {
            return bytes.toString(StandardCharsets.UTF_8);
        }
    }
}
