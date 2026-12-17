package com.wind.mask.masker.text;

import com.wind.common.exception.BaseException;
import com.wind.mask.MaskRuleGroup;
import com.wind.mask.MaskRuleRegistry;
import com.wind.mask.ObjectDataMasker;
import com.wind.mask.ObjectMaskPrinter;
import com.wind.mask.WindMasker;
import com.wind.mask.annotation.Sensitive;
import com.wind.mask.masker.MaskerFactory;
import lombok.Data;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证键值文本的词段边界及真实对象注解调用链。
 *
 * @author wuxp
 * @since 2026-12-10
 */
class KeyValueTextMaskerTests {

    @Test
    void testCredentialRootsOnlyMatchAtTheEndOfAKey() {
        for (String key : List.of("oldPassword", "newPassword", "new_password", "payPassword", "webhookSecret",
                "webhook_secret", "client-secret", "access_token", "authToken", "ID_TOKEN", "apiKey", "APIKey",
                "private_key", "secretKey", "accessKey", "userCredentials", "proxy-authorization", "set-cookie",
                "credential", "authentication", "pwd", "passwd", "key", "KEY", "signature", "v2Token", "tenantApiKey")) {
            assertTrue(KeyValueTextMasker.DEFAULT.matchesKey(key), key);
            assertEquals(key + "=******", KeyValueTextMasker.DEFAULT.mask(key + "=short"), key);
            assertEquals("{\"" + key + "\":\"******\"}", KeyValueTextMasker.DEFAULT.mask("{\"" + key + "\":\"short\"}"));
        }
        assertFalse(KeyValueTextMasker.DEFAULT.matchesKey(null));
        for (String key : List.of("", " ", "primaryKey", "monkey", "cacheKey", "sortKey", "passwordPolicy",
                "tokenType", "secretVersion", "design", "sign", "signStatus", "spin", " key", "mySignature",
                "notpassword", "oldtoken", "APISECRET", "otp", "verifyCode", "cardNumber", "pan", "pin", "cvv", "cvc")) {
            assertFalse(KeyValueTextMasker.DEFAULT.matchesKey(key), key);
        }
        String plain = "{\"primaryKey\":\"one\",\"passwordPolicy\":\"strict\",\"sign\":true}";
        assertEquals(plain, KeyValueTextMasker.DEFAULT.mask(plain));
        assertEquals("sign=visible&signature=******", KeyValueTextMasker.DEFAULT.mask("sign=visible&signature=secret"));
    }

    @Test
    void testAuthorizationValueIncludesTheSchemeAndCredential() {
        assertEquals("Authorization=******", KeyValueTextMasker.DEFAULT.mask("Authorization=Bearer secretToken"));
        assertEquals("Authorization=******&a=1", KeyValueTextMasker.DEFAULT.mask("Authorization=Bearer myJwt.123&a=1"));
        assertEquals("?proxy-authorization=****** keep=1", KeyValueTextMasker.DEFAULT.mask("?proxy-authorization=bAsIc\tYWJjZA== keep=1"));
        assertEquals("Authorization=******", KeyValueTextMasker.DEFAULT.mask("Authorization=Bearer ******"));
    }

    @Test
    void testNullWhitespaceAndLongTextRemainUnchanged() {
        Assertions.assertNull(KeyValueTextMasker.DEFAULT.mask(null));
        assertEquals("", KeyValueTextMasker.DEFAULT.mask(""));
        assertEquals(" \t\r\n ", KeyValueTextMasker.DEFAULT.mask(" \t\r\n "));
        assertEquals("  keep spacing  ", KeyValueTextMasker.DEFAULT.mask("  keep spacing  "));
        String longText = "内容".repeat(5000);
        assertEquals(longText, KeyValueTextMasker.DEFAULT.mask(longText));
        assertEquals("  token=******  ", KeyValueTextMasker.DEFAULT.mask("  token=short  "));
    }

    @Test
    void testJsonStringEscapesAndTruncatedEndings() {
        String escaped = "{\"password\":\"a\\\"b\\\\c\",\"visible\":\"kept\"}";
        assertEquals("{\"password\":\"******\",\"visible\":\"kept\"}", KeyValueTextMasker.DEFAULT.mask(escaped));
        assertEquals("{\"token\":\"******", KeyValueTextMasker.DEFAULT.mask("{\"token\":\"unfinished"));
        assertEquals("{\"token\":\"******", KeyValueTextMasker.DEFAULT.mask("{\"token\":\"unfinished\\"));
        assertEquals("{\"token\":\"******", KeyValueTextMasker.DEFAULT.mask("{\"token\":\"unfinished\\\""));
        assertEquals("{\"token\":\"******", KeyValueTextMasker.DEFAULT.mask("{\"token\":\""));
        assertEquals("{\"token\":\"******\"}", KeyValueTextMasker.DEFAULT.mask("{\"token\":\"\"}"));
    }

    @Test
    void testJsonScalarSecretsMaskValuesButPreserveNullLiteral() {
        String input = "{\"pwd\":1234,\"secret\":-1.25e+3,\"credentials\":true,\"password\":false,\"token\":null,\"count\":12}";
        assertEquals("{\"pwd\":\"******\",\"secret\":\"******\",\"credentials\":\"******\",\"password\":\"******\",\"token\":null,\"count\":12}",
                KeyValueTextMasker.DEFAULT.mask(input));
        assertEquals("{\"pwd\":\"******\"", KeyValueTextMasker.DEFAULT.mask("{\"pwd\":1234"));
        assertEquals("{\"password\":\"******\"}", KeyValueTextMasker.DEFAULT.mask("{\"password\":\"null\"}"));
        assertEquals("{\"password\":null}", KeyValueTextMasker.DEFAULT.mask("{\"password\":null}"));
    }

    @Test
    void testQueryAndFormPreserveNonSensitivePairs() {
        assertEquals("https://host/path?access_token=******&primaryKey=visible&client-secret=******",
                KeyValueTextMasker.DEFAULT.mask("https://host/path?access_token=short&primaryKey=visible&client-secret=secret"));
        assertEquals("password=******\npwd=******&sign=visible", KeyValueTextMasker.DEFAULT.mask("password=short\npwd=1234&sign=visible"));
    }

    @Test
    void testFreeTextWithoutKeysRemainsUnchanged() {
        String freeText = "Bearer secret Basic YTpi 13800138000 4111111111111111 1733824800001 1866392817263849473";
        assertEquals(freeText, KeyValueTextMasker.DEFAULT.mask(freeText));
        assertEquals("{\"timestamp\":1733824800001,\"phone\":13800138000}",
                KeyValueTextMasker.DEFAULT.mask("{\"timestamp\":1733824800001,\"phone\":13800138000}"));
    }

    @Test
    void testCustomKeysAreLiteralAndPreserveEmptyBoundaryWords() {
        KeyValueTextMasker masker = new KeyValueTextMasker(List.of("meta.key", "口令", "secret_", "_lead", "double__key"));
        assertTrue(masker.matchesKey("meta.key"));
        assertFalse(masker.matchesKey("metaXkey"));
        assertTrue(masker.matchesKey("secret_"));
        assertFalse(masker.matchesKey("secret"));
        assertTrue(masker.matchesKey("_lead"));
        assertFalse(masker.matchesKey("lead"));
        assertTrue(masker.matchesKey("double__key"));
        assertFalse(masker.matchesKey("doubleKey"));
        assertEquals("{\"meta.key\":\"******\",\"metaXkey\":\"visible\",\"口令\":\"******\"}",
                masker.mask("{\"meta.key\":\"secret\",\"metaXkey\":\"visible\",\"口令\":\"秘密\"}"));
        assertEquals("secret_=******&secret=visible", masker.mask("secret_=short&secret=visible"));
    }

    @Test
    void testCustomKeysDoNotInheritCredentialSuffixMatching() {
        KeyValueTextMasker masker = new KeyValueTextMasker(List.of("sessionSecret", "token"));
        assertEquals("session_secret=******&customToken=visible&token=******&password=visible",
                masker.mask("session_secret=short&customToken=visible&token=short&password=visible"));
        assertFalse(masker.matchesKey("customToken"));
        assertFalse(masker.matchesKey("otherSessionSecret"));
    }

    @Test
    void testEquivalentKeySetsAndCallerMutationKeepPublicResultsStable() {
        List<String> callerKeys = new ArrayList<>(List.of("oneToken", "twoToken", "oneToken"));
        KeyValueTextMasker masker = new KeyValueTextMasker(callerKeys);
        callerKeys.clear();
        callerKeys.add("password");
        String input = "one_token=a&two-token=b&password=visible";
        String expected = "one_token=******&two-token=******&password=visible";
        assertEquals(expected, masker.mask(input));
        assertEquals(expected, new KeyValueTextMasker(List.of("twoToken", "oneToken")).mask(input));
    }

    @Test
    void testInvalidCustomKeyConfigurationFails() {
        assertThrows(BaseException.class, () -> new KeyValueTextMasker(List.of()));
        assertThrows(BaseException.class, () -> new KeyValueTextMasker(Arrays.asList("token", null)));
        assertThrows(BaseException.class, () -> new KeyValueTextMasker(List.of(" ")));
        assertThrows(BaseException.class, () -> new KeyValueTextMasker(List.of(" key")));
        assertThrows(BaseException.class, () -> new KeyValueTextMasker(List.of("key ")));
    }

    @Test
    void testFactoryCreatesMaskerWithCredentialPreset() {
        WindMasker<Object, Object> masker = MaskerFactory.getMasker(KeyValueTextMasker.class);
        assertEquals("token=******&sign=visible", masker.mask("token=short&sign=visible"));
    }

    @Test
    void testSensitiveAnnotationFlowsThroughRealObjectDataMasker() {
        String input = "{\"custom_token\":\"annotation-secret\",\"label\":\"visible\"}";
        ObjectDataMasker masker = ObjectDataMasker.ofDeepCopy(new MaskRuleRegistry());
        Payload original = new Payload();
        original.setText(input);
        for (int attempt = 0; attempt < 3; attempt++) {
            Payload result = masker.maskAs(original);
            Assertions.assertNotSame(original, result);
            assertEquals("{\"custom_token\":\"******\",\"label\":\"visible\"}", result.getText());
            assertEquals(input, original.getText());
        }
    }

    @Test
    void testSensitiveAnnotationFlowsThroughRealObjectMaskPrinterWithoutMutation() {
        String input = "{\"customToken\":\"printer-secret\",\"label\":\"visible\"}";
        ObjectMaskPrinter printer = new ObjectMaskPrinter(new MaskRuleRegistry());
        Payload original = new Payload();
        original.setText(input);
        for (int attempt = 0; attempt < 3; attempt++) {
            String output = printer.mask(original);
            assertTrue(output.contains("\"customToken\":\"******\""));
            assertTrue(output.contains("\"label\":\"visible\""));
            assertFalse(output.contains("printer-secret"));
            assertEquals(input, original.getText());
        }
    }

    @Test
    void testFieldNamesRequireAnObjectMaskerInBothParsingPaths() throws NoSuchFieldException {
        BaseException failure = assertThrows(BaseException.class,
                () -> MaskRuleGroup.builder().form(InvalidPayload.class).build());
        assertTrue(failure.getMessage().contains("ObjectMasker"));
        assertTrue(failure.getMessage().contains("text"));
        MaskRuleGroup group = new MaskRuleGroup(InvalidPayload.class, List.of());
        var field = InvalidPayload.class.getDeclaredField("text");
        assertThrows(BaseException.class, () -> group.getRuleByField(field));
    }

    @Test
    void testObjectDataMaskerRejectsIgnoredFieldNames() {
        ObjectDataMasker masker = ObjectDataMasker.ofDeepCopy(new MaskRuleRegistry());
        InvalidPayload original = new InvalidPayload();
        original.setText("paySecret=example");
        assertThrows(BaseException.class, () -> masker.maskAs(original));
        assertEquals("paySecret=example", original.getText());
    }

    @Test
    void testImplicitMaskerKeepsFieldNamesAndBareAnnotations() {
        MaskRuleGroup group = MaskRuleGroup.builder().form(DefaultPayload.class).build().getFirst();
        assertTrue(group.matchesWithName("text").keys().contains("paySecret"));
        assertTrue(group.matchesWithName("other").keys().isEmpty());
    }

    @Data
    public static class InvalidPayload {

        @Sensitive(names = "paySecret", masker = KeyValueTextMasker.class)
        private String text;
    }

    private static class DefaultPayload {

        @Sensitive(names = "paySecret")
        private String text;

        @Sensitive
        private String other;
    }

    /**
     * 通过无参构造器使用默认凭据规则。
     *
     * @author wuxp
     * @since 2026-12-10
     */
    @Data
    public static class Payload {

        @Sensitive(masker = KeyValueTextMasker.class)
        private String text;
    }
}
