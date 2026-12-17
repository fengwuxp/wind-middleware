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

    @Test
    void testNonEmptyRuleGroupIgnoresNullNamesAndKeys() {
        MaskRuleGroup rules = MaskRuleGroup.builder().form(PlainValue.class)
                .of(WindMasker.ASTERISK, "secret").last();

        Assertions.assertNull(rules.matchesWithName(null));
        Assertions.assertNull(rules.matchesWithKey(null));
        Assertions.assertNotNull(rules.matchesWithName("secret"));
        Assertions.assertNotNull(rules.matchesWithKey("clientSecret"));
    }

    @Test
    void testRuleMatchingRetainsCaseAndPatternSemantics() {
        MaskRule suffix = MaskRule.mark("secret", WindMasker.ASTERISK);
        MaskRule exact = MaskRule.mark("^password$", WindMasker.ASTERISK);

        Assertions.assertFalse(suffix.matches(null));
        for (int attempt = 0; attempt < 3; attempt++) {
            Assertions.assertTrue(suffix.matches("clientSecret"));
            Assertions.assertTrue(suffix.matches("SECRET"));
            Assertions.assertFalse(suffix.matches("secretPolicy"));
            Assertions.assertTrue(exact.matches("PASSWORD"));
            Assertions.assertFalse(exact.matches("passwordPolicy"));
        }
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
