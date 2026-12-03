package com.wind.logging.logback.mask;

import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxy;
import com.wind.mask.MaskRuleGroup;
import com.wind.mask.WindMasker;
import com.wind.mask.annotation.Sensitive;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@ResourceLock("wind.logging.mask-rules")
class MaskingMessageConverterOutputTests {

    private final MaskingMessageConverter converter = new MaskingMessageConverter();

    @BeforeEach
    @AfterEach
    void clearTestRules() {
        for (Class<?> type : List.of(SecretValue.class, FieldAnnotatedValue.class, TypeAnnotatedValue.class, RegisteredParent.class, Map.class)) {
            MaskingMessageConverter.LOG_MASK_RULE_REGISTRY.clearRules(type);
        }
    }

    @Test
    void testUnmatchedArgumentKeepsPreviouslyFormattedMessage() {
        PlainValue value = new PlainValue("原输出");
        LoggingEvent event = event("值={}", value);
        Assertions.assertEquals("值=原输出", event.getFormattedMessage());
        value.text = "后修改值";

        Assertions.assertEquals("值=原输出", converter.convert(event));
    }

    @Test
    void testUnmatchedMapKeepsPreviouslyFormattedMessage() {
        PlainValue value = new PlainValue("原输出");
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("plain", value);
        LoggingEvent event = event("映射={}", values);
        Assertions.assertEquals("映射={plain=原输出}", event.getFormattedMessage());
        value.text = "后修改值";
        values.put("added", "后追加字段");

        Assertions.assertEquals("映射={plain=原输出}", converter.convert(event));
    }

    @Test
    void testEmptyAndPrimitiveArgumentsKeepSlf4jFormatting() {
        LoggingEvent empty = event("纯文本");
        LoggingEvent primitive = event("转义=\\{} 数组={} 空值={}", new int[]{1, 2}, null);
        LoggingEvent collection = event("空集合={}", List.of());

        Assertions.assertEquals(empty.getFormattedMessage(), converter.convert(empty));
        Assertions.assertEquals(primitive.getFormattedMessage(), converter.convert(primitive));
        Assertions.assertEquals(collection.getFormattedMessage(), converter.convert(collection));
    }

    @Test
    void testRegisteredObjectKeepsExistingSuccessfulOutput() {
        registerSecretRule();
        SecretValue value = new SecretValue("敏感原文");

        String result = converter.convert(event("值={}", value));

        Assertions.assertEquals("值=SecretValue(secret=****** )", result);
        Assertions.assertEquals("敏感原文", value.secret);
    }

    @Test
    void testThrowableArgumentIsNotRemovedAfterCauseWasExtracted() {
        registerSecretRule();
        IllegalArgumentException argument = new IllegalArgumentException("参数异常");
        IllegalStateException cause = new IllegalStateException("真正的原因");
        LoggingEvent event = event("对象={} 异常参数={}", new SecretValue("敏感原文"), argument);
        ThrowableProxy proxy = new ThrowableProxy(cause);
        event.setThrowableProxy(proxy);

        String result = converter.convert(event);

        Assertions.assertEquals("对象=SecretValue(secret=****** ) 异常参数=java.lang.IllegalArgumentException: 参数异常", result);
        Assertions.assertSame(proxy, event.getThrowableProxy());
        Assertions.assertSame(argument, event.getArgumentArray()[1]);
    }

    @Test
    void testCollectionWithLeadingNullMasksLaterObject() {
        registerSecretRule();
        SecretValue value = new SecretValue("敏感原文");
        List<Object> values = Arrays.asList(null, value);

        String result = converter.convert(event("列表={}", values));

        Assertions.assertEquals("列表=[null, SecretValue(secret=****** )]", result);
        Assertions.assertSame(value, values.get(1));
        Assertions.assertEquals("敏感原文", value.secret);
    }

    @Test
    void testMixedObjectArrayMasksOnlyMatchingElements() {
        registerSecretRule();
        PlainValue plain = new PlainValue("自定义文本");
        SecretValue secret = new SecretValue("敏感原文");
        Object[] values = {plain, secret};

        String result = converter.convert(event("数组={}", (Object) values));

        Assertions.assertEquals("数组=[自定义文本, SecretValue(secret=****** )]", result);
        Assertions.assertSame(plain, values[0]);
        Assertions.assertSame(secret, values[1]);
    }

    @Test
    void testMixedCollectionMasksOnlyMatchingElements() {
        registerSecretRule();
        List<Object> values = List.of(new PlainValue("自定义文本"), new SecretValue("敏感原文"));

        String result = converter.convert(event("列表={}", values));

        Assertions.assertEquals("列表=[自定义文本, SecretValue(secret=****** )]", result);
    }

    @Test
    void testPlainMemberFormattingFailureDoesNotUndoOtherMasks() {
        registerSecretRule();
        SecretValue first = new SecretValue("第一个敏感原文");
        SecretValue nested = new SecretValue("集合内敏感原文");

        String result = converter.convert(event("对象={} 列表={}", first, List.of(nested, new ThrowingPlainValue())));

        Assertions.assertEquals("对象=SecretValue(secret=****** ) 列表=[SecretValue(secret=****** ), [FAILED toString()]]", result);
        Assertions.assertEquals("第一个敏感原文", first.secret);
        Assertions.assertEquals("集合内敏感原文", nested.secret);
    }

    @Test
    void testThrowableContainerMemberRemainsMessageText() {
        registerSecretRule();
        List<Object> values = List.of(new SecretValue("敏感原文"), new IllegalArgumentException("成员异常"));

        String result = converter.convert(event("列表={}", values));

        Assertions.assertEquals("列表=[SecretValue(secret=****** ), java.lang.IllegalArgumentException: 成员异常]", result);
    }

    @Test
    void testTypedArrayKeepsExistingSizeLimit() {
        registerSecretRule();
        SecretValue[] values = new SecretValue[129];
        Arrays.fill(values, new SecretValue("敏感原文"));

        String result = converter.convert(event("数组={}", (Object) values));

        Assertions.assertEquals("数组=" + values.getClass().getName() + " 对象的大小超过：128", result);
    }

    @ParameterizedTest
    @CsvSource({"list,128", "array,128", "map,128", "list,129", "array,129", "map,129"})
    void testContainerSizeLimitAvoidsFormattingOmittedMembers(String containerType, int size) {
        registerSecretRule();
        SecretValue secret = new SecretValue("敏感原文");
        CountingPlainValue plain = new CountingPlainValue(size > 128);
        Object values = container(containerType, size, secret, plain);
        List<?> originalMembers = new ArrayList<>(containerMembers(values));

        String result = converter.convert(event("容器={}", values));

        if (size > 128) {
            Assertions.assertEquals("容器=" + oversizedMessage(containerType), result);
            Assertions.assertEquals(0, plain.formatCalls, "超限容器成员不应进入格式化");
        } else {
            Assertions.assertTrue(result.contains("SecretValue(secret=****** )"));
            Assertions.assertTrue(result.contains("普通成员"));
            Assertions.assertFalse(result.contains("对象的大小超过"));
            Assertions.assertEquals(1, plain.formatCalls, "边界内的普通成员仍按自身文本输出");
        }
        Assertions.assertFalse(result.contains("敏感原文"));
        Assertions.assertEquals("敏感原文", secret.secret);
        Assertions.assertEquals(originalMembers, containerMembers(values));
    }

    @ParameterizedTest
    @ValueSource(strings = {"list", "array", "map"})
    void testNestedOversizedContainerSkipsMemberFormatting(String containerType) {
        registerSecretRule();
        SecretValue outerSecret = new SecretValue("外层敏感原文");
        SecretValue innerSecret = new SecretValue("内层敏感原文");
        CountingPlainValue plain = new CountingPlainValue(true);
        Object nested = container(containerType, 129, innerSecret, plain);
        List<?> originalMembers = new ArrayList<>(containerMembers(nested));
        List<Object> outer = List.of(outerSecret, nested);

        String result = converter.convert(event("外层={}", outer));

        Assertions.assertEquals("外层=[SecretValue(secret=****** ), " + oversizedMessage(containerType) + "]", result);
        Assertions.assertEquals(0, plain.formatCalls);
        Assertions.assertEquals("外层敏感原文", outerSecret.secret);
        Assertions.assertEquals("内层敏感原文", innerSecret.secret);
        Assertions.assertSame(nested, outer.get(1));
        Assertions.assertEquals(originalMembers, containerMembers(nested));
    }

    @Test
    void testTypedArrayKeepsRuleRegisteredForDeclaredParentType() {
        MaskingMessageConverter.LOG_MASK_RULE_REGISTRY.registerRules(
                MaskRuleGroup.builder().form(RegisteredParent.class).of("secret", WindMasker.ASTERISK).build());
        RegisteredParent[] values = {new ChildValue()};

        String result = converter.convert(event("数组={}", (Object) values));

        Assertions.assertEquals("数组=[ChildValue(secret=****** )]", result);
    }

    @Test
    void testMixedCollectionKeepsRulesRegisteredForInheritedFields() {
        MaskingMessageConverter.LOG_MASK_RULE_REGISTRY.registerRules(
                MaskRuleGroup.builder().form(RegisteredParent.class).of("secret", WindMasker.ASTERISK).build());
        List<RegisteredParent> values = List.of(new RegisteredParent(), new ChildValue());

        String result = converter.convert(event("列表={}", values));

        Assertions.assertEquals("列表=[RegisteredParent(secret=****** ), ChildValue(secret=****** )]", result);
    }

    @Test
    void testSelectedCollectionKeepsMaskingObjectsInsideUnregisteredMap() {
        registerSecretRule();
        SecretValue first = new SecretValue("第一个敏感原文");
        SecretValue nested = new SecretValue("Map内敏感原文");
        List<Object> values = List.of(first, Map.of("entry", nested));

        String result = converter.convert(event("列表={}", values));

        Assertions.assertEquals("列表=[SecretValue(secret=****** ), {entry=SecretValue(secret=****** ) }]", result);
        Assertions.assertEquals("Map内敏感原文", nested.secret);
    }

    @Test
    void testRepeatedSensitiveObjectKeepsReferenceMarker() {
        registerSecretRule();
        SecretValue value = new SecretValue("敏感原文");

        String result = converter.convert(event("列表={}", List.of(value, value)));

        Assertions.assertTrue(result.startsWith("列表=[SecretValue(secret=****** ), @ref["));
        Assertions.assertFalse(result.contains("敏感原文"));
    }

    @Test
    void testSelfReferencingCollectionKeepsReferenceMarker() {
        registerSecretRule();
        List<Object> values = new ArrayList<>();
        values.add(new SecretValue("敏感原文"));
        values.add(values);
        values.add(new PlainValue("自定义文本"));

        String result = converter.convert(event("列表={}", values));

        Assertions.assertTrue(result.startsWith("列表=[SecretValue(secret=****** ), @ref["));
        Assertions.assertTrue(result.endsWith(", 自定义文本]"));
        Assertions.assertFalse(result.contains("敏感原文"));
        Assertions.assertSame(values, values.get(1));
    }

    @Test
    void testMapInterfaceRuleAppliesToConcreteMap() {
        MaskingMessageConverter.LOG_MASK_RULE_REGISTRY.registerRules(
                MaskRuleGroup.builder().form(Map.class).of("password", WindMasker.ASTERISK).build());
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("password", "敏感原文");
        values.put("label", "正常值");

        String result = converter.convert(event("映射={}", values));

        Assertions.assertEquals("映射={password=******, label=正常值 }", result);
        Assertions.assertEquals("敏感原文", values.get("password"));
    }

    @Test
    void testFieldAnnotationWorksWithoutTypeAnnotation() {
        String result = converter.convert(event("值={}", new FieldAnnotatedValue()));

        Assertions.assertEquals("值=FieldAnnotatedValue(secret=****** )", result);
    }

    @Test
    void testTypeAnnotationNamesWorkWithoutFieldAnnotation() {
        String result = converter.convert(event("值={}", new TypeAnnotatedValue()));

        Assertions.assertEquals("值=TypeAnnotatedValue(secret=****** )", result);
    }

    @Test
    void testRegistrationAndRemovalTakeEffectForExistingConverter() {
        SecretValue value = new SecretValue("敏感原文");
        Assertions.assertEquals("值=原始对象:敏感原文", converter.convert(event("值={}", value)));
        registerSecretRule();

        Assertions.assertEquals("值=SecretValue(secret=****** )", converter.convert(event("值={}", value)));
        MaskingMessageConverter.LOG_MASK_RULE_REGISTRY.clearRules(SecretValue.class);
        Assertions.assertEquals("值=原始对象:敏感原文", converter.convert(event("值={}", value)));
    }

    private void registerSecretRule() {
        MaskingMessageConverter.LOG_MASK_RULE_REGISTRY.registerRules(
                MaskRuleGroup.builder().form(SecretValue.class).of("secret", WindMasker.ASTERISK).build());
    }

    private Object container(String type, int size, SecretValue secret, CountingPlainValue plain) {
        List<Object> values = new ArrayList<>();
        values.add(secret);
        values.add(plain);
        while (values.size() < size) {
            values.add("普通填充");
        }
        return switch (type) {
            case "list" -> values;
            case "array" -> values.toArray();
            case "map" -> {
                Map<String, Object> result = new LinkedHashMap<>();
                for (int i = 0; i < values.size(); i++) {
                    result.put("item-" + i, values.get(i));
                }
                yield result;
            }
            default -> throw new IllegalArgumentException("未知容器类型: " + type);
        };
    }

    private List<?> containerMembers(Object container) {
        if (container instanceof Map<?, ?> values) {
            return new ArrayList<>(values.values());
        }
        if (container instanceof Object[] values) {
            return Arrays.asList(values);
        }
        return (List<?>) container;
    }

    private String oversizedMessage(String containerType) {
        String className = "map".equals(containerType) ? LinkedHashMap.class.getName() : Object[].class.getName();
        return className + " 对象的大小超过：128";
    }

    private LoggingEvent event(String message, Object... arguments) {
        LoggingEvent event = new LoggingEvent();
        event.setMessage(message);
        event.setArgumentArray(arguments);
        return event;
    }

    private static class PlainValue {

        private String text;

        private PlainValue(String text) {
            this.text = text;
        }

        @Override
        public String toString() {
            return text;
        }
    }

    private static class ThrowingPlainValue {

        @Override
        public String toString() {
            throw new IllegalStateException("合成的普通成员格式化失败");
        }
    }

    private static class CountingPlainValue {

        private final boolean failOnFormat;

        private int formatCalls;

        private CountingPlainValue(boolean failOnFormat) {
            this.failOnFormat = failOnFormat;
        }

        @Override
        public String toString() {
            formatCalls++;
            if (failOnFormat) {
                throw new IllegalStateException("超限容器成员不应被格式化");
            }
            return "普通成员";
        }
    }

    private static class SecretValue {

        private final String secret;

        private SecretValue(String secret) {
            this.secret = secret;
        }

        @Override
        public String toString() {
            return "原始对象:" + secret;
        }
    }

    private static class FieldAnnotatedValue {

        @Sensitive(masker = StarMasker.class)
        private final String secret = "敏感原文";
    }

    private static class RegisteredParent {

        private final String secret = "敏感原文";

        @Override
        public String toString() {
            return "父类原文:" + secret;
        }
    }

    private static class ChildValue extends RegisteredParent {
    }

    @Sensitive(names = "secret", masker = StarMasker.class)
    private static class TypeAnnotatedValue {

        private final String secret = "敏感原文";
    }

    public static class StarMasker implements WindMasker<Object, String> {

        @Override
        public String mask(Object value) {
            return "******";
        }
    }
}
