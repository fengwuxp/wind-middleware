package com.wind.logging.logback.mask;

import ch.qos.logback.classic.pattern.ClassicConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;
import com.wind.mask.MaskRuleRegistry;
import com.wind.mask.ObjectMaskPrinter;
import org.slf4j.helpers.MessageFormatter;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 按对象规则转换消息参数，保留未命中参数的原格式化结果。
 * 用于已配置本转换器的消息 pattern；已注册对象可直接传入，或放在数组、集合及 Map 值中。
 * 不处理 Map 键、任意字符串、MDC 或异常堆栈；读取的是转换执行时的参数，不提供调用时深快照。
 *
 * @author wuxp
 * @date 2024-08-07 15:47
 **/
public class MaskingMessageConverter extends ClassicConverter {

    public static final MaskRuleRegistry LOG_MASK_RULE_REGISTRY = new MaskRuleRegistry();

    private static final ObjectMaskPrinter MASKER = new ObjectMaskPrinter(LOG_MASK_RULE_REGISTRY);

    @Override
    public String convert(ILoggingEvent event) {
        Object[] argumentArray = event.getArgumentArray();
        if (argumentArray == null || argumentArray.length == 0) {
            return event.getFormattedMessage();
        }
        try {
            Object[] args = argumentArray.clone();
            boolean changed = false;
            for (int i = 0; i < args.length; i++) {
                if (requiresMask(args[i], Collections.newSetFromMap(new IdentityHashMap<>()))) {
                    Object printable = prepareContainer(args[i], new IdentityHashMap<>());
                    args[i] = MASKER.mask(printable);
                    changed = true;
                }
            }
            if (!changed) {
                return event.getFormattedMessage();
            }
            if (event.getThrowableProxy() != null) {
                // Logback 已抽取 cause，余下的 Throwable 仍可能是消息占位参数。
                return MessageFormatter.arrayFormat(event.getMessage(), args, null).getMessage();
            }
            return MessageFormatter.arrayFormat(event.getMessage(), args).getMessage();
        } catch (Throwable throwable) {
            // 保留现有失败回退；严格失败策略与异步快照不由本转换器隐式引入。
            return event.getFormattedMessage();
        }
    }

    private boolean requiresMask(Object value, Set<Object> visited) {
        if (value == null || value instanceof Throwable) {
            return false;
        }
        if (value instanceof Map<?, ?> values) {
            if (LOG_MASK_RULE_REGISTRY.requireMask(Map.class)) {
                return true;
            }
            if (!visited.add(value)) {
                return false;
            }
            for (Object element : values.values()) {
                if (requiresMask(element, visited)) {
                    return true;
                }
            }
            return false;
        }
        if (value instanceof Object[] values) {
            if (LOG_MASK_RULE_REGISTRY.requireMask(value.getClass().getComponentType())) {
                return true;
            }
            if (!visited.add(value)) {
                return false;
            }
            for (Object element : values) {
                if (requiresMask(element, visited)) {
                    return true;
                }
            }
            return false;
        }
        if (value instanceof Collection<?> values) {
            if (!visited.add(value)) {
                return false;
            }
            for (Object element : values) {
                if (requiresMask(element, visited)) {
                    return true;
                }
            }
            return false;
        }
        return requiresObjectMask(value.getClass());
    }

    private Object prepareContainer(Object value, Map<Object, Object> prepared) {
        if (value == null) {
            return null;
        }
        if (prepared.containsKey(value)) {
            return prepared.get(value);
        }
        if (value instanceof Object[] values) {
            if (ObjectMaskPrinter.isOverPrintSize(values.length)) {
                return value;
            }
            if (LOG_MASK_RULE_REGISTRY.requireMask(value.getClass().getComponentType())) {
                return value;
            }
            Object[] copy = new Object[values.length];
            prepared.put(value, copy);
            boolean changed = false;
            for (int i = 0; i < values.length; i++) {
                copy[i] = prepareContainer(values[i], prepared);
                changed |= copy[i] != values[i];
            }
            Object result = changed ? copy : value;
            prepared.put(value, result);
            return result;
        }
        if (value instanceof Collection<?> values) {
            if (ObjectMaskPrinter.isOverPrintSize(values.size())) {
                return value;
            }
            List<Object> copy = new ArrayList<>(values.size());
            prepared.put(value, copy);
            boolean changed = false;
            for (Object element : values) {
                Object printable = prepareContainer(element, prepared);
                copy.add(printable);
                changed |= printable != element;
            }
            Object result = changed ? copy : value;
            prepared.put(value, result);
            return result;
        }
        if (value instanceof Map<?, ?> values) {
            if (ObjectMaskPrinter.isOverPrintSize(values.size())) {
                return value;
            }
            if (LOG_MASK_RULE_REGISTRY.requireMask(Map.class)) {
                // 打印器按 Map.class 匹配键规则，具体 Map 类型不形成额外规则层。
                return value;
            }
            Map<Object, Object> copy = new LinkedHashMap<>();
            prepared.put(value, copy);
            boolean changed = false;
            for (Map.Entry<?, ?> entry : values.entrySet()) {
                Object element = entry.getValue();
                Object printable = prepareContainer(element, prepared);
                copy.put(entry.getKey(), printable);
                changed |= printable != element;
            }
            Object result = changed ? copy : value;
            prepared.put(value, result);
            return result;
        }
        Class<?> type = value.getClass();
        if ((type.isArray() && type.getComponentType().isPrimitive()) || requiresObjectMask(type)) {
            return value;
        }
        // 无规则对象保持自己的文本表达，避免混合容器触发额外字段反射。
        return MessageFormatter.arrayFormat("{}", new Object[]{value}, null).getMessage();
    }

    private boolean requiresObjectMask(Class<?> type) {
        if (LOG_MASK_RULE_REGISTRY.requireMask(type)) {
            return true;
        }
        // 打印器按字段声明类取规则，子类不能丢失已注册的父类字段规则。
        for (Class<?> parent = type.getSuperclass(); parent != null; parent = parent.getSuperclass()) {
            if (LOG_MASK_RULE_REGISTRY.hasRule(parent)) {
                return true;
            }
        }
        return false;
    }
}
