package com.wind.logging.logback.kafka.delivery;

/**
 * 对投递失败的原始事件执行后续处理，不代表已持久保存或能够自动重放。
 * 内置异步策略可能在提交线程或 Producer 回调线程调用；处理应尽快返回，避免阻塞网络线程。
 * 自定义策略的通知次数由该策略负责，内置异步策略对每次发送最多通知一次。
 *
 * @param <E> 原始事件类型
 */
public interface FailedDeliveryCallback<E> {

    /**
     * 处理失败事件。
     *
     * @param evt 原始事件
     * @param throwable 失败原因；兼容 Producer 创建失败等路径，可能为 null
     */
    void onFailedDelivery(E evt, Throwable throwable);
}
