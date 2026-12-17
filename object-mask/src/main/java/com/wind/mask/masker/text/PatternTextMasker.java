package com.wind.mask.masker.text;

import com.wind.common.exception.AssertUtils;
import com.wind.common.exception.BaseException;
import com.wind.mask.WindMasker;
import com.wind.mask.masker.StringRangMasker;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.util.StringUtils;

import java.util.Base64;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 单条正则特征文本脱敏器；正则预编译，匹配状态在每次调用内独立创建。
 * 不trim或截断文本；自定义回调与脱敏器由调用方保证线程安全且无副作用。
 *
 * @author wuxp
 * @since 2026-12-10
 */
@NullMarked
public final class PatternTextMasker implements WindMasker<String, String> {

    // Basic 后紧接另一个认证方案时，从后一个方案开始匹配，避免漏掉真正的凭据。
    private static final Pattern AUTH_PATTERN = Pattern.compile(
            "\\b(Bearer|BEARER|(?:Basic|BASIC)(?!\\s+(?:Bearer|BEARER|Basic|BASIC)\\s))"
                    + "(\\s+)([A-Za-z0-9._~+/-]++=*+)(?![A-Za-z0-9._~+/=-])");

    private static final Pattern PHONE_CN_PATTERN = Pattern.compile("(?<!\\d)1[3-9]\\d{9}(?!\\d)");

    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "(?i)(?<![A-Za-z0-9._%+-])[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}(?![A-Za-z0-9._%+-])");

    private final Pattern pattern;

    private final Function<MatchResult, String> replacer;

    private PatternTextMasker(Pattern pattern, Function<MatchResult, String> replacer) {
        this.pattern = pattern;
        this.replacer = replacer;
    }

    /**
     * 仅执行当前正则规则；null或空白输入原样返回。
     * 任一匹配的替换结果为null时，整次结果为null。
     *
     * @param text 可为空的输入文本
     * @return 脱敏后的文本或null
     */
    @Override
    public @Nullable String mask(@Nullable String text) {
        if (!StringUtils.hasText(text)) {
            return text;
        }
        return replaceMatches(pattern, text, replacer);
    }

    /**
     * 以匹配快照生成字面替换文本，回调结果中的美元符与反斜线不解释为正则替换语法。
     * 回调若返回null则整次结果为null，已处理的部分文本不会单独返回。
     *
     * @param pattern 已编译的匹配规则
     * @param replacer 稳定、线程安全的替换回调，可读取匹配分组
     * @return 单步文本脱敏器
     * @throws BaseException pattern或replacer为空
     */
    public static PatternTextMasker of(@Nullable Pattern pattern, @Nullable Function<MatchResult, String> replacer) {
        AssertUtils.notNull(pattern, "文本脱敏正则不能为空");
        AssertUtils.notNull(replacer, "文本脱敏替换回调不能为空");
        return new PatternTextMasker(pattern, replacer);
    }

    /**
     * 将每个完整匹配交给已有值脱敏器，结果按字面替换，不增加隐藏规则。
     *
     * @param pattern 已编译的匹配规则
     * @param valueMasker 处理完整匹配内容的脱敏器
     * @return 单步文本脱敏器
     * @throws BaseException pattern或valueMasker为空
     */
    public static PatternTextMasker of(@Nullable Pattern pattern, @Nullable WindMasker<String, String> valueMasker) {
        AssertUtils.notNull(pattern, "文本脱敏正则不能为空");
        AssertUtils.notNull(valueMasker, "文本脱敏值处理器不能为空");
        Function<MatchResult, String> replacer = match -> valueMasker.mask(match.group());
        return of(pattern, replacer);
    }

    /**
     * 识别自由文本中首字母大写或全大写的 Bearer、Basic 方案，保留方案名和间隔空白。
     * Basic 后的纯英文字母仅在解码出用户和密码分隔符时遮蔽。
     *
     * @return 认证凭据文本脱敏器
     */
    public static PatternTextMasker httpAuth() {
        Function<MatchResult, String> replacer = match -> {
            String scheme = match.group(1);
            if ("Basic".equalsIgnoreCase(scheme) && !isBasicCredential(match.group(3))) {
                return match.group();
            }
            return scheme + match.group(2) + ASTERISK.mask(match.group());
        };
        return of(AUTH_PATTERN, replacer);
    }

    private static boolean isBasicCredential(String token) {
        if (!token.chars().allMatch(Character::isLetter)) {
            return true;
        }
        if (token.length() % 4 != 0) {
            return false;
        }
        // 此处分支只含 ASCII 字母且长度是 4 的倍数，已满足 Base64 的解码条件。
        for (byte value : Base64.getDecoder().decode(token)) {
            if (value == ':') {
                return true;
            }
        }
        return false;
    }

    /**
     * 匹配非更长数字串内的中国大陆11位手机号，使用既有phone范围规则。
     *
     * @return 手机号文本脱敏器
     */
    public static PatternTextMasker phoneCn() {
        return of(PHONE_CN_PATTERN, StringRangMasker.phone());
    }

    /**
     * 匹配邮箱形式的文本片段，使用既有email范围规则。
     *
     * @return 邮箱文本脱敏器
     */
    public static PatternTextMasker email() {
        return of(EMAIL_PATTERN, StringRangMasker.email());
    }

    private static @Nullable String replaceMatches(Pattern pattern, String text, Function<MatchResult, String> replacer) {
        Matcher matcher = pattern.matcher(text);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String replacement = replacer.apply(matcher.toMatchResult());
            if (replacement == null) {
                return null;
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
        }
        return matcher.appendTail(result).toString();
    }
}
