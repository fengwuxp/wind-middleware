package com.wind.trace;

import com.wind.common.WindConstants;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 上下文保存身份初始副本，副本可按普通业务变量修改，不反向修改 Trace 身份。
 */
class WindTraceContextTests {

    @Test
    void testRootExposesIdentityWithNewVariableNames() {
        WindTraceContext context = WindTraceContext.root();
        Map<String, Object> expected = Map.of("__traceId__", context.traceId(), "__spanId__", context.spanId());

        Assertions.assertFalse(context.traceId().isBlank());
        Assertions.assertFalse(context.spanId().isBlank());
        Assertions.assertNull(context.parentSpanId());
        Assertions.assertEquals(expected, context.getContextVariables());
        Assertions.assertEquals(expected, context.writeView().getContextVariables());
    }

    @Test
    void testChildAndNextSpanReplaceCopiedIdentity() {
        WindTraceContext parent = WindTraceContext.withTrace("parent-trace", Map.of("orderId", "original-order"));

        WindTraceContext child = WindTraceContext.child(parent);
        WindTraceContext next = child.nextSpan("next-span");

        Assertions.assertEquals(parent.traceId(), child.traceId());
        Assertions.assertNotEquals(parent.spanId(), child.spanId());
        Assertions.assertEquals(parent.spanId(), child.parentSpanId());
        Assertions.assertEquals(parent.traceId(), next.traceId());
        Assertions.assertEquals("next-span", next.spanId());
        Assertions.assertEquals(child.spanId(), next.parentSpanId());
        for (WindTraceContext context : List.of(child, next)) {
            Assertions.assertEquals(context.traceId(), context.getContextVariable(WindConstants.TRACE_ID_NAME));
            Assertions.assertEquals(context.spanId(), context.getContextVariable(WindConstants.SPAND_ID_NAME));
            Assertions.assertEquals(context.parentSpanId(), context.getContextVariable(WindConstants.PARENT_SPAND_ID_NAME));
            Assertions.assertEquals("original-order", context.getContextVariable("orderId"));
        }

        next.writeView().putVariable("orderId", "next-order");

        Assertions.assertEquals("original-order", child.getContextVariable("orderId"));
        Assertions.assertEquals("original-order", parent.getContextVariable("orderId"));
    }

    @Test
    void testRootClearsCopiedParentIdentityWithoutChangingInput() {
        Map<String, Object> input = new HashMap<>(Map.of(WindConstants.TRACE_ID_NAME, "input-trace",
                WindConstants.SPAND_ID_NAME, "input-span", WindConstants.PARENT_SPAND_ID_NAME, "input-parent", "orderId", "input-order"));
        Map<String, Object> original = new HashMap<>(input);

        WindTraceContext root = WindTraceContext.root(input);
        WindTraceContext explicit = WindTraceContext.withTrace("explicit-trace", input);

        Assertions.assertEquals("input-trace", root.traceId());
        Assertions.assertEquals("explicit-trace", explicit.traceId());
        for (WindTraceContext context : List.of(root, explicit)) {
            Assertions.assertEquals(context.traceId(), context.getContextVariable(WindConstants.TRACE_ID_NAME));
            Assertions.assertEquals(context.spanId(), context.getContextVariable(WindConstants.SPAND_ID_NAME));
            Assertions.assertNotEquals("input-span", context.spanId());
            Assertions.assertNull(context.parentSpanId());
            Assertions.assertFalse(context.getContextVariables().containsKey(WindConstants.PARENT_SPAND_ID_NAME));
            context.writeView().putVariable("orderId", "context-order");
        }
        Assertions.assertEquals(original, input);
    }

    @Test
    void testIdentityCopiesAllowOrdinaryPutAndRemove() {
        WindTraceContext root = WindTraceContext.withTrace("original-trace");
        WindTraceContext child = WindTraceContext.child(root);
        for (WindTraceContext context : List.of(root, child)) {
            String spanId = context.spanId();
            String parentSpanId = context.parentSpanId();
            context.writeView().putVariables(Map.of(WindConstants.TRACE_ID_NAME, "changed-trace",
                    WindConstants.SPAND_ID_NAME, "changed-span", WindConstants.PARENT_SPAND_ID_NAME, "changed-parent"));

            Assertions.assertEquals("changed-trace", context.getContextVariable(WindConstants.TRACE_ID_NAME));
            Assertions.assertEquals("changed-span", context.getContextVariable(WindConstants.SPAND_ID_NAME));
            Assertions.assertEquals("changed-parent", context.getContextVariable(WindConstants.PARENT_SPAND_ID_NAME));

            context.writeView().removeVariable(WindConstants.TRACE_ID_NAME)
                    .removeVariable(WindConstants.SPAND_ID_NAME)
                    .putVariable(WindConstants.PARENT_SPAND_ID_NAME, null);

            Assertions.assertFalse(context.getContextVariables().containsKey(WindConstants.TRACE_ID_NAME));
            Assertions.assertFalse(context.getContextVariables().containsKey(WindConstants.SPAND_ID_NAME));
            Assertions.assertFalse(context.getContextVariables().containsKey(WindConstants.PARENT_SPAND_ID_NAME));
            Assertions.assertEquals("original-trace", context.traceId());
            Assertions.assertEquals(spanId, context.spanId());
            Assertions.assertEquals(parentSpanId, context.parentSpanId());
        }
    }
}
