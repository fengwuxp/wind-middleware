package com.wind.logging.logback.kafka.keying;

import ch.qos.logback.classic.spi.ILoggingEvent;

import java.nio.ByteBuffer;

/**
 * 按事件记录的线程名生成四字节大端 Java hashCode 键，不读取发送线程的名称。
 * 事件及其线程名不能为 null。不同线程可能同名，不同名称也可能哈希碰撞。
 * 该键仅提供名称层面的分区亲和，不保证线程身份唯一、业务顺序或负载均衡。
 *
 */
public class ThreadNameKeyingStrategy implements KeyingStrategy<ILoggingEvent> {

    @Override
    public byte[] createKey(ILoggingEvent e) {
        return ByteBuffer.allocate(4).putInt(e.getThreadName().hashCode()).array();
    }
}
