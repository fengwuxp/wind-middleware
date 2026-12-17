package com.wind.common.util;

import com.wind.common.exception.BaseException;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 纯文本边界不承担脱敏，保留UTF-16完整性和调用方流所有权。
 *
 * @author wuxp
 * @since 2026-12-10
 */
class TextTruncateUtilsTests {

    @Test
    void testTruncatePreservesWhitespaceAndDoesNotMaskContent() {
        assertNull(TextTruncateUtils.truncate(null, 10));
        assertEquals(" \t ", TextTruncateUtils.truncate(" \t ", 10));
        assertEquals("Bearer secret", TextTruncateUtils.truncate("Bearer secret", 50));
        assertEquals("abcd", TextTruncateUtils.truncate("abcdef", 4));
    }

    @Test
    void testSuffixFitsInsideLengthBudget() {
        String value = "x".repeat(100);
        assertEquals("x".repeat(20), TextTruncateUtils.truncate(value, 20));
        assertEquals("xx...", TextTruncateUtils.truncate(value, 5, "..."));
        assertEquals("xxx", TextTruncateUtils.truncate(value, 3, "..."));
        assertEquals("xx", TextTruncateUtils.truncate(value, 2, "..."));
        assertEquals("xxxx", TextTruncateUtils.truncate(value, 4, ""));
        assertEquals("xxxx", TextTruncateUtils.truncate(value, 4, null));
        assertEquals(value, TextTruncateUtils.truncate(value, value.length(), "..."));
        assertNull(TextTruncateUtils.truncate(null, 3, "…"));
    }

    @Test
    void testSurrogatePairIsNeverSplitAtEitherCutBoundary() {
        assertEquals("", TextTruncateUtils.truncate("😀abc", 1));
        assertEquals("😀", TextTruncateUtils.truncate("😀abc", 2));
        assertEquals("…", TextTruncateUtils.truncate("😀abc", 2, "…"));
        assertEquals("😀…", TextTruncateUtils.truncate("😀abc", 3, "…"));
        assertEquals("😀", TextTruncateUtils.truncate("😀abc", 2, "..."));
    }

    @Test
    void testTrimToNullIsExplicit() {
        assertNull(TextTruncateUtils.trimToNullAndTruncate(" \t ", 10));
        assertNull(TextTruncateUtils.trimToNullAndTruncate(null, 10));
        assertEquals("abc", TextTruncateUtils.trimToNullAndTruncate(" abc ", 3));
        assertEquals("ab…", TextTruncateUtils.trimToNullAndTruncate(" abcde ", 3, "…"));
        assertNull(TextTruncateUtils.trimToNullAndTruncate("   ", 3, "…"));
    }

    @Test
    void testReadUtf8IsBoundedAndLeavesStreamOpen() throws IOException {
        TrackingInputStream input = new TrackingInputStream("汉字余".getBytes(StandardCharsets.UTF_8));
        assertEquals("汉字", TextTruncateUtils.readUtf8(input, 6));
        assertEquals(3, input.available());
        assertFalse(input.closed);
        assertEquals("余", TextTruncateUtils.readUtf8(input, 6));
        assertEquals("", TextTruncateUtils.readUtf8(input, 6));
        assertNull(TextTruncateUtils.readUtf8(null, 6));
        input.close();
        assertTrue(input.closed);
    }

    @Test
    void testReadUtf8OmitsOnlyIncompleteCharactersAtByteLimit() throws IOException {
        for (String character : new String[]{"é", "汉", "😀"}) {
            byte[] bytes = ("a" + character).getBytes(StandardCharsets.UTF_8);
            for (int limit = 2; limit < bytes.length; limit++) {
                ByteArrayInputStream input = new ByteArrayInputStream(bytes);
                assertEquals("a", TextTruncateUtils.readUtf8(input, limit));
                assertEquals(bytes.length - limit, input.available());
            }
            assertEquals("a" + character, TextTruncateUtils.readUtf8(new ByteArrayInputStream(bytes), bytes.length));
        }
    }

    @Test
    void testReadUtf8PreservesReplacementCharactersForInvalidInput() throws IOException {
        byte[] invalid = {'a', (byte) 0xff, 'b'};
        assertEquals("a\uFFFDb", TextTruncateUtils.readUtf8(new ByteArrayInputStream(invalid), invalid.length));
        byte[] incomplete = {'a', (byte) 0xe6};
        assertEquals("a\uFFFD", TextTruncateUtils.readUtf8(new ByteArrayInputStream(incomplete), 3));
    }

    @Test
    void testInvalidBudgetsAreRejectedEvenForNullInput() {
        assertThrows(BaseException.class, () -> TextTruncateUtils.truncate(null, 0));
        assertThrows(BaseException.class, () -> TextTruncateUtils.trimToNullAndTruncate(" ", -1));
        assertThrows(BaseException.class, () -> TextTruncateUtils.readUtf8(null, 0));
    }

    private static final class TrackingInputStream extends ByteArrayInputStream {

        private boolean closed;

        private TrackingInputStream(byte[] bytes) {
            super(bytes);
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }
    }
}
