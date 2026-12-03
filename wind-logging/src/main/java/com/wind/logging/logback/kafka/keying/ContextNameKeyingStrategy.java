package com.wind.logging.logback.kafka.keying;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Context;
import ch.qos.logback.core.CoreConstants;
import ch.qos.logback.core.spi.ContextAwareBase;

import java.nio.ByteBuffer;

/**
 * 在 setContext 时读取 CONTEXT_NAME 属性，将其 Java hashCode 编码为四字节大端键并缓存。
 * createKey 不读取事件，null 事件也可使用；每次返回缓存键的独立副本，修改结果不影响后续消息键。
 * 同名 Context 形成分区亲和，但哈希可能碰撞，不保证业务顺序或负载均衡。
 * Context 应在发送前配置，运行中属性变化不会自动刷新缓存，也不支持并发重新绑定。
 *
 */
public class ContextNameKeyingStrategy extends ContextAwareBase implements KeyingStrategy<ILoggingEvent> {

    private byte[] contextNameHash = null;

    /**
     * 读取并缓存 Context 名称。属性缺失时记录诊断，保留原缓存；首次配置缺失时键为 null。
     *
     * @param context 配置阶段绑定的 Logback Context，不能为 null
     */
    @Override
    public void setContext(Context context) {
        super.setContext(context);
        final String contextName = context.getProperty(CoreConstants.CONTEXT_NAME_KEY);
        if (contextName == null) {
            addError("未找到 Logback Context 名称，ContextNameKeyingStrategy 无法生成分区键。");
        } else {
            contextNameHash = ByteBuffer.allocate(4).putInt(contextName.hashCode()).array();
        }
    }

    @Override
    public byte[] createKey(ILoggingEvent e) {
        return contextNameHash == null ? null : contextNameHash.clone();
    }
}
