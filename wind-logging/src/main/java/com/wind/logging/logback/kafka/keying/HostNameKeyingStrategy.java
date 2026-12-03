package com.wind.logging.logback.kafka.keying;

import ch.qos.logback.core.Context;
import ch.qos.logback.core.CoreConstants;
import ch.qos.logback.core.spi.ContextAwareBase;
import ch.qos.logback.core.spi.LifeCycle;

import java.nio.ByteBuffer;

/**
 * 在 setContext 时读取 HOSTNAME 属性，将其 Java hashCode 编码为四字节大端键并缓存。
 * createKey 不读取事件，接受任意事件及 null；每次返回缓存键的独立副本，修改结果不影响后续消息键。
 * 相同主机名形成分区亲和，但哈希可能碰撞，主机数量少也可能造成热点，不保证业务顺序或负载均衡。
 * Context 配置及生命周期调用应在发送前完成，不支持并发重配；属性变化不会自动刷新缓存。
 *
 */
public class HostNameKeyingStrategy extends ContextAwareBase implements KeyingStrategy<Object>, LifeCycle {

    private byte[] hostnameHash = null;
    private boolean errorWasShown = false;

    /**
     * 读取并缓存主机名。属性缺失时限一次诊断并保留原缓存，首次配置缺失时键为 null。
     * stop 后允许重新报告缺失属性，但不会清除已缓存的键。
     *
     * @param context 配置阶段绑定的 Logback Context，不能为 null
     */
    @Override
    public void setContext(Context context) {
        super.setContext(context);
        final String hostname = context.getProperty(CoreConstants.HOSTNAME_KEY);
        if (hostname == null) {
            if (!errorWasShown) {
                addError("Hostname could not be found in context. HostNamePartitioningStrategy will not work.");
                errorWasShown = true;
            }
        } else {
            hostnameHash = ByteBuffer.allocate(4).putInt(hostname.hashCode()).array();
        }
    }

    @Override
    public byte[] createKey(Object e) {
        return hostnameHash == null ? null : hostnameHash.clone();
    }

    /**
     * 保留原生命周期约定：不持有待启动资源，也不重新读取 Context。
     */
    @Override
    public void start() {
    }

    /**
     * 重置缺失属性的诊断标记，保留缓存键及原有可用状态。
     */
    @Override
    public void stop() {
        errorWasShown = false;
    }

    /**
     * 保留原无状态生命周期约定，不用于判断 HOSTNAME 是否配置成功。
     *
     * @return 始终为 true
     */
    @Override
    public boolean isStarted() {
        return true;
    }
}
