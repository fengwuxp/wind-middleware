package com.wind.server.logging;

import ch.qos.logback.classic.util.LogbackMDCAdapter;
import ch.qos.logback.core.Context;
import ch.qos.logback.core.status.StatusManager;
import ch.qos.logback.core.status.WarnStatus;
import ch.qos.logback.core.util.ReentryGuard;
import ch.qos.logback.core.util.ReentryGuardFactory;
import ch.qos.logback.core.util.SimpleTimeBasedGuard;
import com.wind.common.WindConstants;
import com.wind.trace.WindTraceContext;
import com.wind.trace.WindTracer;
import org.slf4j.spi.MDCAdapter;

import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 通过 Logback 的事件读取点合并只读 Trace 与原生 MDC，本地普通字段优先，身份以当前 Trace 为准。
 * 标准 MDC 方法全部委托原适配器；只有 getPropertyMap 为日志事件生成合并快照。
 * 必须覆写此 Logback 专用方法，LoggingEvent 对 LogbackMDCAdapter 不调用 getCopyOfContextMap。
 * 单字段格式化失败使用占位并报告限频状态；重入只读取原生字段和 Trace 身份。
 */
final class WindTraceLogbackMdcAdapter extends LogbackMDCAdapter {

    private static final String UNAVAILABLE_VALUE = "[MDC_VALUE_UNAVAILABLE]";

    private final MDCAdapter delegate;

    private final WindTracer tracer;

    // 只标识当前线程是否正在生成事件快照，不保存业务变量或上下文。
    private final ReentryGuard snapshotGuard = ReentryGuardFactory.makeGuard(ReentryGuardFactory.GuardType.THREAD_LOCAL);

    private final SimpleTimeBasedGuard formattingStatusGuard = new SimpleTimeBasedGuard();

    private final StatusManager statusManager;

    WindTraceLogbackMdcAdapter(Context context, MDCAdapter delegate, WindTracer tracer) {
        this.delegate = delegate;
        this.tracer = tracer;
        this.statusManager = context.getStatusManager();
    }

    @Override
    public Map<String, String> getPropertyMap() {
        Map<String, String> nativeVariables = delegate.getCopyOfContextMap();
        Map<String, String> snapshot = new HashMap<>();
        if (nativeVariables != null) {
            snapshot.putAll(nativeVariables);
        }
        Optional<WindTraceContext> current = tracer.currentContext();
        if (current.isEmpty()) {
            return Collections.unmodifiableMap(snapshot);
        }
        WindTraceContext trace = current.get();
        snapshot.put(WindConstants.TRACE_ID_NAME, trace.traceId());
        snapshot.put(WindConstants.SPAND_ID_NAME, trace.spanId());
        if (trace.parentSpanId() == null) {
            snapshot.remove(WindConstants.PARENT_SPAND_ID_NAME);
        } else {
            snapshot.put(WindConstants.PARENT_SPAND_ID_NAME, trace.parentSpanId());
        }
        if (!snapshotGuard.isLocked()) {
            snapshotGuard.lock();
            try {
                // 先选定最终字段，再格式化；重入事件只读取原生字段和真实身份。
                Map<String, Object> variables = new HashMap<>(tracer.getContextVariables());
                variables.putAll(snapshot);
                if (trace.parentSpanId() == null) {
                    variables.remove(WindConstants.PARENT_SPAND_ID_NAME);
                }
                variables.forEach((key, value) -> snapshot.put(key, value == null ? null : formatValue(value)));
            } finally {
                snapshotGuard.unlock();
            }
        }
        return Collections.unmodifiableMap(snapshot);
    }

    private String formatValue(Object value) {
        try {
            return String.valueOf(value);
        } catch (RuntimeException failure) {
            reportFormattingFailure(failure);
            return UNAVAILABLE_VALUE;
        }
    }

    private void reportFormattingFailure(RuntimeException failure) {
        if (!formattingStatusGuard.allow()) {
            return;
        }
        try {
            // 不记录字段名、字段值和异常原文，诊断失败也不能再次破坏事件快照。
            statusManager.add(new WarnStatus("MDC 字段格式化失败，使用占位值，异常类型=" + failure.getClass().getName(), this));
        } catch (RuntimeException ignored) {
            // 原生 StatusListener 同步执行，不递归报告其自身异常。
        }
    }

    @Override
    public void put(String key, String value) {
        delegate.put(key, value);
    }

    @Override
    public String get(String key) {
        return delegate.get(key);
    }

    @Override
    public void remove(String key) {
        delegate.remove(key);
    }

    @Override
    public void clear() {
        delegate.clear();
    }

    @Override
    public Map<String, String> getCopyOfContextMap() {
        return delegate.getCopyOfContextMap();
    }

    @Override
    @SuppressWarnings("unchecked")
    public void setContextMap(Map contextMap) {
        delegate.setContextMap(contextMap);
    }

    @Override
    public Set<String> getKeys() {
        Map<String, String> nativeVariables = delegate.getCopyOfContextMap();
        return nativeVariables == null ? null : Collections.unmodifiableSet(nativeVariables.keySet());
    }

    @Override
    public void pushByKey(String key, String value) {
        delegate.pushByKey(key, value);
    }

    @Override
    public String popByKey(String key) {
        return delegate.popByKey(key);
    }

    @Override
    public Deque<String> getCopyOfDequeByKey(String key) {
        return delegate.getCopyOfDequeByKey(key);
    }

    @Override
    public void clearDequeByKey(String key) {
        delegate.clearDequeByKey(key);
    }
}
