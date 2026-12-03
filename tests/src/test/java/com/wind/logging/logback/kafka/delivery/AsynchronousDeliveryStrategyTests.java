package com.wind.logging.logback.kafka.delivery;

import org.apache.kafka.clients.producer.Callback;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

class AsynchronousDeliveryStrategyTests {

    private final AsynchronousDeliveryStrategy strategy = new AsynchronousDeliveryStrategy();

    @Test
    void testSynchronousSubmissionFailureNotifiesOriginalEventOnce() {
        var producer = producer(false);
        var failure = new IllegalStateException("提交失败");
        producer.sendException = failure;
        Object event = new Object();
        List<Object> failedEvents = new ArrayList<>();
        List<Throwable> failures = new ArrayList<>();

        boolean submitted = strategy.send(producer, record(), event, (value, cause) -> {
            failedEvents.add(value);
            failures.add(cause);
        });

        Assertions.assertFalse(submitted);
        Assertions.assertTrue(producer.history().isEmpty());
        Assertions.assertEquals(List.of(event), failedEvents);
        Assertions.assertSame(failure, failures.getFirst());
    }

    @Test
    void testAsynchronousFailureDoesNotChangeSubmittedResult() {
        var producer = producer(false);
        List<Throwable> failures = new ArrayList<>();
        var failure = new IllegalStateException("异步投递失败");

        boolean submitted = strategy.send(producer, record(), "event", (event, cause) -> failures.add(cause));

        Assertions.assertTrue(submitted);
        Assertions.assertTrue(failures.isEmpty());
        Assertions.assertTrue(producer.errorNext(failure));
        Assertions.assertEquals(List.of(failure), failures);
    }

    @Test
    void testFailureHandlerExceptionIsNotReportedAsAnotherSendFailure() {
        var deliveryFailure = new IllegalStateException("投递失败");
        var handlerFailure = new IllegalArgumentException("失败处理自身失败");
        var producer = new MockProducer<byte[], byte[]>(false, new ByteArraySerializer(), new ByteArraySerializer()) {
            @Override
            public Future<RecordMetadata> send(ProducerRecord<byte[], byte[]> record, Callback callback) {
                callback.onCompletion(null, deliveryFailure);
                return CompletableFuture.failedFuture(deliveryFailure);
            }
        };
        AtomicInteger notifications = new AtomicInteger();
        List<Throwable> failures = new ArrayList<>();

        var thrown = Assertions.assertThrows(IllegalArgumentException.class,
                () -> strategy.send(producer, record(), "event", (event, cause) -> {
                    notifications.incrementAndGet();
                    failures.add(cause);
                    throw handlerFailure;
                }));

        Assertions.assertSame(handlerFailure, thrown);
        Assertions.assertEquals(1, notifications.get());
        Assertions.assertEquals(List.of(deliveryFailure), failures);
    }

    @Test
    void testDuplicateCallbacksAreIsolatedPerSend() {
        var failure = new IllegalStateException("重复完成通知");
        var producer = new MockProducer<byte[], byte[]>(false, new ByteArraySerializer(), new ByteArraySerializer()) {
            @Override
            public Future<RecordMetadata> send(ProducerRecord<byte[], byte[]> record, Callback callback) {
                callback.onCompletion(null, failure);
                callback.onCompletion(null, failure);
                return CompletableFuture.failedFuture(failure);
            }
        };
        List<String> failedEvents = new ArrayList<>();

        Assertions.assertTrue(strategy.send(producer, record(), "first", (event, cause) -> failedEvents.add(event)));
        Assertions.assertTrue(strategy.send(producer, record(), "second", (event, cause) -> failedEvents.add(event)));

        Assertions.assertEquals(List.of("first", "second"), failedEvents);
    }

    @Test
    void testExceptionAfterFailureCallbackIsObservableWithoutRepeatedNotification() {
        var deliveryFailure = new IllegalStateException("已通知的投递失败");
        var submitFailure = new IllegalArgumentException("随后抛出的提交异常");
        var producer = new MockProducer<byte[], byte[]>(false, new ByteArraySerializer(), new ByteArraySerializer()) {
            @Override
            public Future<RecordMetadata> send(ProducerRecord<byte[], byte[]> record, Callback callback) {
                callback.onCompletion(null, deliveryFailure);
                throw submitFailure;
            }
        };
        List<Throwable> failures = new ArrayList<>();

        var thrown = Assertions.assertThrows(IllegalArgumentException.class,
                () -> strategy.send(producer, record(), "event", (event, cause) -> failures.add(cause)));

        Assertions.assertSame(submitFailure, thrown);
        Assertions.assertEquals(List.of(deliveryFailure), failures);
    }

    @Test
    void testSuccessfulSendDoesNotInvokeFailureHandler() {
        var producer = producer(true);

        Assertions.assertTrue(strategy.send(producer, record(), "event", (event, cause) -> {
            throw new AssertionError("成功发送不得调用失败处理");
        }));
        Assertions.assertEquals(1, producer.history().size());
    }

    private MockProducer<byte[], byte[]> producer(boolean autoComplete) {
        return new MockProducer<>(autoComplete, new ByteArraySerializer(), new ByteArraySerializer());
    }

    private ProducerRecord<byte[], byte[]> record() {
        return new ProducerRecord<>("logs", new byte[]{1});
    }
}
