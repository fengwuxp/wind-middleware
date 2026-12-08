package com.wind.trace.task;

import com.wind.trace.WindTraceContext;
import com.wind.trace.WindTracer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证默认任务执行、快照上下文传播和作用域退出后的恢复行为。
 *
 * @author wuxp
 * @since 2026-11-04
 */
class ContextPropagationTaskDecoratorTests {

    private static final ThreadLocal<Long> TENANT_ID = new ThreadLocal<>();

    @AfterEach
    void clearTenant() {
        TENANT_ID.remove();
    }

    @Test
    void testDefaultDecoratorRunsTask() {
        AtomicInteger executions = new AtomicInteger();
        Runnable task = ContextPropagationTaskDecorator.of().decorate(executions::incrementAndGet);

        task.run();

        assertEquals(1, executions.get());
        assertTrue(WindTracer.TRACER.currentContext().isEmpty());
    }

    /**
     * 提交方租户可为空，任务在工作线程中读取快照，结束后恢复该线程原有的租户。
     */
    @ParameterizedTest
    @CsvSource(value = {"null,null", "42,null", "null,99", "42,99"}, nullValues = "null")
    void testSnapshotPropagatesTenantAcrossThreads(Long tenantId, Long workerTenantId) throws Exception {
        TENANT_ID.set(tenantId);
        AtomicInteger executions = new AtomicInteger();
        Runnable task = new SnapshotTenantDecorator().decorate(() -> {
            assertEquals(tenantId, TENANT_ID.get());
            assertTrue(WindTracer.TRACER.currentContext().isPresent());
            executions.incrementAndGet();
        });

        try (var executor = Executors.newSingleThreadExecutor()) {
            executor.submit(() -> TENANT_ID.set(workerTenantId)).get(5, TimeUnit.SECONDS);
            executor.submit(task).get(5, TimeUnit.SECONDS);
            assertEquals(workerTenantId, executor.submit(TENANT_ID::get).get(5, TimeUnit.SECONDS));
            assertFalse(executor.submit(() -> WindTracer.TRACER.currentContext().isPresent()).get(5, TimeUnit.SECONDS));
        }
        assertEquals(1, executions.get());
        assertEquals(tenantId, TENANT_ID.get());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(longs = 99L)
    void testSnapshotRestoresWorkerContextAfterTaskFailure(Long workerTenantId) throws Exception {
        TENANT_ID.set(42L);
        IllegalStateException failure = new IllegalStateException("任务执行失败");
        Runnable task = new SnapshotTenantDecorator().decorate(() -> {
            assertEquals(42L, TENANT_ID.get());
            assertTrue(WindTracer.TRACER.currentContext().isPresent());
            throw failure;
        });
        TENANT_ID.remove();

        try (var executor = Executors.newSingleThreadExecutor()) {
            executor.submit(() -> TENANT_ID.set(workerTenantId)).get(5, TimeUnit.SECONDS);

            ExecutionException thrown = assertThrows(ExecutionException.class, () -> executor.submit(task).get(5, TimeUnit.SECONDS));

            assertSame(failure, thrown.getCause());
            assertEquals(workerTenantId, executor.submit(TENANT_ID::get).get(5, TimeUnit.SECONDS));
            assertFalse(executor.submit(() -> WindTracer.TRACER.currentContext().isPresent()).get(5, TimeUnit.SECONDS));
        }
        assertNull(TENANT_ID.get());
        assertTrue(WindTracer.TRACER.currentContext().isEmpty());
    }

    /**
     * 提交方作用域结束后，目标线程仍能读取父 Trace 和业务变量。
     */
    @Test
    void testTraceContextSurvivesSubmittingScopeExit() throws Exception {
        WindTraceContext parent = WindTraceContext.root(Map.of("workspace", "workspace-a"));
        Runnable task = WindTracer.TRACER.callWithContext(parent, () -> {
            WindTraceContext submitting = WindTracer.TRACER.requireContext();
            return ContextPropagationTaskDecorator.of().decorate(() -> {
                assertEquals(submitting.traceId(), WindTracer.TRACER.requireTraceId());
                assertEquals(submitting.spanId(), WindTracer.TRACER.requireContext().parentSpanId());
                assertEquals("workspace-a", WindTracer.TRACER.getContextVariable("workspace"));
            });
        });

        try (var executor = Executors.newSingleThreadExecutor()) {
            executor.submit(task).get(5, TimeUnit.SECONDS);
            assertFalse(executor.submit(() -> WindTracer.TRACER.currentContext().isPresent()).get(5, TimeUnit.SECONDS));
        }
        assertTrue(WindTracer.TRACER.currentContext().isEmpty());
    }

    @Test
    void testRunWithSnapshotCanBoundTaskContext() {
        ContextPropagationTaskDecorator decorator = new ContextPropagationTaskDecorator() {
            @Override
            protected Map<String, Object> snapshotContextVariables() {
                return Map.of("tenantId", 42L);
            }

            @Override
            protected void runWithSnapshot(Map<String, Object> snapshotContext, Runnable action) {
                Long previous = TENANT_ID.get();
                try {
                    TENANT_ID.set((Long) snapshotContext.get("tenantId"));
                    action.run();
                } finally {
                    TENANT_ID.set(previous);
                }
            }
        };
        TENANT_ID.set(99L);
        IllegalStateException failure = new IllegalStateException("作用域内任务失败");
        Runnable task = decorator.decorate(() -> {
            assertEquals(42L, TENANT_ID.get());
            throw failure;
        });

        assertSame(failure, assertThrows(IllegalStateException.class, task::run));
        assertEquals(99L, TENANT_ID.get());
        assertTrue(WindTracer.TRACER.currentContext().isEmpty());
    }

    private static final class SnapshotTenantDecorator extends ContextPropagationTaskDecorator {

        @Override
        protected Map<String, Object> snapshotContextVariables() {
            return Collections.singletonMap("tenantId", TENANT_ID.get());
        }

        @Override
        protected void runWithSnapshot(Map<String, Object> snapshotContext, Runnable action) {
            Long previous = TENANT_ID.get();
            try {
                TENANT_ID.set((Long) snapshotContext.get("tenantId"));
                action.run();
            } finally {
                if (previous == null) {
                    TENANT_ID.remove();
                } else {
                    TENANT_ID.set(previous);
                }
            }
        }
    }
}
