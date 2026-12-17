package com.wind.mask.masker.text;

import com.wind.common.exception.AssertUtils;
import com.wind.mask.WindMasker;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.util.StringUtils;

import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 处理 JSON 字段、URL 查询串和表单键值对，保留原有空白和非敏感内容。
 * 默认按末尾凭据词段匹配，自定义键只匹配整键。每个实例复用预编译规则。
 *
 * @author wuxp
 * @since 2026-12-10
 */
@NullMarked
public final class KeyValueTextMasker implements WindMasker<String, String> {

    private static final String MASK = ASTERISK.mask("");

    private static final int CASE_INSENSITIVE = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;

    private static final Pattern KEY_BOUNDARY = Pattern.compile(
            "(?<=[\\p{Ll}\\p{N}])(?=\\p{Lu})|(?<=\\p{Lu})(?=\\p{Lu}\\p{Ll})|[_-]");

    // 只在分隔符或小写字母、数字到大写字母的边界接受前缀。边界判断区分大小写。
    private static final String PREFIX = "(?-i:[\\p{L}\\p{N}_-]*(?:[_-]|(?<=[\\p{Ll}\\p{N}])(?=\\p{Lu})))?";

    private static final CompiledKeyPatterns DEFAULT_PATTERNS = compile("key|signature|" + PREFIX
            + "(?:password|passwd|pwd|secret|token|credentials?|authorization|authentication|cookie"
            + "|(?:api|access|secret|private)[_-]?key)");

    /**
     * 使用通用凭据规则的共享实例。key、signature 仅按整键匹配。
     */
    public static final KeyValueTextMasker DEFAULT = new KeyValueTextMasker();

    private final CompiledKeyPatterns patterns;

    /**
     * 使用凭据键预设，支持 Sensitive 注解与 MaskerFactory 的无参实例化。
     */
    public KeyValueTextMasker() {
        this.patterns = DEFAULT_PATTERNS;
    }

    /**
     * 固定自定义普通键集合，替换凭据预设；特殊字符按字面匹配，不解释为正则表达式。
     * 输入集合按首次出现顺序去重并复制，调用方后续修改不改变本实例。
     *
     * @param sensitiveKeys 非空键集合，元素不得为空白或包含首尾空白
     */
    public KeyValueTextMasker(Collection<String> sensitiveKeys) {
        this.patterns = compile(keyExpression(sensitiveKeys));
    }

    /**
     * 按本实例规则匹配字段名，兼容驼峰、下划线和中划线词段，保留字段名原始空白。
     *
     * @param fieldName 可为空的字段名
     * @return 是否属于本实例的敏感键集合
     */
    public boolean matchesKey(@Nullable String fieldName) {
        return fieldName != null && patterns.sensitiveKey().matcher(fieldName).matches();
    }

    /**
     * 使用实例规则处理三类键值对；null、空串与纯空白输入原样返回。
     *
     * @param text 可为空的协议文本或截断片段
     * @return 脱敏文本，保留非敏感内容和原有空白
     */
    @Override
    public @Nullable String mask(@Nullable String text) {
        if (!StringUtils.hasText(text)) {
            return text;
        }
        String result = patterns.jsonStringField().matcher(text).replaceAll("$1" + MASK + "$2");
        result = patterns.jsonScalarField().matcher(result).replaceAll("$1\"" + MASK + "\"");
        return patterns.queryField().matcher(result).replaceAll("$1$2" + MASK);
    }

    private static String keyExpression(Collection<String> keys) {
        AssertUtils.notEmpty(keys, "敏感键集合不能为空");
        Set<String> normalized = new LinkedHashSet<>();
        for (String key : keys) {
            AssertUtils.hasText(key, "敏感键不能为空白");
            AssertUtils.isTrue(key.equals(key.strip()), "敏感键不能包含首尾空白");
            normalized.add(key);
        }
        StringJoiner alternatives = new StringJoiner("|");
        for (String key : normalized) {
            String[] words = KEY_BOUNDARY.split(key, -1);
            if (Arrays.stream(words).anyMatch(String::isEmpty)) {
                // 尾分隔符、前导分隔符或相邻分隔符形成空词段时，保留整键字面，不能丢字扩大匹配。
                alternatives.add(Pattern.quote(key));
            } else {
                alternatives.add(Arrays.stream(words).map(Pattern::quote).collect(Collectors.joining("[_-]?")));
            }
        }
        return alternatives.toString();
    }

    private static CompiledKeyPatterns compile(String expression) {
        Pattern keyPattern = Pattern.compile("^(?:" + expression + ")$", CASE_INSENSITIVE);
        // 占有式重复避免长片段回溯，末尾单独的反斜杠也属于未闭合的敏感字符串值。
        Pattern stringPattern = Pattern.compile("(\"(?:" + expression + ")\"\\s*:\\s*\")(?:\\\\.|[^\"\\\\])*+\\\\?(\"|\\z)", CASE_INSENSITIVE);
        Pattern scalarPattern = Pattern.compile("(\"(?:" + expression + ")\"\\s*:\\s*)"
                + "(?:-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?|true|false)(?=\\s*[,}\\]]|\\s*$)", CASE_INSENSITIVE);
        // 认证方案和凭据是同一项的值，也接受前一步已遮蔽的凭据。
        Pattern queryPattern = Pattern.compile("(^|[?&\\s])((?:" + expression + ")=)"
                + "(?:(?:Bearer|Basic)\\s+(?:[A-Za-z0-9._~+/=-]+|\\*{6})|[^&\\s]*)", CASE_INSENSITIVE);
        return new CompiledKeyPatterns(keyPattern, stringPattern, scalarPattern, queryPattern);
    }

    /**
     * 同一不可变键集合的预编译规则，不保存原始待脱敏文本。
     *
     * @param sensitiveKey 完整键名匹配
     * @param jsonStringField JSON 字符串及未闭合字符串片段
     * @param jsonScalarField JSON 数值或布尔值，排除 null
     * @param queryField URL 或表单键值对
     * @author wuxp
     * @since 2026-12-10
     */
    private record CompiledKeyPatterns(Pattern sensitiveKey, Pattern jsonStringField, Pattern jsonScalarField,
                                       Pattern queryField) {
    }
}
