package com.wind.logging.mdc;

import com.wind.common.exception.AssertUtils;
import com.wind.core.ReadonlyContextVariables;
import org.slf4j.helpers.ThreadLocalMapOfStacks;
import org.slf4j.spi.MDCAdapter;

import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * 将只读上下文与当前线程的 MDC 合并，不回写来源或管理来源的作用域。
 * 字段由本地值覆盖，删除或清空覆盖后重新显示源值，不区分业务键与 Trace 身份键。
 * 每次读取均解析稳定的来源引用，源访问和默认格式化异常原样传播。
 * <p>
 * 本地 Map 和栈均使用普通 ThreadLocal，不自动跨线程传播，也不随来源作用域退出而清除。
 * 普通 Map 与同名栈相互独立；调用方分别负责 clear 和 clearDequeByKey。
 */
public final class WindMDCAdapter implements MDCAdapter {

    private final ReadonlyContextVariables source;

    private final Function<Object, String> valueFormatter;

    private final ThreadLocal<Map<String, String>> localContext = ThreadLocal.withInitial(HashMap::new);

    private final ThreadLocalMapOfStacks stacks = new ThreadLocalMapOfStacks();

    /**
     * 绑定稳定的只读来源；每次读取由源解析当前上下文。
     *
     * @param source 只读变量源，不能为 null
     */
    public WindMDCAdapter(ReadonlyContextVariables source) {
        this(source, String::valueOf);
    }

    /**
     * 为合并后选中的值指定文本表示策略，get 与快照读取使用同一策略。
     * null 值保持 null，不交给策略；源访问和策略抛出的异常均原样传播。
     *
     * @param source         只读变量源，不能为 null
     * @param valueFormatter 非 null 值的文本表示策略，不能为 null
     */
    public WindMDCAdapter(ReadonlyContextVariables source, Function<Object, String> valueFormatter) {
        this.source = Objects.requireNonNull(source, "source must not null");
        this.valueFormatter = Objects.requireNonNull(valueFormatter, "valueFormatter must not null");
    }

    /**
     * 写入当前线程的覆盖值，不修改源；null 也作为一个明确的覆盖值保存。
     *
     * @param key   变量名，允许空字符串，不允许 null
     * @param value 本地值，可以为 null
     */
    @Override
    public void put(String key, String value) {
        AssertUtils.notNull(key, "key must not null");
        localContext.get().put(key, value);
    }

    /**
     * 读取合并后的字段，本地值优先。
     *
     * @param key 变量名，允许空字符串，不允许 null
     * @return 选中值的字符串表示；不存在或值为 null 时返回 null
     */
    @Override
    public String get(String key) {
        AssertUtils.notNull(key, "key must not null");
        Map<String, Object> variables = source.getContextVariables();
        Object value = variables.get(key);
        Map<String, String> local = localContext.get();
        if (local.containsKey(key)) {
            value = local.get(key);
        }
        return value == null ? null : valueFormatter.apply(value);
    }

    /**
     * 删除当前线程的覆盖值，使源中的普通字段重新可见，不影响源或同名栈。
     *
     * @param key 变量名，允许空字符串，不允许 null
     */
    @Override
    public void remove(String key) {
        AssertUtils.notNull(key, "key must not null");
        localContext.get().remove(key);
    }

    /**
     * 清除当前线程的普通 MDC 覆盖，保留来源与栈状态。
     */
    @Override
    public void clear() {
        localContext.remove();
    }

    /**
     * 返回独立的合并快照。先浅复制源并合并本地值，再格式化，避免被覆盖的源值触发格式化。
     * 不深复制业务对象；格式化期间对源或本地 Map 的修改不改变本次已选中的条目。
     *
     * @return 独立的字符串 Map；没有字段时返回空 Map，null 值仍为 null
     */
    @Override
    @SuppressWarnings("unchecked")
    public Map<String, String> getCopyOfContextMap() {
        Map<String, Object> snapshot = new HashMap<>(source.getContextVariables());
        snapshot.putAll(localContext.get());
        snapshot.replaceAll((key, value) -> value == null ? null : valueFormatter.apply(value));
        // 副本未向外暴露，成功转换后全部值均为 String 或 null，可安全收窄返回类型。
        return (Map<String, String>) (Map<?, ?>) snapshot;
    }

    /**
     * 先复制并验证输入，再替换当前线程的普通 MDC；不修改来源或栈。
     *
     * @param contextMap 本地字段；null 等价于清空，键必须为非 null 字符串
     */
    @Override
    public void setContextMap(Map<String, String> contextMap) {
        if (contextMap == null) {
            clear();
            return;
        }
        Map<?, ?> input = new HashMap<>(contextMap);
        Map<String, String> snapshot = new HashMap<>();
        for (Map.Entry<?, ?> entry : input.entrySet()) {
            Object key = entry.getKey();
            AssertUtils.isInstanceOf(String.class, key, "context key must be a non-null string");
            Object value = entry.getValue();
            if (value != null) {
                AssertUtils.isInstanceOf(String.class, value, "context value must be a string or null");
            }
            snapshot.put((String) key, (String) value);
        }
        localContext.set(snapshot);
    }

    @Override
    public void pushByKey(String key, String value) {
        stacks.pushByKey(key, value);
    }

    @Override
    public String popByKey(String key) {
        return stacks.popByKey(key);
    }

    @Override
    public Deque<String> getCopyOfDequeByKey(String key) {
        return stacks.getCopyOfDequeByKey(key);
    }

    @Override
    public void clearDequeByKey(String key) {
        stacks.clearDequeByKey(key);
    }

}
