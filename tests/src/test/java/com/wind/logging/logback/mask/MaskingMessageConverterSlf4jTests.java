package com.wind.logging.logback.mask;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.PatternLayout;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import ch.qos.logback.core.OutputStreamAppender;
import ch.qos.logback.core.encoder.LayoutWrappingEncoder;
import com.wind.mask.MaskRuleGroup;
import com.wind.mask.WindMasker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.slf4j.Logger;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@ResourceLock("wind.logging.mask-rules")
class MaskingMessageConverterSlf4jTests {

    private final LoggerContext context = new LoggerContext();

    private final ByteArrayOutputStream output = new ByteArrayOutputStream();

    private Logger logger;

    @BeforeEach
    void setUp() {
        MaskingMessageConverter.LOG_MASK_RULE_REGISTRY.clearRules(Map.class);
        MaskingMessageConverter.LOG_MASK_RULE_REGISTRY.clearRules(LinkedHashMap.class);
        MaskingMessageConverter.LOG_MASK_RULE_REGISTRY.registerRules(MaskRuleGroup.builder()
                .form(SensitiveRequest.class).of("secret", WindMasker.ASTERISK).build());
        context.setMDCAdapter(new LogbackMDCAdapter());
        PatternLayout layout = new PatternLayout();
        layout.setContext(context);
        layout.getInstanceConverterMap().put("msg", MaskingMessageConverter::new);
        layout.setPattern("%msg%n");
        layout.start();
        LayoutWrappingEncoder<ILoggingEvent> encoder = new LayoutWrappingEncoder<>();
        encoder.setContext(context);
        encoder.setLayout(layout);
        encoder.setCharset(StandardCharsets.UTF_8);
        encoder.start();
        OutputStreamAppender<ILoggingEvent> appender = new OutputStreamAppender<>();
        appender.setContext(context);
        appender.setEncoder(encoder);
        appender.setOutputStream(output);
        appender.start();
        var backendLogger = context.getLogger("mask.contract");
        backendLogger.setAdditive(false);
        backendLogger.setLevel(Level.INFO);
        backendLogger.addAppender(appender);
        context.start();
        logger = backendLogger;
    }

    @AfterEach
    void tearDown() {
        context.stop();
        MaskingMessageConverter.LOG_MASK_RULE_REGISTRY.clearRules(SensitiveRequest.class);
        MaskingMessageConverter.LOG_MASK_RULE_REGISTRY.clearRules(Map.class);
        MaskingMessageConverter.LOG_MASK_RULE_REGISTRY.clearRules(LinkedHashMap.class);
    }

    @Test
    void testRegisteredDtoIsMaskedWhenPassedDirectly() {
        SensitiveRequest request = new SensitiveRequest();

        logger.info("request={}", request);

        assertMaskedAndUnchanged(request);
    }

    @Test
    void testRegisteredDtoIsMaskedInsideList() {
        SensitiveRequest request = new SensitiveRequest();

        logger.info("request={}", List.of(request));

        assertMaskedAndUnchanged(request);
    }

    @Test
    void testRegisteredDtoIsMaskedInsideUnregisteredMap() {
        SensitiveRequest request = new SensitiveRequest();

        logger.info("request={}", Map.of("payload", request));

        assertMaskedAndUnchanged(request);
    }

    @Test
    void testRegisteredDtoIsMaskedInsideListContainingUnregisteredMap() {
        SensitiveRequest request = new SensitiveRequest();

        logger.info("request={}", List.of(Map.of("payload", request)));

        assertMaskedAndUnchanged(request);
    }

    @Test
    void testRegisteredDtoIsMaskedInsideMapContainingObjectArray() {
        SensitiveRequest request = new SensitiveRequest();

        logger.info("request={}", Map.of("payload", new Object[]{request}));

        assertMaskedAndUnchanged(request);
    }

    @Test
    void testSelfReferencingMapKeepsReferenceMarkerAndSourceIdentity() {
        SensitiveRequest request = new SensitiveRequest();
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("payload", request);
        values.put("self", values);

        logger.info("request={}", values);

        assertMaskedAndUnchanged(request);
        Assertions.assertTrue(output.toString(StandardCharsets.UTF_8).contains("self=@ref["));
        Assertions.assertSame(values, values.get("self"));
        Assertions.assertSame(request, values.get("payload"));
    }

    @Test
    void testPlainMapMembersKeepSafeTextWithoutUndoingDtoMask() {
        SensitiveRequest request = new SensitiveRequest();
        PlainMember plain = new PlainMember();
        ThrowingMember broken = new ThrowingMember();
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("payload", request);
        values.put("plain", plain);
        values.put("broken", broken);

        logger.info("request={}", values);

        assertMaskedAndUnchanged(request);
        String actual = output.toString(StandardCharsets.UTF_8);
        Assertions.assertTrue(actual.contains("plain=自定义显示"));
        Assertions.assertFalse(actual.contains("不得反射打印的普通字段"));
        Assertions.assertTrue(actual.contains("broken=[FAILED toString()]"));
        Assertions.assertSame(plain, values.get("plain"));
        Assertions.assertSame(broken, values.get("broken"));
    }

    @Test
    void testMapKeysUseGeneralRulesWithoutMergingConcreteTypeRules() {
        MaskingMessageConverter.LOG_MASK_RULE_REGISTRY.registerRules(MaskRuleGroup.builder()
                .form(Map.class)
                .of("password", value -> "GENERAL-PASSWORD")
                .of("token", value -> "GENERAL-TOKEN")
                .next(LinkedHashMap.class)
                .of("password", value -> "SPECIFIC-PASSWORD")
                .build());
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("password", "synthetic-password");
        values.put("token", "synthetic-token");

        logger.info("request={}", values);

        String actual = output.toString(StandardCharsets.UTF_8);
        Assertions.assertTrue(actual.contains("password=GENERAL-PASSWORD"), () -> "Map 应使用原通用规则: " + actual);
        Assertions.assertTrue(actual.contains("token=GENERAL-TOKEN"), () -> "Map 应使用原通用规则: " + actual);
        Assertions.assertFalse(actual.contains("SPECIFIC-PASSWORD"));
        Assertions.assertFalse(actual.contains("synthetic-password"));
        Assertions.assertFalse(actual.contains("synthetic-token"));
        Assertions.assertEquals("synthetic-password", values.get("password"));
        Assertions.assertEquals("synthetic-token", values.get("token"));
    }

    /**
     * 具体 Map 类注册不构成键规则；没有 Map.class 规则时沿用原消息格式。
     */
    @Test
    void testConcreteMapRegistrationAloneKeepsOriginalFormattedMessage() {
        MaskingMessageConverter.LOG_MASK_RULE_REGISTRY.registerRules(MaskRuleGroup.builder()
                .form(LinkedHashMap.class).of("password", value -> "SPECIFIC-PASSWORD").build());
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("password", "synthetic-password");
        values.put("plain", new PlainMember());

        logger.info("request={}", values);

        Assertions.assertEquals("request=" + values + System.lineSeparator(), output.toString(StandardCharsets.UTF_8));
    }

    private void assertMaskedAndUnchanged(SensitiveRequest request) {
        String actual = output.toString(StandardCharsets.UTF_8);
        Assertions.assertTrue(actual.contains("******"), () -> "实际日志未脱敏: " + actual);
        Assertions.assertFalse(actual.contains("synthetic-secret"), () -> "实际日志泄漏原值: " + actual);
        Assertions.assertEquals("synthetic-secret", request.secret);
    }

    private static final class SensitiveRequest {

        private final String secret = "synthetic-secret";

        @Override
        public String toString() {
            return "SensitiveRequest(secret=" + secret + ")";
        }
    }

    private static final class PlainMember {

        private final String detail = "不得反射打印的普通字段";

        @Override
        public String toString() {
            return "自定义显示";
        }
    }

    private static final class ThrowingMember {

        @Override
        public String toString() {
            throw new IllegalStateException("合成的 Map 普通成员格式化失败");
        }
    }
}
