package com.wind.common.util;

import com.wind.common.exception.AssertUtils;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * 文本限长与有界流读取。调用方负责内容脱敏及流的关闭。
 *
 * @author wuxp
 * @since 2026-12-10
 */
@NullMarked
public final class TextTruncateUtils {

    private TextTruncateUtils() {
        throw new AssertionError();
    }

    /**
     * 按 UTF-16 代码单元限长，保留完整代理对，默认不追加后缀。
     *
     * @param value 可空文本，保留原有空白
     * @param maxLength 正长度上限
     * @return 上限以内的文本，null 输入返回 null
     */
    public static @Nullable String truncate(@Nullable String value, int maxLength) {
        return truncate(value, maxLength, null);
    }

    /**
     * 仅在发生截断且预算大于后缀长度时追加完整后缀，正文截断不拆分代理对。
     *
     * @param value 可空文本
     * @param maxLength 包含后缀的 UTF-16 代码单元上限，必须为正
     * @param suffix 可选截断后缀
     * @return 上限以内的文本，null 输入返回 null
     */
    public static @Nullable String truncate(@Nullable String value, int maxLength, @Nullable String suffix) {
        AssertUtils.isTrue(maxLength > 0, "文本长度上限必须大于0");
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        String ending = suffix != null && suffix.length() < maxLength ? suffix : "";
        int end = maxLength - ending.length();
        if (Character.isSurrogatePair(value.charAt(end - 1), value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + ending;
    }

    /**
     * 将空白文本归为空值，其他文本去除首尾空白后限长。
     *
     * @param value 可空文本
     * @param maxLength 正长度上限
     * @return 已规范空白并限长的文本
     */
    public static @Nullable String trimToNullAndTruncate(@Nullable String value, int maxLength) {
        return trimToNullAndTruncate(value, maxLength, null);
    }

    /**
     * 空白文本归为空值，其他文本去除首尾空白后按指定后缀限长。
     *
     * @param value 可空文本
     * @param maxLength 包含后缀的 UTF-16 代码单元上限，必须为正
     * @param suffix 可选截断后缀
     * @return 已规范空白并限长的文本
     */
    public static @Nullable String trimToNullAndTruncate(@Nullable String value, int maxLength, @Nullable String suffix) {
        return truncate(StringUtils.hasText(value) ? value.trim() : null, maxLength, suffix);
    }

    /**
     * 读取 UTF-8 文本前缀，不关闭输入流。若字节上限落在字符中间，忽略末尾的残缺字符，
     * 已读字节不退回。其他非法字节按 UTF-8 解码规则替换。
     *
     * @param inputStream 可空输入流
     * @param maxBytes UTF-8 字节上限，必须为正，不能按字符数计算
     * @return 解码文本，空流返回空字符串，null 输入返回 null
     * @throws IOException 读取失败
     */
    public static @Nullable String readUtf8(@Nullable InputStream inputStream, int maxBytes) throws IOException {
        AssertUtils.isTrue(maxBytes > 0, "流读取字节上限必须大于0");
        if (inputStream == null) {
            return null;
        }
        byte[] bytes = inputStream.readNBytes(maxBytes);
        if (bytes.length < maxBytes) {
            return new String(bytes, StandardCharsets.UTF_8);
        }
        // 读满上限不代表流已结束。让解码器保留末尾不完整的字节，避免生成额外的替换字符。
        CharBuffer text = CharBuffer.allocate(bytes.length);
        StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE)
                .decode(ByteBuffer.wrap(bytes), text, false);
        return text.flip().toString();
    }
}
