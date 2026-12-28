package com.wind.script.spring;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.wind.common.WindConstants;
import com.wind.common.exception.AssertUtils;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.Expression;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.ParserContext;
import org.springframework.expression.common.TemplateParserContext;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 求值 SpEL 表达式或渲染模板。{@link #DEFAULT} 使用普通表达式语法，{@link #TEMPLATE} 使用花括号模板。
 * 仅缓存解析后的表达式，每次求值使用调用方当前提供的变量和上下文。
 *
 * @author wuxp
 * @docs https://docs.spring.io/spring-framework/reference/core/expressions.html
 * @date 2023-09-23 10:07
 **/
@Slf4j
public record SpringExpressionEvaluator(@Nullable ParserContext context) {

    private static final AtomicBoolean SECURITY_MODE = new AtomicBoolean(true);

    private static final ParserContext TEMPLATE_PARSER_CONTEXT = new TemplateParserContext(WindConstants.DELIM_START, WindConstants.DELIM_END);

    private static final ExpressionParser PARSER = new SpelExpressionParser();

    /**
     * 缓存键包含原文和模板分隔符，普通表达式没有分隔符。值为解析后的表达式，不含求值结果。
     * 所有解析模式共享容量上限，条目自写入起一天后过期。
     */
    private static final Cache<@NonNull ExpressionKey, Expression> EXPRESSION_CACHE = Caffeine.newBuilder()
            .expireAfterWrite(1, TimeUnit.DAYS)
            .initialCapacity(200)
            .maximumSize(2000)
            .build();

    public static final SpringExpressionEvaluator DEFAULT = new SpringExpressionEvaluator(null);

    /**
     * 解析包含 "{#xxx}" 格式的字符串
     *
     * @see <a href="https://docs.spring.io/spring-framework/reference/core/expressions/language-ref/templating.html">templating</a>
     */
    public static final SpringExpressionEvaluator TEMPLATE = new SpringExpressionEvaluator(TEMPLATE_PARSER_CONTEXT);

    /**
     * @param expression spring 表达式
     * @return 执行结果
     */
    @SuppressWarnings("unchecked")
    @Nullable
    public <T> T eval(String expression) {
        return (T) eval(expression, createEvaluationContext(Collections.emptyMap()), Object.class);
    }

    /**
     * @param expression        spring 表达式
     * @param evaluationContext 执行上下文
     * @return 执行结果
     */
    @SuppressWarnings("unchecked")
    @Nullable
    public <T> T eval(String expression, EvaluationContext evaluationContext) {
        return (T) eval(expression, wrapperSecurityContext(evaluationContext), Object.class);
    }

    /**
     * 执行 spring expression 表达式
     *
     * @param expression        spring 表达式
     * @param evaluationContext 执行上下文
     * @param desiredResultType 返回值类型
     * @return 执行结果
     */
    @Nullable
    public <T> T eval(String expression, EvaluationContext evaluationContext, Class<T> desiredResultType) {
        return parseExpression(expression).getValue(wrapperSecurityContext(evaluationContext), desiredResultType);
    }

    /**
     * @param expression spring 表达式
     * @param variables  执行上下文变量
     * @return 执行结果
     */
    @Nullable
    @SuppressWarnings("unchecked")
    public <T> T eval(String expression, Map<String, Object> variables) {
        return (T) eval(expression, variables, Object.class);
    }

    /**
     * 执行 spring expression 表达式
     *
     * @param expression        spring 表达式
     * @param variables         执行上下文变量
     * @param desiredResultType 返回值类型
     * @return 执行结果
     */
    @Nullable
    public <T> T eval(String expression, Map<String, Object> variables, Class<T> desiredResultType) {
        return eval(expression, createEvaluationContext(variables), desiredResultType);
    }

    private Expression parseExpression(String expression) {
        AssertUtils.hasText(expression, "argument expression must not empty");
        if (context == null || !context.isTemplate()) {
            ExpressionKey key = new ExpressionKey(expression, null, null);
            return EXPRESSION_CACHE.get(key, k -> PARSER.parseExpression(k.expression()));
        }
        // 按本次分隔符快照解析，缓存不持有调用方的 ParserContext。
        String prefix = context.getExpressionPrefix();
        String suffix = context.getExpressionSuffix();
        ExpressionKey key = new ExpressionKey(expression, prefix, suffix);
        return EXPRESSION_CACHE.get(key, k -> PARSER.parseExpression(k.expression(), new TemplateParserContext(prefix, suffix)));
    }

    private record ExpressionKey(String expression, @Nullable String prefix, @Nullable String suffix) {
    }

    @NonNull
    private static EvaluationContext createEvaluationContext(Map<String, Object> variables) {
        StandardEvaluationContext result = new StandardEvaluationContext();
        variables.forEach(result::setVariable);
        return wrapperSecurityContext(result);
    }

    private static EvaluationContext wrapperSecurityContext(EvaluationContext context) {
        if (SECURITY_MODE.get()) {
            context.getMethodResolvers().clear();
            context.getMethodResolvers().add(new WindSecurityReflectiveMethodResolver());
        }
        return context;
    }

    /**
     * 开启安全模式
     *
     * @param enable 是否启用
     */
    public static void setSecurityMode(boolean enable) {
        SECURITY_MODE.set(enable);
    }
}
