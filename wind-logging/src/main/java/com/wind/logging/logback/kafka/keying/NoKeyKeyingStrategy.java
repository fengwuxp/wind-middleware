package com.wind.logging.logback.kafka.keying;

/**
 * 不提供消息键，接受任意事件及 null 事件。
 * 分区由显式 partition 或 Producer 的无键分区规则决定，不保证逐条轮询、均匀分布或跨分区顺序。
 *
 */
public class NoKeyKeyingStrategy implements KeyingStrategy<Object> {

    @Override
    public byte[] createKey(Object e) {
        return null;
    }
}
