package com.wind.mask;

import com.wind.common.exception.AssertUtils;
import com.wind.common.util.WindReflectUtils;
import com.wind.mask.annotation.Sensitive;
import com.wind.mask.masker.MaskerFactory;
import jakarta.validation.constraints.NotNull;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 脱敏规则组
 *
 * @param target 脱敏的目标类类型
 * @param rules  字段的脱敏规则
 * @author wuxp
 * @date 2024-03-11 13:30
 * @see MaskRule
 */

public record MaskRuleGroup(@NotNull Class<?> target, @NotNull Map<String, MaskRule> rules) {

    static final MaskRuleGroup EMPTY = new MaskRuleGroup(Object.class, Collections.emptyMap());

    public MaskRuleGroup(@NotNull Class<?> target, @NotNull Collection<MaskRule> maskRules) {
        this(target, new ConcurrentHashMap<>(maskRules.stream().collect(Collectors.toMap(MaskRule::name, Function.identity(), (v1, v2) -> v1))));
    }

    public MaskRuleGroup {
        AssertUtils.notNull(target, "argument target must not null");
        AssertUtils.notNull(rules, "argument rules must not null");
    }

    @NotNull
    public Set<MaskRule> getRules() {
        return Set.copyOf(rules.values());
    }

    @Nullable
    public MaskRule getRuleByField(Field field) {
        return rules.computeIfAbsent(field.getName(), name -> {
            Sensitive annotation = field.getAnnotation(Sensitive.class);
            if (annotation == null) {
                return null;
            }
            return fieldRule(field, annotation);
        });
    }

    private static MaskRule fieldRule(Field field, Sensitive annotation) {
        String[] names = annotation.names();
        var masker = annotation.masker();
        // 类级 names 选择字段，只有字段级 names 需要脱敏器支持字段值内部的键。
        AssertUtils.isTrue(names.length == 0 || masker == WindMasker.class || ObjectMasker.class.isAssignableFrom(masker),
                "字段 " + field.getDeclaringClass().getName() + "." + field.getName()
                        + " 的 @Sensitive.names 需要 ObjectMasker，当前为 " + masker.getName());
        return MaskRule.mark(field.getName(), MaskerFactory.getMasker(masker), names);
    }

    boolean isNotEmpty() {
        return !rules.isEmpty();
    }

    @Nullable
    public MaskRule matchesWithName(@Nullable String fieldName) {
        if (fieldName == null || rules.isEmpty()) {
            return null;
        }
        return rules.get(fieldName);
    }

    @Nullable
    public MaskRule matchesWithKey(@Nullable String key) {
        if (key == null || rules.isEmpty()) {
            return null;
        }
        return rules.values().stream()
                .filter(rule -> rule.matches(key))
                .findFirst()
                .orElse(null);
    }

    public void addRules(MaskRule... rules) {
        for (MaskRule rule : rules) {
            this.rules.put(rule.name(), rule);
        }
    }

    /**
     * 将 {@link Map} 类型字段的 {@link MaskRule} 转为 {@link  MaskRuleGroup}
     *
     * @param rule Map 类型字段的规则
     */
    public static MaskRuleGroup convertMapRules(MaskRule rule) {
        List<MaskRule> rules = rule.keys().stream()
                .map(key -> MaskRule.mark(key, rule.masker()))
                .toList();
        return new MaskRuleGroup(Map.class, rules);
    }


    public static GroupBuilder builder() {
        return new GroupBuilder(Collections.emptyList());
    }

    /**
     * {@link MaskRuleGroup} 建造器
     */
    public record GroupBuilder(List<MaskRuleGroup> groups) {

        public GroupBuilder(List<MaskRuleGroup> groups) {
            this.groups = new ArrayList<>(groups);
        }

        public RuleBuilder form(Class<?> target) {
            return new RuleBuilder(this, target);
        }
    }

    /**
     * {@link MaskRule} 建造器
     *
     * @see #ofMaskerType(String, Class, String...)
     */
    public static final class RuleBuilder {

        private final GroupBuilder builder;

        private final Class<?> clazz;

        private final List<MaskRule> fieldRules;

        public RuleBuilder(GroupBuilder builder, Class<?> clazz) {
            this.builder = builder;
            this.clazz = clazz;
            this.fieldRules = new ArrayList<>();
        }

        public RuleBuilder ofMaskerType(String name, Class<? extends WindMasker<?, ?>> maskerType, String... keys) {
            addRules(new String[]{name}, fieldName -> MaskRule.mark(fieldName, MaskerFactory.getMasker(maskerType), keys));
            return this;
        }

        /**
         * @param name   脱敏字段名称
         * @param masker 脱敏器类类型
         * @param keys   keys
         * @return RuleBuilder
         */
        public RuleBuilder of(String name, WindMasker<?, ?> masker, String... keys) {
            addRules(new String[]{name}, fieldName -> MaskRule.mark(fieldName, masker, keys));
            return this;
        }

        public RuleBuilder ofMaskerType(Class<? extends WindMasker<?, ?>> maskerType, String... names) {
            addRules(names, fieldName -> MaskRule.mark(fieldName, MaskerFactory.getMasker(maskerType)));
            return this;
        }

        /**
         * 使用自定义的 {@link WindMasker} 实现
         *
         * @param masker 脱敏器实例
         * @param names  需要脱敏的字段名称
         * @return RuleBuilder
         */
        public RuleBuilder of(WindMasker<?, ?> masker, String... names) {
            addRules(names, fieldName -> MaskRule.mark(fieldName, masker));
            return this;
        }

        /**
         * 标记 {@link Map} 类型的字段
         *
         * @param masker     脱敏器实例
         * @param fieldNames 需要脱敏的字段名称
         * @param keys       需要脱敏的 Map keys
         * @return RuleBuilder
         */
        public RuleBuilder markMapFieldKeys(ObjectMasker<?, ?> masker, Collection<String> fieldNames, String... keys) {
            addRules(fieldNames.toArray(new String[0]), fieldName -> MaskRule.mark(fieldName, masker, keys));
            return this;
        }

        public RuleBuilder markMapFieldKeys(ObjectMasker<?, ?> masker, String fieldName, String... keys) {
            markMapFieldKeys(masker, Collections.singletonList(fieldName), keys);
            return this;
        }

        public RuleBuilder next(Class<?> target) {
            builder.groups.add(createRuleGroup());
            return new GroupBuilder(builder.groups).form(target);
        }

        public List<MaskRuleGroup> build() {
            builder.groups.add(createRuleGroup());
            return Collections.unmodifiableList(builder.groups);
        }

        public MaskRuleGroup last() {
            builder.groups.add(createRuleGroup());
            return build().get(builder.groups.size() - 1);
        }

        private void addRules(String[] names, Function<String, MaskRule> rueFactory) {
            fieldRules.addAll(Arrays.stream(names).map(rueFactory).toList());
        }

        private MaskRuleGroup createRuleGroup() {
            fieldRules.addAll(parsesRules());
            return new MaskRuleGroup(clazz, fieldRules);
        }

        private List<MaskRule> parsesRules() {
            List<MaskRule> result = new ArrayList<>();
            Sensitive clazzAnnotation = clazz.getAnnotation(Sensitive.class);
            if (clazzAnnotation != null) {
                for (String name : clazzAnnotation.names()) {
                    result.add(MaskRule.mark(name, MaskerFactory.getMasker(clazzAnnotation.masker()), name));
                }
            }
            for (Field field : WindReflectUtils.findFields(clazz, Sensitive.class)) {
                Sensitive annotation = field.getAnnotation(Sensitive.class);
                result.add(fieldRule(field, annotation));
            }
            return result;
        }

    }
}
