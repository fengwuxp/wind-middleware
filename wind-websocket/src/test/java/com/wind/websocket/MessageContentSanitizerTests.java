package com.wind.websocket;

import com.wind.websocket.chat.ChatMessageContent;
import com.wind.websocket.chat.ChatMessageContentType;
import com.wind.websocket.chat.ImmutableChatMessage;
import com.wind.websocket.chat.WindChatMessage;
import com.wind.websocket.core.WindSessionMessageActor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.owasp.html.Encoding;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MessageContentSanitizerTests {

    @ParameterizedTest
    @ValueSource(strings = {
            "<script>alert(1)</script>", "<ScRiPt>alert(1)</ScRiPt>",
            "<img src=x onerror=alert(1)>", "<svg/onload=alert(1)>",
            "<iframe srcdoc='<script>alert(1)</script>'></iframe>",
            "<a href='jav&#x61;script:alert(1)'>打开</a>",
            "<a href='java&#x09;script:alert(1)'>打开</a>",
            "<b>纯文本不接受富文本</b>", "<scr<script>ipt>alert(1)</scr<script>ipt>"
    })
    void testAssertAllowedContentRejectsHtmlMarkup(String input) {
        assertThrows(IllegalArgumentException.class, () -> MessageContentSanitizer.assertAllowedContent(input));
    }

    @ParameterizedTest
    @ValueSource(strings = {"你好 😀\n第二行", "1 < 2 && 3 > 2", "A&B，O'Reilly，\"引号\"", "&lt;script&gt;示例&lt;/script&gt;",
            "window.fetch = function() {}; navigator.sendBeacon('/example', localStorage.getItem('token'));"})
    void testAssertAllowedContentAllowsPlainTextWithoutRewriting(String input) {
        ImmutableChatMessage message = message(ChatMessageContent.text(input));
        assertDoesNotThrow(() -> MessageContentSanitizer.assertAllowedContent(message));
        assertEquals(input, message.getBody().getFirst().content());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\n\t"})
    void testAssertAllowedContentRejectsMissingText(String input) {
        assertThrows(IllegalArgumentException.class, () -> MessageContentSanitizer.assertAllowedContent(input));
    }

    @Test
    void testAssertAllowedContentExaminesEveryMessagePart() {
        ImmutableChatMessage message = message(ChatMessageContent.text("你好"), ChatMessageContent.text("<script>alert(1)</script>"));
        assertThrows(IllegalArgumentException.class, () -> MessageContentSanitizer.assertAllowedContent(message));
    }

    @Test
    void testAssertAllowedContentRejectsMalformedMessageBody() {
        assertThrows(IllegalArgumentException.class, () -> MessageContentSanitizer.assertAllowedContent((WindChatMessage) null));
        assertThrows(IllegalArgumentException.class, () -> MessageContentSanitizer.assertAllowedContent(ImmutableChatMessage.builder().build()));
        assertThrows(IllegalArgumentException.class, () -> MessageContentSanitizer.assertAllowedContent(message()));
        assertThrows(IllegalArgumentException.class, () -> MessageContentSanitizer.assertAllowedContent(message((ChatMessageContent) null)));
        assertThrows(IllegalArgumentException.class, () -> MessageContentSanitizer.assertAllowedContent(message(ChatMessageContent.of(null, "text"))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"javascript:alert(1)", "JaVaScRiPt:alert(1)", "java\nscript:alert(1)",
            "javascript&#58;alert(1)", "javascript&colon;alert(1)", "java&Tab;script:alert(1)", "data:text/html;base64,PHNjcmlwdD4=", "vbscript:msgbox(1)",
            "file:///etc/passwd", "//example.invalid/file", "\\\\example.invalid/file", "https://", "https:example.invalid",
            "https://user:password@example.invalid/file", " https://example.invalid/file", "bad%zz"})
    void testAssertAllowedContentRejectsDangerousResourceReferences(String resource) {
        for (ChatMessageContentType type : List.of(ChatMessageContentType.IMAGE, ChatMessageContentType.VIDEO,
                ChatMessageContentType.AUDIO, ChatMessageContentType.FILE)) {
            assertThrows(IllegalArgumentException.class, () -> MessageContentSanitizer.assertAllowedContent(message(ChatMessageContent.of(type, resource))));
            assertThrows(IllegalArgumentException.class, () -> MessageContentSanitizer.sanitize(message(ChatMessageContent.of(type, resource))));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://example.invalid/file?name=a%20b&signature=test", "HTTP://example.invalid/file",
            "/uploads/test.png", "uploads/test.png", "file-id"})
    void testAssertAllowedContentPreservesResourceReferencesAndVariables(String resource) {
        ChatMessageContent part = ChatMessageContent.of(ChatMessageContentType.IMAGE, resource, Map.of("name", "附件.png"));
        ImmutableChatMessage message = message(part);
        assertDoesNotThrow(() -> MessageContentSanitizer.assertAllowedContent(message));
        assertSame(part, message.getBody().getFirst());
        assertEquals(resource, part.content());
        assertEquals("附件.png", part.variables().get("name"));
        assertEquals(resource, MessageContentSanitizer.sanitize(message).getBody().getFirst().content());
    }

    @ParameterizedTest
    @ValueSource(strings = {"<script>alert('test')</script>", "<img src=x onerror=alert(1)>", "<svg/onload=alert(1)>",
            "你好 😀\n1 < 2 && 3 > 2", "&lt;script&gt;示例&lt;/script&gt;", "\"双引号\"与'单引号'"})
    void testEscapeForHtmlTextPreservesTextWithoutExecutableMarkup(String input) {
        String escaped = MessageContentSanitizer.escapeForHtmlText(input);
        assertFalse(escaped.contains("<"));
        assertFalse(escaped.contains(">"));
        assertEquals(input, Encoding.decodeHtml(escaped, false));
        assertDoesNotThrow(() -> MessageContentSanitizer.assertAllowedContent(escaped));
    }

    @Test
    void testEscapeForHtmlTextEncodesLiteralEntitiesAndRequiresOriginalInput() {
        assertEquals("&amp;lt;script&amp;gt;", MessageContentSanitizer.escapeForHtmlText("&lt;script&gt;"));
        assertEquals("", MessageContentSanitizer.escapeForHtmlText(""));
        assertThrows(IllegalArgumentException.class, () -> MessageContentSanitizer.escapeForHtmlText(null));
    }

    @Test
    void testEscapeForHtmlTextEncodesFiveSpecialCharacters() {
        assertEquals("&amp;&lt;&gt;&quot;&#39;", MessageContentSanitizer.escapeForHtmlText("&<>\"'"));
    }

    @Test
    void testEscapeForHtmlTextPreservesLineEndingsUnicodeAndLiteralBraces() {
        String input = "你好 😀\r\n第二行\r第三行\n\t{{value}} \u00a0é";
        assertEquals(input, MessageContentSanitizer.escapeForHtmlText(input));
    }

    @Test
    void testRejectionDoesNotExposePayloadOrResourceCredentials() {
        String marker = "test-secret-marker";
        IllegalArgumentException htmlError = assertThrows(IllegalArgumentException.class,
                () -> MessageContentSanitizer.assertAllowedContent("<script>" + marker + "</script>"));
        IllegalArgumentException resourceError = assertThrows(IllegalArgumentException.class,
                () -> MessageContentSanitizer.assertAllowedContent(message(ChatMessageContent.file("https://example.invalid/%zz?token=" + marker))));
        assertFalse(htmlError.getMessage().contains(marker));
        assertFalse(resourceError.getMessage().contains(marker));
        assertNull(resourceError.getCause());
    }


    @ParameterizedTest
    @CsvSource({
            "'你好<b>世界</b><script>alert(1)</script>', '你好世界'",
            "'<img src=x onerror=alert(1)>保留文字', '保留文字'",
            "'<a href=javascript:alert(1)>打开</a>', '打开'",
            "'<svg onload=alert(1)></svg>正文', '正文'"
    })
    void testSanitizeRemovesMarkupAndExecutableContent(String input, String expected) {
        assertEquals(expected, MessageContentSanitizer.sanitizeHtml(input));
        assertEquals(expected, MessageContentSanitizer.sanitizeHtmlToPlainText(input));
    }

    @Test
    void testSanitizeHtmlReturnsEncodedFragment() {
        String input = "你好 😀\n1 < 2 && 3 > 2 <script>alert(1)</script>";
        String sanitized = MessageContentSanitizer.sanitizeHtml(input);
        assertEquals("你好 😀\n1 < 2 && 3 > 2 ", Encoding.decodeHtml(sanitized, false));
        assertFalse(sanitized.contains("<"));
        assertFalse(sanitized.contains(">"));
        assertEquals(sanitized, MessageContentSanitizer.sanitizeHtml(sanitized));
    }

    @Test
    void testSanitizeHtmlToPlainTextDoesNotDoubleDecode() {
        assertEquals("A&B，1 < 2，<script>示例</script>",
                MessageContentSanitizer.sanitizeHtmlToPlainText("A&B，1 < 2，&lt;script&gt;示例&lt;/script&gt;"));
        assertEquals("&lt;script&gt;", MessageContentSanitizer.sanitizeHtmlToPlainText("&amp;lt;script&amp;gt;"));
    }

    @Test
    void testSanitizeHtmlToPlainTextPreservesBareScriptAsText() {
        String script = "window.fetch = function() {};\nnavigator.sendBeacon('/example', localStorage.getItem('token'));";
        assertEquals(script, MessageContentSanitizer.sanitizeHtmlToPlainText(script));
    }

    @Test
    void testSanitizeAllowsEmptyFragmentsButRejectsNull() {
        assertEquals("", MessageContentSanitizer.sanitizeHtml(""));
        assertEquals("", MessageContentSanitizer.sanitizeHtmlToPlainText("<script>alert(1)</script>"));
        assertThrows(IllegalArgumentException.class, () -> MessageContentSanitizer.sanitizeHtml(null));
        assertThrows(IllegalArgumentException.class, () -> MessageContentSanitizer.sanitizeHtmlToPlainText(null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"a<b", "List<String>", "&lt;b&gt;你好&lt;/b&gt;", "<script>alert(1)</script>",
            "<p>A</p><p>B</p>", "你好 😀\r\nA&B，1 < 2"})
    void testSanitizeMessagePreservesPlainTextAcrossRepeatedCalls(String input) {
        ImmutableChatMessage original = message(ChatMessageContent.text(input));

        ImmutableChatMessage sanitized = MessageContentSanitizer.sanitize(original);
        ImmutableChatMessage sanitizedAgain = MessageContentSanitizer.sanitize(sanitized);

        assertEquals(input, sanitized.getBody().getFirst().content());
        assertEquals(input, sanitizedAgain.getBody().getFirst().content());
        assertEquals(input, original.getBody().getFirst().content());
    }

    @Test
    @SuppressWarnings("removal")
    void testSanitizeMessagePreservesEnvelopeAndCopiesContent() {
        ChatMessageContent first = ChatMessageContent.of(ChatMessageContentType.TEXT,
                "你好<b>世界</b><script>alert(1)</script>", Map.of("language", "zh-CN"));
        ChatMessageContent second = ChatMessageContent.text("A&B，1 < 2");
        String resource = "https://example.invalid/file?name=a%20b&signature=test";
        ChatMessageContent attachment = ChatMessageContent.file(resource);
        LocalDateTime created = LocalDateTime.of(2026, 12, 7, 10, 0);
        ImmutableChatMessage original = ImmutableChatMessage.builder()
                .id("message-1").fromUserId("legacy-user").sender(WindSessionMessageActor.ofUser("ignored-user"))
                .sessionId("session-1").sequenceId(12L).gmtCreate(created).metadata(Map.of("requestId", "request-1"))
                .body(List.of(first, second, attachment)).build();

        ImmutableChatMessage sanitized = MessageContentSanitizer.sanitize(original);

        assertNotSame(original, sanitized);
        assertEquals(original.getId(), sanitized.getId());
        assertEquals(original.getFromUserId(), sanitized.getFromUserId());
        assertEquals(original.getSender(), sanitized.getSender());
        assertEquals(original.getSessionId(), sanitized.getSessionId());
        assertEquals(original.getSequenceId(), sanitized.getSequenceId());
        assertEquals(original.getGmtCreate(), sanitized.getGmtCreate());
        assertEquals(original.getMetadata(), sanitized.getMetadata());
        assertEquals("你好<b>世界</b><script>alert(1)</script>", sanitized.getBody().get(0).content());
        assertEquals("A&B，1 < 2", sanitized.getBody().get(1).content());
        assertEquals(resource, sanitized.getBody().get(2).content());
        assertEquals(first.variables(), sanitized.getBody().get(0).variables());
        assertEquals("你好<b>世界</b><script>alert(1)</script>", first.content());
        sanitized.getBody().get(0).putVariable("language", "en-US");
        assertEquals("zh-CN", first.variables().get("language"));
    }

    @Test
    void testSanitizeMessageRejectsInvalidStructureAndBlankText() {
        assertThrows(IllegalArgumentException.class, () -> MessageContentSanitizer.sanitize(null));
        assertThrows(IllegalArgumentException.class, () -> MessageContentSanitizer.sanitize(message()));
        assertThrows(IllegalArgumentException.class, () -> MessageContentSanitizer.sanitize(message((ChatMessageContent) null)));
        assertThrows(IllegalArgumentException.class, () -> MessageContentSanitizer.sanitize(message(ChatMessageContent.of(null, "text"))));
        assertThrows(IllegalArgumentException.class, () -> MessageContentSanitizer.sanitize(message(ChatMessageContent.text(" "))));
        assertThrows(IllegalArgumentException.class, () -> MessageContentSanitizer.sanitize(message(
                ChatMessageContent.text("正常第一段"), ChatMessageContent.text("\n\t"))));
        assertThrows(IllegalArgumentException.class, () -> MessageContentSanitizer.sanitize(message(ChatMessageContent.file("javascript:alert(1)"))));
    }

    private static ImmutableChatMessage message(ChatMessageContent... body) {
        return ImmutableChatMessage.builder().body(Arrays.asList(body)).build();
    }
}
