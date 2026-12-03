package com.wind.logging.logback.kafka.delivery;

import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;

/**
 * 决定向 Producer 提交记录的方式及失败处理，保留同步或异步的自定义策略扩展。
 * Producer 的创建和关闭归 Appender；策略不应擅自关闭共享 Producer。
 *
 */
public interface DeliveryStrategy {

    /**
     * 提交已经编码、选定键和时间戳的记录；原始事件用于关联失败输出。
     * 方法可能在日志线程或外层异步 Appender 线程执行，不能假定调用方一定不阻塞。
     * 返回值不能替代 Broker 确认；具体等待、回调线程及异常行为由策略说明。
     *
     * @param producer               Appender 当前持有的 Producer
     * @param producerRecord         准备完成的 Kafka 记录
     * @param event                  原始事件，不强制为 Logback 事件
     * @param failedDeliveryCallback 投递失败时的处理入口
     * @param <K>                    Kafka 记录键类型
     * @param <V>                    Kafka 记录值类型
     * @param <E>                    原始事件类型
     * @return 本次提交是否正常完成；内置异步策略的 true 仅表示 send 正常返回
     */
    <K, V, E> boolean send(Producer<K, V> producer, ProducerRecord<K, V> producerRecord, E event, FailedDeliveryCallback<E> failedDeliveryCallback);

}
