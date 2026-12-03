package com.wind.logging.logback.kafka.keying;

import ch.qos.logback.classic.spi.ILoggingEvent;

import java.nio.ByteBuffer;

/**
 * 按事件中的 logger 名称生成四字节大端 Java hashCode 键。
 * null 名称按空字符串处理，得到四个零字节；事件本身不能为 null。
 * 相同名称形成分区亲和，但名称哈希可能碰撞，不能据此保证业务顺序或均匀分布。
 *
 */
public class LoggerNameKeyingStrategy implements KeyingStrategy<ILoggingEvent> {

    @Override
    public byte[] createKey(ILoggingEvent e) {
        final String loggerName;
        if (e.getLoggerName() == null) {
            loggerName = "";
        } else {
            loggerName = e.getLoggerName();
        }
        return ByteBuffer.allocate(4).putInt(loggerName.hashCode()).array();
    }

}
