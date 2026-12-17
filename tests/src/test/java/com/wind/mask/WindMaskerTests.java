package com.wind.mask;

import com.wind.common.exception.BaseException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 通用脱敏组合的跨类型、执行顺序与空结果契约，不依赖文本预设或内部结构。
 *
 * @author wuxp
 * @since 2026-12-10
 */
class WindMaskerTests {

    @Test
    void testAndThenConnectsDifferentInputAndOutputTypes() {
        WindMasker<CharSequence, Integer> length = CharSequence::length;
        WindMasker<Number, Long> timesTen = value -> value.longValue() * 10;
        WindMasker<CharSequence, Number> composed = length.<Number>andThen(timesTen);
        assertEquals(40L, composed.mask(new StringBuilder("four")));
        assertEquals(4, length.mask("four"));
    }

    @Test
    void testAndThenStopsAfterNullResult() {
        WindMasker<String, Integer> noResult = value -> null;
        WindMasker<Number, Long> mustNotRun = value -> {
            throw new AssertionError("上一步返回null后不应执行下一个步骤");
        };
        assertNull(noResult.andThen(mustNotRun).mask("value"));
    }

    @Test
    void testAndThenStopsBeforeFirstMaskerOnNullInput() {
        WindMasker<String, Integer> lengthOrZero = value -> value == null ? 0 : value.length();
        WindMasker<Integer, String> format = value -> "size=" + value;
        assertNull(lengthOrZero.andThen(format).mask(null));
        assertEquals("size=3", lengthOrZero.andThen(format).mask("abc"));
        assertEquals("null", WindMasker.ASTERISK.mask(null));
        assertNull(WindMasker.ASTERISK.andThen(String::length).mask(null));
        assertNull(WindMasker.NONE.mask(null));
    }

    @Test
    void testAndThenAndChainHandleTheSameInputs() {
        WindMasker<String, String> first = value -> value.isEmpty() ? null : "[" + value + "]";
        WindMasker<String, String> second = String::strip;
        WindMasker<String, String> chain = WindMasker.chain(first, second);
        WindMasker<String, String> pair = first.andThen(second);
        assertNull(chain.mask(null));
        assertNull(pair.mask(null));
        for (String input : List.of("", " ", "abc")) {
            assertEquals(chain.mask(input), pair.mask(input));
        }
    }

    @Test
    void testChainSnapshotsArrayAndKeepsStepOrderForNumbers() {
        WindMasker<Integer, Integer> addTwo = value -> value + 2;
        WindMasker<Integer, Integer> timesThree = value -> value * 3;
        @SuppressWarnings("unchecked")
        WindMasker<Integer, Integer>[] steps = new WindMasker[]{addTwo, timesThree};
        WindMasker<Integer, Integer> composed = WindMasker.chain(steps);
        steps[0] = value -> 100;
        steps[1] = null;
        assertEquals(18, composed.mask(4));
    }

    @Test
    void testChainShortCircuitsNullInputAndIntermediateResult() {
        WindMasker<Integer, Integer> mustNotRun = value -> {
            throw new AssertionError("null输入或中间结果之后不应执行步骤");
        };
        assertNull(WindMasker.chain(mustNotRun).mask(null));
        WindMasker<Integer, Integer> noResult = value -> null;
        assertNull(WindMasker.chain(noResult, mustNotRun).mask(1));
    }

    @Test
    void testChainEmptyArrayReturnsOriginalObject() {
        List<String> input = new ArrayList<>(List.of("original"));
        WindMasker<List<String>, List<String>> identity = WindMasker.chain();
        assertSame(input, identity.mask(input));
        assertNull(identity.mask(null));
    }

    @Test
    void testGenericCompositionDoesNotSkipBlankText() {
        WindMasker<String, String> wrap = value -> "[" + value + "]";
        assertEquals("[ ]", WindMasker.chain(wrap).mask(" "));
        assertEquals("[]", WindMasker.chain(wrap).mask(""));
        WindMasker<String, String> identity = value -> value;
        assertEquals("[ ]", identity.andThen(wrap).mask(" "));
    }

    @Test
    void testAndThenReturnsIndependentChainWithoutMutatingOriginal() {
        WindMasker<Integer, Integer> addTwo = value -> value + 2;
        WindMasker<Integer, Integer> timesThree = value -> value * 3;
        WindMasker<Integer, String> formatted = addTwo.andThen(timesThree).andThen(value -> "result=" + value);
        assertEquals("result=18", formatted.mask(4));
        assertEquals(6, addTwo.mask(4));
    }

    @Test
    void testNullCompositionArgumentsFailBeforeUse() {
        WindMasker<Integer, Integer> identity = value -> value;
        assertThrows(BaseException.class, () -> identity.andThen(null));
        assertThrows(BaseException.class, () -> WindMasker.chain((WindMasker<Integer, Integer>[]) null));
        assertThrows(BaseException.class, () -> WindMasker.chain(identity, null));
    }
}
