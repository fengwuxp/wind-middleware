package com.wind.logging.logback.kafka.keying;


import ch.qos.logback.classic.spi.ILoggingEvent;

/**
 * 从事件生成 Kafka 消息键，供 Producer 进行分区选择。
 * 相同键用于形成分区亲和，不能单独保证业务顺序或负载均衡；显式 partition 和 Producer 配置仍决定实际行为。
 * 名称类内置策略将 Java 字符串 hashCode 编码为四字节大端整数，不同名称可能碰撞。
 * 有状态策略应在发送前完成配置；日志发送期间不得并发修改其配置或生命周期状态。
 *
 * @param <E> 调用方的事件类型，可以是 {@link ILoggingEvent} 或其他类型
 */
public interface KeyingStrategy<E> {

    /**
     * 生成当前事件的消息键；是否接受 null 事件由具体策略约定。
     * 返回数组可能来自策略缓存，调用方不得修改其内容。
     *
     * @param e 原始事件
     * @return 消息键；null 表示不提供键，交由 Producer 的分区规则处理
     */
    byte[] createKey(E e);

}
