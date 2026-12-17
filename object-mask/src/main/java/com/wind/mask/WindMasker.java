package com.wind.mask;

import com.wind.common.WindConstants;
import com.wind.common.exception.AssertUtils;
import com.wind.common.exception.BaseException;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 脱敏器
 *
 * @author wuxp
 * @date 2024-08-08 09:18
 **/
public interface WindMasker<T, R> {

    /**
     * 将对象强制以星号的方式打印
     */
    WindMasker<Object, String> ASTERISK = v -> v == null ? WindConstants.NULL : "******";

    WindMasker<Object, Object> NONE = v -> v;

    /**
     * 将一个 java 对象脱敏
     *
     * @param value 需要脱敏的值
     * @return 脱敏后的字符串
     */
    R mask(T value);

    /**
     * 在当前脱敏器之后执行后续转换，允许结果类型改变。
     * 输入或中间结果为 null 时立即返回 null，空串和空白仍交给各步骤处理。
     *
     * @param after 接收当前结果的后续脱敏器，不得为空
     * @param <V> 后续结果类型
     * @return 不改变当前实例的组合脱敏器
     * @throws BaseException after为空
     */
    @NullMarked
    default <V extends @Nullable Object> WindMasker<T, V> andThen(@Nullable WindMasker<? super R, ? extends V> after) {
        AssertUtils.notNull(after, "后续脱敏器不能为空");
        return value -> {
            if (value == null) {
                return null;
            }
            R result = mask(value);
            if (result == null) {
                return null;
            }
            return after.mask(result);
        };
    }

    /**
     * 按顺序组合输入输出同类型的步骤，固定步骤列表而不保留调用方数组。
     * null输入及任何步骤产生的null结果均立即返回null；空步骤原样返回输入。
     * 不解释具体数据类型，空串和空白也交给各步骤自行处理。
     *
     * @param maskers 有序步骤数组，数组及元素均不得为空
     * @param <T> 输入及各步骤结果类型
     * @return 步骤不可变的组合脱敏器
     * @throws BaseException 数组或其中元素为空
     */
    @SafeVarargs
    @NullMarked
    static <T extends @Nullable Object> WindMasker<T, T> chain(WindMasker<T, T> @Nullable ... maskers) {
        AssertUtils.notNull(maskers, "脱敏步骤数组不能为空");
        List<WindMasker<T, T>> copied = new ArrayList<>(maskers.length);
        for (WindMasker<T, T> masker : maskers) {
            AssertUtils.notNull(masker, "脱敏步骤不能为空");
            copied.add(masker);
        }
        List<WindMasker<T, T>> steps = List.copyOf(copied);
        return value -> {
            if (value == null) {
                return null;
            }
            T result = value;
            for (WindMasker<T, T> step : steps) {
                result = step.mask(result);
                if (result == null) {
                    return null;
                }
            }
            return result;
        };
    }
}
