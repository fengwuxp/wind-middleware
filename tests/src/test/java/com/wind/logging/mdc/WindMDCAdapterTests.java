package com.wind.logging.mdc;

import com.wind.common.exception.BaseException;
import com.wind.core.ReadonlyContextVariables;
import com.wind.core.WritableContextVariables;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * 只读来源提供底值，普通写入和栈仅属于适配器当前线程；不改变来源生命周期。
 */
class WindMDCAdapterTests {

    @Test
    void testConstructorsAcceptAReadonlySource() {
        ReadonlyContextVariables source = ReadonlyContextVariables.of(Map.of("field", "source"));
        WindMDCAdapter adapter = new WindMDCAdapter(source);
        adapter.put("field", "local");

        Assertions.assertEquals("local", adapter.get("field"));
        Assertions.assertEquals("source", source.getContextVariables().get("field"));
        Function<Object, String> formatter = value -> "formatted-" + value;
        WindMDCAdapter custom = new WindMDCAdapter(source, formatter);
        Assertions.assertEquals("formatted-source", custom.get("field"));
    }

    @Test
    void testLocalWritesOverrideSourceWithoutChangingIt() {
        WritableContextVariables source = WritableContextVariables.of(Map.of("count", 42L, "sourceOnly", "kept"));
        WindMDCAdapter adapter = new WindMDCAdapter(source);

        adapter.put("count", "43");
        adapter.put("localOnly", "local");

        Assertions.assertEquals("43", adapter.get("count"));
        Assertions.assertEquals(Map.of("count", "43", "sourceOnly", "kept", "localOnly", "local"), adapter.getCopyOfContextMap());
        Assertions.assertEquals(Map.of("count", 42L, "sourceOnly", "kept"), source.getContextVariables());
        source.putVariable("count", 44L);
        Assertions.assertEquals("43", adapter.get("count"));
        adapter.remove("count");
        Assertions.assertEquals("44", adapter.get("count"));
        adapter.clear();
        Assertions.assertEquals(Map.of("count", "44", "sourceOnly", "kept"), adapter.getCopyOfContextMap());
    }

    @Test
    void testTwoAdaptersHaveIndependentLocalMapsAndStacks() {
        WritableContextVariables source = WritableContextVariables.of(Map.of("request", "source"));
        WindMDCAdapter first = new WindMDCAdapter(source);
        WindMDCAdapter second = new WindMDCAdapter(source);
        first.put("request", "first");
        first.pushByKey("steps", "first-step");
        second.put("request", "second");

        Assertions.assertEquals("first", first.get("request"));
        Assertions.assertEquals("second", second.get("request"));
        Assertions.assertNull(second.getCopyOfDequeByKey("steps"));
        Assertions.assertEquals(Map.of("request", "source"), source.getContextVariables());
    }

    @Test
    void testEachReadResolvesCurrentSourceRatherThanCachingOneScope() {
        AtomicReference<Map<String, Object>> current = new AtomicReference<>(Map.of("source", "first"));
        WindMDCAdapter adapter = new WindMDCAdapter(source(current));
        adapter.put("local", "retained-on-thread");
        Assertions.assertEquals("first", adapter.get("source"));

        current.set(Map.of("source", "second"));

        Assertions.assertEquals("second", adapter.get("source"));
        Assertions.assertEquals(Map.of("source", "second", "local", "retained-on-thread"), adapter.getCopyOfContextMap());
        adapter.clear();
        Assertions.assertEquals(Map.of("source", "second"), adapter.getCopyOfContextMap());
    }

    @Test
    void testAllNamesUseLocalOverridesWithoutChangingSource() {
        Map<String, Object> values = new HashMap<>();
        values.put("__traceId__", "source-trace");
        values.put("__spanId__", "source-span");
        values.put("__parentSpanId__", null);
        values.put("traceId", "ordinary-source");
        WritableContextVariables source = WritableContextVariables.of(values);
        WindMDCAdapter adapter = new WindMDCAdapter(source);
        Map<String, String> local = Map.of("__traceId__", "local-trace", "__spanId__", "local-span",
                "__parentSpanId__", "local-parent", "traceId", "ordinary-local");

        local.forEach(adapter::put);

        local.forEach((key, value) -> Assertions.assertEquals(value, adapter.get(key)));
        Assertions.assertEquals(local, adapter.getCopyOfContextMap());
        Assertions.assertEquals(values, source.getContextVariables());
        adapter.remove("__traceId__");
        Assertions.assertEquals("source-trace", adapter.get("__traceId__"));
        Assertions.assertEquals("source-trace", adapter.getCopyOfContextMap().get("__traceId__"));
        adapter.clear();
        Assertions.assertEquals(values, adapter.getCopyOfContextMap());
        Assertions.assertEquals(values, source.getContextVariables());
        Assertions.assertNull(adapter.get("__parentSpanId__"));
        Assertions.assertTrue(adapter.getCopyOfContextMap().containsKey("__parentSpanId__"));
    }

    @Test
    void testEmptyKeyAndNullLocalValueAreSupported() {
        WritableContextVariables source = WritableContextVariables.of(Map.of("nullable", "source"));
        WindMDCAdapter adapter = new WindMDCAdapter(source);
        adapter.put("", "empty-key");
        adapter.put("nullable", null);

        Assertions.assertEquals("empty-key", adapter.get(""));
        Assertions.assertNull(adapter.get("nullable"));
        Assertions.assertTrue(adapter.getCopyOfContextMap().containsKey("nullable"));
        Assertions.assertNull(adapter.getCopyOfContextMap().get("nullable"));
        adapter.remove("nullable");
        Assertions.assertEquals("source", adapter.get("nullable"));
        Assertions.assertEquals(Map.of("nullable", "source"), source.getContextVariables());
    }

    @Test
    void testNullOrdinaryKeysAreRejectedWithoutChangingLocalOrSource() {
        WritableContextVariables source = WritableContextVariables.of(Map.of("source", "kept"));
        WindMDCAdapter adapter = new WindMDCAdapter(source);
        adapter.put("local", "kept");

        Assertions.assertThrows(BaseException.class, () -> adapter.put(null, "invalid"));
        Assertions.assertThrows(BaseException.class, () -> adapter.get(null));
        Assertions.assertThrows(BaseException.class, () -> adapter.remove(null));
        Assertions.assertEquals(Map.of("source", "kept", "local", "kept"), adapter.getCopyOfContextMap());
        Assertions.assertEquals(Map.of("source", "kept"), source.getContextVariables());
    }

    @Test
    void testSetContextMapCopiesInputAndReplacesOnlyLocalValues() {
        WritableContextVariables source = WritableContextVariables.of(Map.of("source", "kept", "shared", "source"));
        WindMDCAdapter adapter = new WindMDCAdapter(source);
        adapter.put("oldLocal", "remove-me");
        adapter.pushByKey("steps", "retained");
        Map<String, String> input = new HashMap<>();
        input.put("shared", "local");
        input.put("nullable", null);

        adapter.setContextMap(input);
        input.put("shared", "changed-input");

        Assertions.assertEquals("local", adapter.get("shared"));
        Assertions.assertNull(adapter.get("oldLocal"));
        Assertions.assertTrue(adapter.getCopyOfContextMap().containsKey("nullable"));
        Assertions.assertEquals(Map.of("source", "kept", "shared", "source"), source.getContextVariables());
        adapter.setContextMap(null);
        Assertions.assertEquals(Map.of("source", "kept", "shared", "source"), adapter.getCopyOfContextMap());
        Assertions.assertEquals("retained", adapter.popByKey("steps"));
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void testInvalidContextMapDoesNotReplaceExistingLocalValues() {
        WindMDCAdapter adapter = new WindMDCAdapter(WritableContextVariables.of());
        adapter.put("keep", "local");
        Map invalidKey = new HashMap();
        invalidKey.put(null, "invalid");
        Map invalidValue = Map.of("bad", 42);

        Assertions.assertThrows(BaseException.class, () -> adapter.setContextMap(invalidKey));
        Assertions.assertThrows(BaseException.class, () -> adapter.setContextMap(invalidValue));
        Assertions.assertEquals(Map.of("keep", "local"), adapter.getCopyOfContextMap());
    }

    @Test
    void testSnapshotDoesNotChangeSourceObjectsOrLocalValues() {
        StringBuilder value = new StringBuilder("before");
        WritableContextVariables source = WritableContextVariables.of(Map.of("object", value));
        WindMDCAdapter adapter = new WindMDCAdapter(source);
        adapter.put("local", "before");

        Map<String, String> snapshot = adapter.getCopyOfContextMap();
        value.append("-after");
        adapter.put("local", "after");

        Assertions.assertEquals(Map.of("object", "before", "local", "before"), snapshot);
        snapshot.put("local", "snapshot-only");
        Assertions.assertEquals("after", adapter.get("local"));
        Assertions.assertSame(value, source.getContextVariables().get("object"));
        Assertions.assertEquals("before-after", adapter.get("object"));
    }

    @Test
    void testSnapshotKeepsEntriesStableWhenFormattingChangesSourceAndLocal() {
        Map<String, Object> values = new LinkedHashMap<>();
        AtomicReference<WindMDCAdapter> reference = new AtomicReference<>();
        values.put("first", new Object() {
            @Override
            public String toString() {
                values.put("added", "during-format");
                values.put("second", "changed-during-format");
                reference.get().put("local", "changed-during-format");
                return "first-value";
            }
        });
        values.put("second", "original-second");
        WindMDCAdapter adapter = new WindMDCAdapter(source(new AtomicReference<>(values)));
        reference.set(adapter);
        adapter.put("local", "original-local");

        Map<String, String> snapshot = adapter.getCopyOfContextMap();

        Assertions.assertEquals(Map.of("first", "first-value", "second", "original-second", "local", "original-local"), snapshot);
        Assertions.assertEquals("during-format", values.get("added"));
        Assertions.assertEquals("changed-during-format", adapter.get("local"));
    }

    @Test
    void testLocalOverrideIsSelectedBeforeFormattingBadSourceValue() {
        IllegalStateException failure = new IllegalStateException("源值格式化失败");
        Object broken = new Object() {
            @Override
            public String toString() {
                throw failure;
            }
        };
        WritableContextVariables source = WritableContextVariables.of(Map.of("value", broken));
        WindMDCAdapter adapter = new WindMDCAdapter(source);
        adapter.put("value", "local");

        Assertions.assertEquals("local", adapter.get("value"));
        Assertions.assertEquals(Map.of("value", "local"), adapter.getCopyOfContextMap());
        Assertions.assertSame(broken, source.getContextVariables().get("value"));
        adapter.remove("value");
        Assertions.assertSame(failure, Assertions.assertThrows(IllegalStateException.class, () -> adapter.get("value")));
        Assertions.assertSame(failure, Assertions.assertThrows(IllegalStateException.class, adapter::getCopyOfContextMap));
    }

    @Test
    void testCustomFormatterAppliesToWinningValuesOnlyAndSkipsNull() {
        WritableContextVariables source = WritableContextVariables.of(Map.of("value", 42));
        AtomicInteger calls = new AtomicInteger();
        WindMDCAdapter adapter = new WindMDCAdapter(source, value -> {
            calls.incrementAndGet();
            return "formatted-" + value;
        });
        adapter.put("value", "local");
        adapter.put("nullable", null);
        adapter.pushByKey("steps", "not-formatted");

        Assertions.assertEquals("formatted-local", adapter.get("value"));
        Assertions.assertNull(adapter.get("nullable"));
        Map<String, String> snapshot = adapter.getCopyOfContextMap();
        Assertions.assertEquals("formatted-local", snapshot.get("value"));
        Assertions.assertTrue(snapshot.containsKey("nullable"));
        Assertions.assertNull(snapshot.get("nullable"));
        Assertions.assertEquals(2, calls.get());
        Assertions.assertEquals(Map.of("value", 42), source.getContextVariables());
    }

    @Test
    void testCustomFormatterFailurePropagatesUnchanged() {
        IllegalArgumentException failure = new IllegalArgumentException("调用方格式化策略失败");
        WindMDCAdapter adapter = new WindMDCAdapter(WritableContextVariables.of(Map.of("value", 42)), ignored -> {
            throw failure;
        });

        Assertions.assertSame(failure, Assertions.assertThrows(IllegalArgumentException.class, () -> adapter.get("value")));
        Assertions.assertSame(failure, Assertions.assertThrows(IllegalArgumentException.class, adapter::getCopyOfContextMap));
    }

    @Test
    void testReadsPropagateSourceFailureEvenWhenLocalContainsTheKey() {
        IllegalStateException failure = new IllegalStateException("没有当前作用域");
        ReadonlyContextVariables source = () -> {
            throw failure;
        };
        AtomicInteger formatted = new AtomicInteger();
        WindMDCAdapter adapter = new WindMDCAdapter(source, value -> {
            formatted.incrementAndGet();
            return String.valueOf(value);
        });
        Assertions.assertDoesNotThrow(() -> {
            adapter.put("field", "local");
            adapter.remove("field");
            adapter.setContextMap(Map.of("field", "replacement"));
            adapter.clear();
            adapter.put("field", "local");
            adapter.pushByKey("steps", "step");
            Assertions.assertEquals("step", adapter.popByKey("steps"));
            adapter.clearDequeByKey("steps");
        });

        Assertions.assertSame(failure, Assertions.assertThrows(IllegalStateException.class, () -> adapter.get("field")));
        Assertions.assertSame(failure, Assertions.assertThrows(IllegalStateException.class, adapter::getCopyOfContextMap));
        Assertions.assertEquals(0, formatted.get());
    }

    @Test
    void testDequeOperationsNeverAddStateToSourceAndKeepOrdinaryMapIndependent() {
        WritableContextVariables source = WritableContextVariables.of(Map.of("same", "source"));
        WindMDCAdapter adapter = new WindMDCAdapter(source);
        adapter.put("same", "local");
        adapter.pushByKey("same", "bottom");
        adapter.pushByKey("same", "top");
        Deque<String> copy = adapter.getCopyOfDequeByKey("same");
        copy.pop();
        copy.push("copy-only");

        Assertions.assertEquals("top", adapter.popByKey("same"));
        adapter.clear();
        Assertions.assertEquals("source", adapter.get("same"));
        Assertions.assertEquals("bottom", adapter.popByKey("same"));
        Assertions.assertThrows(NoSuchElementException.class, () -> adapter.popByKey("same"));
        adapter.pushByKey("same", "again");
        adapter.clearDequeByKey("same");
        Assertions.assertTrue(adapter.getCopyOfDequeByKey("same").isEmpty());
        Assertions.assertEquals(Map.of("same", "source"), source.getContextVariables());
    }

    @Test
    void testMissingNullAndEmptyDequeBehaviorMatchesSlf4j() {
        WindMDCAdapter adapter = new WindMDCAdapter(WritableContextVariables.of());
        Assertions.assertNull(adapter.popByKey("missing"));
        Assertions.assertNull(adapter.getCopyOfDequeByKey("missing"));
        adapter.clearDequeByKey("missing");
        adapter.pushByKey(null, "ignored");
        Assertions.assertNull(adapter.popByKey(null));
        Assertions.assertNull(adapter.getCopyOfDequeByKey(null));
        adapter.clearDequeByKey(null);
        Assertions.assertThrows(NullPointerException.class, () -> adapter.pushByKey("valid", null));
        Assertions.assertNull(adapter.getCopyOfDequeByKey("valid"));
        adapter.pushByKey("", "empty-key");
        Assertions.assertEquals("empty-key", adapter.popByKey(""));
        Assertions.assertTrue(adapter.getCopyOfDequeByKey("").isEmpty());
    }

    @Test
    void testFormerInternalStackNameIsAnOrdinaryVariable() {
        String key = WindMDCAdapter.class.getName() + ".deques";
        WritableContextVariables source = WritableContextVariables.of(Map.of(key, "source-value"));
        WindMDCAdapter adapter = new WindMDCAdapter(source);
        adapter.put(key, "local-value");
        adapter.pushByKey("steps", "unrelated-stack");

        Assertions.assertEquals("local-value", adapter.get(key));
        Assertions.assertEquals(Map.of(key, "local-value"), adapter.getCopyOfContextMap());
        adapter.remove(key);
        Assertions.assertEquals("source-value", adapter.get(key));
        Assertions.assertEquals(Map.of(key, "source-value"), source.getContextVariables());
    }

    @Test
    void testPlatformAndVirtualChildrenDoNotInheritLocalMapsOrStacks() throws Exception {
        WritableContextVariables source = WritableContextVariables.of(Map.of("shared", "source"));
        WindMDCAdapter adapter = new WindMDCAdapter(source);
        adapter.put("parentOnly", "parent");
        adapter.pushByKey("steps", "parent-step");

        for (boolean virtual : List.of(false, true)) {
            try (ExecutorService executor = virtual ? Executors.newVirtualThreadPerTaskExecutor() : Executors.newSingleThreadExecutor()) {
                executor.submit(() -> {
                    Assertions.assertEquals(virtual, Thread.currentThread().isVirtual());
                    Assertions.assertEquals(Map.of("shared", "source"), adapter.getCopyOfContextMap());
                    Assertions.assertNull(adapter.getCopyOfDequeByKey("steps"));
                    adapter.put("childOnly", "child");
                    adapter.pushByKey("steps", "child-step");
                    adapter.clear();
                    adapter.clearDequeByKey("steps");
                    Assertions.assertEquals(Map.of("shared", "source"), adapter.getCopyOfContextMap());
                }).get(5, TimeUnit.SECONDS);
            }
        }
        Assertions.assertEquals(Map.of("shared", "source", "parentOnly", "parent"), adapter.getCopyOfContextMap());
        Assertions.assertEquals(List.of("parent-step"), new ArrayList<>(adapter.getCopyOfDequeByKey("steps")));
        Assertions.assertEquals(Map.of("shared", "source"), source.getContextVariables());
    }

    private static ReadonlyContextVariables source(AtomicReference<Map<String, Object>> current) {
        return () -> Collections.unmodifiableMap(current.get());
    }
}
