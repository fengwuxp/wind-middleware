package com.wind.mask;

import com.wind.mask.annotation.Sensitive;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class MaskRuleRegistryTests {

    private final MaskRuleRegistry registry = new MaskRuleRegistry();

    @Test
    void testFieldAnnotationRequiresMaskWithoutTypeAnnotation() {
        Assertions.assertTrue(registry.requireMask(FieldAnnotatedValue.class));

        registry.clearRules(FieldAnnotatedValue.class);

        Assertions.assertTrue(registry.requireMask(FieldAnnotatedValue.class));
    }

    @Test
    void testTypeAnnotationNamesRequireMaskWithoutFieldAnnotation() {
        Assertions.assertTrue(registry.requireMask(TypeAnnotatedValue.class));

        registry.clearRules();

        Assertions.assertTrue(registry.requireMask(TypeAnnotatedValue.class));
    }

    @Test
    void testEmptyTypeAnnotationDoesNotRequireMask() {
        Assertions.assertFalse(registry.requireMask(EmptyAnnotatedValue.class));
    }

    @Test
    void testUnannotatedTypeDoesNotRequireMask() {
        Assertions.assertFalse(registry.requireMask(PlainValue.class));
    }

    @Test
    void testRegistrationAndRemovalTakeEffect() {
        MaskRuleGroup rule = MaskRuleGroup.builder().form(PlainValue.class)
                .of(WindMasker.ASTERISK, "secret").last();
        Assertions.assertFalse(registry.requireMask(PlainValue.class));

        registry.registerRule(rule);

        Assertions.assertTrue(registry.requireMask(PlainValue.class));

        registry.clearRules(PlainValue.class);

        Assertions.assertFalse(registry.requireMask(PlainValue.class));

        registry.registerRule(rule);
        registry.clearRules();

        Assertions.assertFalse(registry.requireMask(PlainValue.class));
    }

    private static class FieldAnnotatedValue {

        @Sensitive
        private String secret;
    }

    @Sensitive(names = "secret")
    private static class TypeAnnotatedValue {

        private String secret;
    }

    @Sensitive
    private static class EmptyAnnotatedValue {

        private String secret;
    }

    private static class PlainValue {

        private String secret;
    }
}
