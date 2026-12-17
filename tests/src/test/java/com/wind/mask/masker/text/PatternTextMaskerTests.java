package com.wind.mask.masker.text;

import com.wind.common.exception.BaseException;
import com.wind.mask.WindMasker;
import com.wind.mask.masker.StringRangMasker;
import org.junit.jupiter.api.Test;

import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 按公开文本结果验证预设规则、字面替换和不可变组合，不把正则实现细节当断言。
 *
 * @author wuxp
 * @since 2026-12-10
 */
class PatternTextMaskerTests {

    @Test
    void testBearerAndBasicKeepPrefixCaseAndSpacing() {
        PatternTextMasker masker = PatternTextMasker.httpAuth();
        assertEquals("  Bearer ****** / BASIC\t******  ", masker.mask("  Bearer abc.def-123 / BASIC\tYWJjZA==  "));
        assertEquals("BEARER ******", masker.mask("BEARER secretToken"));
        assertEquals("Basic ****** Basic ******", masker.mask("Basic YTpi Basic azph"));
        assertEquals("Basic ****** / Basic ******", masker.mask("Basic client-secret / Basic MTox"));
        assertEquals("Basic Bearer ******", masker.mask("Basic Bearer abc.def"));
    }

    @Test
    void testHttpAuthKeepsOrdinaryWordsAndDoesNotPartiallyMatchAssignments() {
        PatternTextMasker masker = PatternTextMasker.httpAuth();
        String english = "basic plan basic config basic sign=ok Basic plan Basic user Basic info Basic mode Basic config";
        assertEquals(english, masker.mask(english));
        String mixed = "Basic sign=ok; BASIC code==abc; Bearer sign=ok; bearer of news; notBearer token; Bearer";
        assertEquals(mixed, masker.mask(mixed));
        String query = "?proxy-authorization=bAsIc YWJjZA==&sign=ok";
        assertEquals(query, masker.mask(query));
        assertEquals("?proxy-authorization=******&sign=ok", masker.andThen(KeyValueTextMasker.DEFAULT).mask(query));
    }

    @Test
    void testPhoneCnDoesNotMatchInvalidPrefixOrPartOfLongNumber() {
        PatternTextMasker masker = PatternTextMasker.phoneCn();
        assertEquals("138****8000", masker.mask("13800138000"));
        String text = "10000000001 1733824800002 1866392817263849479 138001380001";
        assertEquals(text, masker.mask(text));
        assertEquals("电话:138****8000。", masker.mask("电话:13800138000。"));
    }

    @Test
    void testEmailDelegatesMatchedValueToExistingRangeMasker() {
        String address = "alice@example.com";
        assertEquals("Mail: " + StringRangMasker.email().mask(address) + "; done",
                PatternTextMasker.email().mask("Mail: " + address + "; done"));
        assertEquals("no-at-sign example@invalid", PatternTextMasker.email().mask("no-at-sign example@invalid"));
    }

    @Test
    void testFunctionAndValueMaskerReplacementResultsAreLiteral() {
        Function<MatchResult, String> groups = match -> "$1\\" + match.group(1);
        PatternTextMasker byMatch = PatternTextMasker.of(Pattern.compile("item:(\\d+)"), groups);
        assertEquals("$1\\42 / $1\\7", byMatch.mask("item:42 / item:7"));
        WindMasker<String, String> value = text -> "$0\\literal:" + text;
        PatternTextMasker byValue = PatternTextMasker.of(Pattern.compile("abc"), value);
        assertEquals("$0\\literal:abc", byValue.mask("abc"));
    }

    @Test
    void testNullReplacementStopsInheritedAndThen() {
        WindMasker<String, String> nullMasker = text -> null;
        WindMasker<String, String> mustNotRun = text -> {
            throw new AssertionError("null结果后不应继续调用后续规则");
        };
        Function<MatchResult, String> nullReplacement = match -> null;
        assertNull(PatternTextMasker.of(Pattern.compile("value"), nullReplacement).andThen(mustNotRun).mask("value"));
        assertNull(PatternTextMasker.of(Pattern.compile("value"), nullMasker).andThen(mustNotRun).mask("value"));
    }

    @Test
    void testNullBlankAndLongUnmatchedTextArePreservedWithoutCallingReplacer() {
        Function<MatchResult, String> mustNotRun = match -> {
            throw new AssertionError("空白输入不应执行正则替换回调");
        };
        PatternTextMasker masker = PatternTextMasker.of(Pattern.compile(".*"), mustNotRun);
        assertNull(masker.mask(null));
        String blank = " \t\n ";
        assertSame(blank, masker.mask(blank));
        assertEquals("", masker.mask(""));
        String longText = "safe-".repeat(2000);
        assertEquals(longText, PatternTextMasker.httpAuth().mask(longText));
    }

    @Test
    void testInheritedAndThenSupportsDifferentResultType() {
        WindMasker<String, Integer> lengthAfterMask = PatternTextMasker.httpAuth().andThen(String::length);
        assertEquals(13, lengthAfterMask.mask("Bearer secret"));
    }

    @Test
    void testCompositionWithKeyValueMaskerKeepsIndependentIdsAndTimestamp() {
        WindMasker<String, String> masker = WindMasker.chain(KeyValueTextMasker.DEFAULT,
                PatternTextMasker.httpAuth(), PatternTextMasker.phoneCn());
        assertEquals("password=****** Bearer ****** 138****8000 4111111111111111 1733824800002 1866392817263849479",
                masker.mask("password=short-secret Bearer abc.def 13800138000 4111111111111111 1733824800002 1866392817263849479"));
    }

    @Test
    void testNullFactoryArgumentsFailWithBaseException() {
        Function<MatchResult, String> replacer = match -> "masked";
        WindMasker<String, String> valueMasker = text -> "masked";
        assertThrows(BaseException.class, () -> PatternTextMasker.of(null, replacer));
        assertThrows(BaseException.class, () -> PatternTextMasker.of(null, valueMasker));
        assertThrows(BaseException.class,
                () -> PatternTextMasker.of(Pattern.compile("x"), (Function<MatchResult, String>) null));
        assertThrows(BaseException.class,
                () -> PatternTextMasker.of(Pattern.compile("x"), (WindMasker<String, String>) null));
        assertThrows(BaseException.class, () -> PatternTextMasker.httpAuth().andThen(null));
    }
}
