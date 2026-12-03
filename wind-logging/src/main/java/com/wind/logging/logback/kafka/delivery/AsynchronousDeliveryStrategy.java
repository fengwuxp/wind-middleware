package com.wind.logging.logback.kafka.delivery;

import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 通过 Producer 异步提交记录，并对每次发送至多通知一次失败。
 * send 本身仍可能因元数据或缓冲区不足而阻塞；批量和网络重试由 Producer 配置控制。
 * <p>
 * 同步提交失败返回 false；正常提交返回 true，不代表远程保存成功。
 * 失败处理自身抛出的异常不会再次触发失败处理：同步异常沿调用栈传播，异步异常由 Producer 回调线程处理。
 *
 */
public class AsynchronousDeliveryStrategy implements DeliveryStrategy {

    @Override
    public <K, V, E> boolean send(Producer<K, V> producer, ProducerRecord<K, V> producerRecord, final E event,
                                  final FailedDeliveryCallback<E> failedDeliveryCallback) {
        AtomicBoolean failureNotified = new AtomicBoolean();
        try {
            producer.send(producerRecord, (metadata, exception) -> {
                if (exception != null && failureNotified.compareAndSet(false, true)) {
                    failedDeliveryCallback.onFailedDelivery(event, exception);
                }
            });
            return true;
        } catch (Exception e) {
            if (!failureNotified.compareAndSet(false, true)) {
                // Producer 可在 send 内同步回调；失败处理异常不能被误认成另一笔发送失败。
                throw e;
            }
            failedDeliveryCallback.onFailedDelivery(event, e);
            return false;
        }
    }

}
