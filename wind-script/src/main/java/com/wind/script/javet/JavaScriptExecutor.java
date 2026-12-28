package com.wind.script.javet;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONWriter;
import com.alibaba.fastjson2.util.TypeUtils;
import com.caoccao.javet.exceptions.JavetException;
import com.caoccao.javet.interop.V8Host;
import com.caoccao.javet.interop.V8Runtime;
import com.caoccao.javet.interop.V8Scope;
import com.caoccao.javet.interop.callback.JavetCallbackContext;
import com.caoccao.javet.values.V8Value;
import com.caoccao.javet.values.reference.V8ValueFunction;
import com.caoccao.javet.values.reference.V8ValueObject;
import com.caoccao.javet.values.reference.builtin.V8ValueBuiltInJson;
import com.wind.common.annotations.VisibleForTesting;
import com.wind.common.exception.AssertUtils;
import com.wind.common.exception.BaseException;
import com.wind.common.exception.DefaultExceptionCode;
import org.jspecify.annotations.Nullable;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.util.ReflectionUtils;
import org.springframework.util.StreamUtils;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 使用 V8 引擎执行宿主提供的可信 JavaScript 函数。
 * 请求数据通过 args 传入，不能拼入函数、polyfill 或脚本库。仅对需要调用 Java 的可信函数提供 invoker。
 * 参见：<a href="https://github.com/caoccao/Javet">Javet</a>
 *
 * @author wuxp
 * @date 2024-06-07 17:22
 **/
public final class JavaScriptExecutor {

    /**
     * js 异常中的错误前缀
     */
    private static final String JS_ERROR_PREFIX = "Error: ";

    /**
     * 需要执行的 js lib 代码
     */
    private static final List<String> JS_LIB_SCRIPTS = loadJsLibScripts();

    /**
     * 保存 esnext 语法特性的 polyfill js 代码
     */
    @VisibleForTesting
    static final AtomicReference<String> POLYFILL_JS = new AtomicReference<>();

    private JavaScriptExecutor() {
        throw new AssertionError();
    }

    /**
     * 执行可信函数。传入 invoker 时，函数可以调用该对象开放的 Java 方法。
     * 需要将返回值转换为具体对象时使用
     * {@link #executeFunctionUseClosure(String, ParameterizedTypeReference, Object...)}
     * {@link #executeFunctionUseClosure(String, Class, Object...)}
     *
     * @param functionCode 宿主提供的可信函数表达式
     * @param invoker      Java 方法调用器，传入 null 时不注册回调
     * @param args         作为数据传入的函数参数
     * @return js 方法执行结果 Map、List 、字符串、数字、布尔值
     */
    public static <T> T executeFunctionSupportJavaUseClosure(String functionCode, @Nullable JsExecJavaMethodInvoker invoker,
                                                            Object... args) {
        try {
            return executeJavaScript(functionCode, invoker, args);
        } catch (Exception e) {
            if (e instanceof JavetException exception) {
                // 转换 js 脚本执行异常的 message
                String message = e.getMessage();
                // 剪切掉错误消息的前缀
                message = message != null && message.startsWith(JS_ERROR_PREFIX) ? message.substring(JS_ERROR_PREFIX.length()) : message;
                throw new BaseException(DefaultExceptionCode.COMMON_ERROR, message, exception);
            }
            throw new BaseException(DefaultExceptionCode.COMMON_ERROR, "execute js error", e);
        }
    }

    private static <T> T executeJavaScript(String functionCode, @Nullable JsExecJavaMethodInvoker invoker, Object[] args) throws JavetException {
        try (V8Runtime v8 = V8Host.getV8Instance().createV8Runtime()) {
            executeScript(v8, POLYFILL_JS.get());
            for (String js : JS_LIB_SCRIPTS) {
                executeScript(v8, js);
            }
            registerJsExecJavaInvoker(v8, invoker);
            try (V8ValueFunction function = v8.getExecutor("(" + functionCode + ")").execute();
                 V8Scope scope = v8.getV8Scope();
                 V8Value result = function.call(v8.createV8ValueUndefined(), toArguments(v8, scope, args))) {
                return v8.toObject(result);
            }
        }
    }

    /**
     * 对象沿用原有 JSON 序列化规则。JSON.parse 只解析数据，不将参数交给脚本编译器。
     */
    private static V8Value[] toArguments(V8Runtime v8, V8Scope scope, Object[] args) throws JavetException {
        V8Value[] result = new V8Value[args.length];
        if (args.length == 0) {
            return result;
        }
        try (V8ValueBuiltInJson json = v8.getGlobalObject().getBuiltInJson()) {
            for (int i = 0; i < args.length; i++) {
                result[i] = switch (args[i]) {
                    case null -> scope.createV8ValueNull();
                    case String text -> scope.createV8ValueString(text);
                    case Character character -> scope.createV8ValueString(character.toString());
                    // JSON 无法表示 NaN 和无穷值，直接传递为 JavaScript Number。
                    case Double number -> scope.createV8ValueDouble(number);
                    case Float number when !Float.isFinite(number) -> scope.createV8ValueDouble(number);
                    default -> {
                        String serialized = JSON.toJSONString(args[i], JSONWriter.Feature.WriteNonStringKeyAsString);
                        yield scope.add(json.invoke("parse", serialized));
                    }
                };
            }
        }
        return result;
    }

    /**
     * 执行可信函数，不注册 Java 回调。
     *
     * @param functionCode 宿主提供的可信函数表达式
     * @param args         作为数据传入的函数参数
     * @return js 方法执行结果 Map、List 、字符串、数字、布尔值
     */
    public static <T> T executeFunctionUseClosure(String functionCode, Object... args) {
        return executeFunctionSupportJavaUseClosure(functionCode, null, args);
    }

    private static void executeScript(V8Runtime v8, String script) throws JavetException {
        if (StringUtils.hasText(script)) {
            v8.getExecutor(script).executeVoid();
        }
    }


    @Nullable
    public static <T> T executeFunctionUseClosure(String functionCode, ParameterizedTypeReference<T> type, Object... args) {
        return executeFunctionAndParseResult(functionCode, type.getType(), args);
    }

    @Nullable
    public static <T> T executeFunctionUseClosure(String functionCode, Class<T> clazz, Object... args) {
        return executeFunctionAndParseResult(functionCode, clazz, args);
    }

    @Nullable
    private static <T> T executeFunctionAndParseResult(String functionCode, Type type, Object... args) {
        Object result = executeFunctionUseClosure(functionCode, args);
        if (result == null) {
            // TypeUtils#cast 对于基本数据类型在 result 为 null 时会返回默认值，所以这里提前返回
            return null;
        }
        return TypeUtils.cast(result, type);
    }

    private static List<String> loadJsLibScripts() {
        ResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        try {
            Resource[] resources = resolver.getResources("classpath*:jslib/*.min.js");
            List<String> result = new ArrayList<>();
            for (Resource resource : resources) {
                // 由于文件打包后在 jar 中，使用流的方式读取
                try (InputStream inputStream = resource.getInputStream()) {
                    result.add(StreamUtils.copyToString(inputStream, StandardCharsets.UTF_8));
                }
            }
            return result;
        } catch (IOException e) {
            throw new BaseException(DefaultExceptionCode.COMMON_ERROR, "load js lib failure", e);
        }
    }

    private static void registerJsExecJavaInvoker(V8Runtime v8, @Nullable JsExecJavaMethodInvoker invoker) throws JavetException {
        if (invoker != null) {
            for (JsExecJavaMethodInvoker.JavaMethodDescriptor descriptor : invoker.getJavaMethodDescriptors()) {
                Method method = ReflectionUtils.findMethod(invoker.getClass(), descriptor.getJavaMethodName(), descriptor.getParameterTypes());
                AssertUtils.notNull(method, () -> "not found java invoker method: " + descriptor.getJavaMethodName());
                JavetCallbackContext context = new JavetCallbackContext(descriptor.getJavaMethodName(), invoker, method);
                try (V8ValueObject v8ValueObject = v8.createV8ValueObject()) {
                    v8ValueObject.bindFunction(context);
                    v8.getGlobalObject().set(invoker.getJsObjectName(), v8ValueObject);
                }
            }

        }
    }

    /**
     * 设置后续执行共用的可信 polyfill 脚本。
     */
    public static void configure(String polyfillJs) {
        POLYFILL_JS.set(polyfillJs);
    }
}
