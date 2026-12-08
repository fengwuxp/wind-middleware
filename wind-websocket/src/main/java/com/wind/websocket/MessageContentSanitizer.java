package com.wind.websocket;

import com.wind.websocket.chat.ChatMessageContent;
import com.wind.websocket.chat.ChatMessageContentType;
import com.wind.websocket.chat.ImmutableChatMessage;
import com.wind.websocket.chat.WindChatMessage;
import org.apache.commons.text.translate.CharSequenceTranslator;
import org.apache.commons.text.translate.EntityArrays;
import org.apache.commons.text.translate.LookupTranslator;
import org.owasp.html.Encoding;
import org.owasp.html.HtmlChangeListener;
import org.owasp.html.HtmlPolicyBuilder;
import org.owasp.html.HtmlSanitizer;
import org.owasp.html.HtmlStreamEventReceiver;
import org.owasp.html.PolicyFactory;
import org.springframework.util.Assert;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 消息正文的 HTML 净化、纯文本提取与严格内容策略断言。
 * <p>
 * 消息级处理保留 TEXT 原文；HTML 净化和 HTML 到纯文本转换仅供明确的 HTML 输入调用。
 * TEXT 必须使用文本节点渲染，不能作为 HTML、脚本或模板执行；严格断言不承诺检测任意 XSS。
 * 元数据和变量不在本类净化范围内；本类不承担隐私信息掩码、权限检查或消息投递。
 *
 * @author wuxp
 * @since 2026-12-07
 */
public final class MessageContentSanitizer {

    private static final String CONTENT_REQUIRED_MESSAGE = "消息内容不能为空";

    private static final String DISALLOWED_HTML_MESSAGE = "消息包含不允许的 HTML 内容";

    private static final PolicyFactory PLAIN_TEXT_POLICY = new HtmlPolicyBuilder().toFactory();

    // 保持五字符转义契约，避免额外编码 Unicode 字符或遗漏单引号。
    private static final CharSequenceTranslator HTML_TEXT_ESCAPER = new LookupTranslator(EntityArrays.BASIC_ESCAPE)
            .with(new LookupTranslator(Map.of("'", "&#39;")));

    private static final HtmlChangeListener<Void> REJECT_HTML = new HtmlChangeListener<>() {
        @Override
        public void discardedTag(Void context, String elementName) {
            throw new IllegalArgumentException(DISALLOWED_HTML_MESSAGE);
        }

        @Override
        public void discardedAttributes(Void context, String tagName, String... attributeNames) {
            throw new IllegalArgumentException(DISALLOWED_HTML_MESSAGE);
        }

        @Override
        public void discardedText(Void context, String elementName, String text) {
            throw new IllegalArgumentException(DISALLOWED_HTML_MESSAGE);
        }
    };

    private MessageContentSanitizer() {
        throw new AssertionError();
    }

    /**
     * 按无标签策略净化 HTML，移除标签、事件属性和脚本元素内容。
     *
     * @param html 不可信 HTML 片段，允许空字符串
     * @return 可用于普通 HTML 文本位置的片段；必须使用此返回值，不得再解码后拼接 HTML
     * @throws IllegalArgumentException 输入为 null
     */
    public static String sanitizeHtml(String html) {
        Assert.notNull(html, CONTENT_REQUIRED_MESSAGE);
        return PLAIN_TEXT_POLICY.sanitize(html);
    }

    /**
     * 从不可信 HTML 中提取净化后的纯文本，保留普通文字并按 HTML 语义解码实体。
     * 输出可能包含字面的尖括号，必须交给 textContent 或框架文本插值；不适合直接拼接 HTML。
     * 输入和输出的表示不同，不应对输出重复执行此转换；本方法不保留 HTML 段落和换行标签的排版。
     * 需要保留标签源码时使用纯文本节点，或在 HTML 文本输出边界调用 {@link #escapeForHtmlText(String)}。
     *
     * @param html 不可信 HTML 片段，允许空字符串
     * @return 去掉 HTML 标记和脚本元素内容后的纯文本，可能为空
     * @throws IllegalArgumentException 输入为 null
     */
    public static String sanitizeHtmlToPlainText(String html) {
        Assert.notNull(html, CONTENT_REQUIRED_MESSAGE);
        StringBuilder result = new StringBuilder(html.length());
        HtmlStreamEventReceiver textReceiver = new HtmlStreamEventReceiver() {
            @Override
            public void openDocument() {
            }

            @Override
            public void closeDocument() {
            }

            @Override
            public void openTag(String elementName, List<String> attrs) {
            }

            @Override
            public void closeTag(String elementName) {
            }

            @Override
            public void text(String text) {
                result.append(text);
            }
        };
        HtmlSanitizer.sanitize(html, PLAIN_TEXT_POLICY.apply(textReceiver));
        return result.toString();
    }

    /**
     * 按消息内容类型检查正文并返回新消息，保留身份、序号、时间、元数据、内容变量及合法资源引用。
     * TEXT 保留原文，不解析标签、不解码实体；附件仅检查协议，不改写签名 URL。
     * 返回的 TEXT 必须通过纯文本节点显示；需要处理 HTML 输入时应显式选择 HTML 净化方法。
     *
     * @param message 原始消息，不会被修改
     * @return 正文检查后的新消息，保留旧版 fromUserId 兼容字段，不修改原消息
     * @throws IllegalArgumentException 正文结构非法、任一文本为空白或附件地址不符合策略
     */
    @SuppressWarnings("removal")
    public static ImmutableChatMessage sanitize(ImmutableChatMessage message) {
        List<ChatMessageContent> body = requireBody(message);
        List<ChatMessageContent> sanitizedBody = new ArrayList<>(body.size());
        for (ChatMessageContent part : body) {
            requireContent(part);
            String content = part.content();
            if (part.contentType() == ChatMessageContentType.TEXT) {
                Assert.hasText(content, CONTENT_REQUIRED_MESSAGE);
            } else {
                checkResource(content);
            }
            sanitizedBody.add(ChatMessageContent.of(part.contentType(), content, part.variables()));
        }
        return new ImmutableChatMessage(message.getId(), message.getFromUserId(), message.getSender(), message.getSessionId(),
                List.copyOf(sanitizedBody), message.getGmtCreate(), message.getSequenceId(), message.getMetadata());
    }

    /**
     * 检查每段正文；TEXT 禁止 HTML 标记，附件仅允许 HTTP(S) 或相对资源引用。
     * 不改写原文或签名 URL，不代替会话权限、资源访问权限及渲染端的输出编码。
     *
     * @param message 待检查消息
     * @throws IllegalArgumentException 消息正文为空、内容类型缺失或内容不符合策略
     */
    public static void assertAllowedContent(WindChatMessage message) {
        for (ChatMessageContent part : requireBody(message)) {
            requireContent(part);
            if (part.contentType() == ChatMessageContentType.TEXT) {
                assertAllowedContent(part.content());
            } else {
                checkResource(part.content());
            }
        }
    }

    /**
     * 拒绝空白文本和 HTML 标记，允许普通文字、比较符号及作为文字交流的裸脚本。
     * 检查通过不代表原文适合直接拼接到 HTML；HTML 输出场景应使用 {@link #escapeForHtmlText(String)}。
     *
     * @param message 待检查的纯文本
     * @throws IllegalArgumentException 文本为空白或包含不允许的 HTML 标记
     */
    public static void assertAllowedContent(String message) {
        Assert.hasText(message, CONTENT_REQUIRED_MESSAGE);
        PLAIN_TEXT_POLICY.sanitize(message, REJECT_HTML, null);
    }

    /**
     * 将原始文本转义为 HTML 文本片段，保留标签和脚本的文字内容。
     * 仅在 HTML 文本输出边界调用一次并使用返回值；纯文本存储、传输和 textContent 渲染无需调用。
     * 不得先解码再拼接 HTML，也不得用于 JavaScript、CSS、URL 或事件属性上下文；本方法不做隐私脱敏。
     *
     * @param message 原始文本，不允许为 null
     * @return HTML 文本片段；重复调用会再次编码实体
     * @throws IllegalArgumentException 原始文本为 null
     */
    public static String escapeForHtmlText(String message) {
        Assert.notNull(message, CONTENT_REQUIRED_MESSAGE);
        return HTML_TEXT_ESCAPER.translate(message);
    }

    private static List<ChatMessageContent> requireBody(WindChatMessage message) {
        Assert.notNull(message, "消息不能为空");
        List<ChatMessageContent> body = message.getBody();
        Assert.notEmpty(body, "消息正文不能为空");
        return body;
    }

    private static void requireContent(ChatMessageContent part) {
        Assert.notNull(part, CONTENT_REQUIRED_MESSAGE);
        Assert.notNull(part.contentType(), "消息内容类型不能为空");
        Assert.notNull(part.content(), CONTENT_REQUIRED_MESSAGE);
    }

    private static void checkResource(String resource) {
        Assert.hasText(resource, "消息资源不能为空");
        assertResourceCharacters(resource);
        String decoded = Encoding.decodeHtml(resource, true);
        assertResourceCharacters(decoded);
        URI uri;
        try {
            uri = URI.create(decoded);
        } catch (IllegalArgumentException exception) {
            // 不附带原始地址或解析异常，避免签名、令牌和攻击内容进入日志。
            throw new IllegalArgumentException("消息资源地址格式不正确");
        }
        String scheme = uri.getScheme();
        if (scheme == null) {
            Assert.isTrue(!decoded.startsWith("//"), "消息资源不允许使用省略协议的地址");
            return;
        }
        Assert.isTrue("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme), "消息资源仅支持 HTTP(S) 协议");
        Assert.hasText(uri.getHost(), "消息资源地址缺少有效主机");
        Assert.isNull(uri.getRawUserInfo(), "消息资源地址不允许包含用户凭据");
    }

    private static void assertResourceCharacters(String resource) {
        for (int i = 0; i < resource.length(); i++) {
            char ch = resource.charAt(i);
            boolean unsupported = Character.isISOControl(ch) || Character.isWhitespace(ch) || ch == '\\';
            Assert.isTrue(!unsupported, "消息资源地址包含非法字符");
        }
    }

}
