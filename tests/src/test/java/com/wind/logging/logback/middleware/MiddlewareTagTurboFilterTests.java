package com.wind.logging.logback.middleware;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wind.common.WindConstants;
import com.wind.common.exception.BaseException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.Logger;
import org.slf4j.MDC;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MiddlewareTagTurboFilterTests {

    private LoggerContext context;

    private ListAppender<ILoggingEvent> applicationOutput;

    private Map<String, String> previousMdc;

    @BeforeEach
    void setUp() {
        previousMdc = MDC.getCopyOfContextMap();
        MDC.clear();
        context = new LoggerContext();
        context.setMDCAdapter(MDC.getMDCAdapter());
        var filter = new MiddlewareTagTurboFilter();
        filter.setContext(context);
        filter.start();
        context.addTurboFilter(filter);
        applicationOutput = new ListAppender<>() {
            @Override
            protected void append(ILoggingEvent event) {
                event.prepareForDeferredProcessing();
                super.append(event);
            }
        };
        applicationOutput.setName("application-output");
        applicationOutput.setContext(context);
        applicationOutput.start();
        var root = context.getLogger(Logger.ROOT_LOGGER_NAME);
        root.setLevel(Level.INFO);
        root.addAppender(applicationOutput);
        context.start();
    }

    @AfterEach
    void tearDown() {
        context.stop();
        if (previousMdc == null) {
            MDC.clear();
        } else {
            MDC.setContextMap(previousMdc);
        }
    }

    @Test
    void testOverlappingMappingsUseLongestPrefix() {
        MiddlewareTagTurboFilter.mapping("sdk", "compatibility.middleware.sdk");
        MiddlewareTagTurboFilter.mapping("http", "compatibility.middleware.sdk.http");
        MiddlewareTagTurboFilter.mapping("wire", "compatibility.middleware.sdk.http.wire");

        context.getLogger("compatibility.middleware.sdk.http.wire.Client").info("overlapping-package");

        assertEquals(1, applicationOutput.list.size());
        assertEquals("wire", applicationOutput.list.getFirst().getMDCPropertyMap().get(WindConstants.MIDDLEWARE_MDC_VARIABLE_NAME));
    }

    @Test
    void testTypeRegistrationReplacesTheWholePrefixGroup() {
        MiddlewareTagTurboFilter.mapping("grouped-sdk", "compatibility.grouped.first", "compatibility.grouped.second");
        context.getLogger("compatibility.grouped.first.Client").info("first-prefix");
        context.getLogger("compatibility.grouped.second.Client").info("second-prefix");

        MiddlewareTagTurboFilter.mapping("grouped-sdk", "compatibility.grouped.replacement");
        context.getLogger("compatibility.grouped.first.Client").info("removed-prefix");
        context.getLogger("compatibility.grouped.replacement.Client").info("replacement-prefix");
        MiddlewareTagTurboFilter.mapping("grouped-sdk");
        context.getLogger("compatibility.grouped.replacement.Client").info("cleared-group");

        List<String> types = applicationOutput.list.stream()
                .map(event -> event.getMDCPropertyMap().get(WindConstants.MIDDLEWARE_MDC_VARIABLE_NAME)).toList();
        assertEquals(List.of("grouped-sdk", "grouped-sdk", "unknown", "grouped-sdk", "unknown"), types);
    }

    @Test
    void testConflictingPrefixDoesNotReplaceTheExistingGroup() {
        MiddlewareTagTurboFilter.mapping("prefix-owner", "compatibility.owned");
        MiddlewareTagTurboFilter.mapping("another-owner", "compatibility.another");

        assertThrows(BaseException.class, () -> MiddlewareTagTurboFilter.mapping("another-owner", "compatibility.owned"));

        context.getLogger("compatibility.owned.Client").info("original-owner");
        context.getLogger("compatibility.another.Client").info("unchanged-owner");
        List<String> types = applicationOutput.list.stream()
                .map(event -> event.getMDCPropertyMap().get(WindConstants.MIDDLEWARE_MDC_VARIABLE_NAME)).toList();
        assertEquals(List.of("prefix-owner", "another-owner"), types);
    }

    @Test
    void testLegacyKmsPrefixStillCoversVersionedPackage() {
        for (String name : List.of("com.aliyun.kms.Client", "com.aliyun.kms20160120.Client")) {
            context.getLogger(name).info("kms-package");
            assertEquals("kms", applicationOutput.list.getLast().getMDCPropertyMap().get(WindConstants.MIDDLEWARE_MDC_VARIABLE_NAME), name);
        }
        assertEquals(2, applicationOutput.list.size());
    }

    @ParameterizedTest
    @CsvSource({
            "com.alibaba.nacos.client.naming,nacos",
            "com.alibaba.nacos.client.config.impl.ClientWorker,nacos",
            "com.wind.nacos.NacosConfigRepository,nacos",
            "org.apache.rocketmq.client.impl.factory.MQClientInstance,rocketmq",
            "org.apache.rocketmq.spring.support.DefaultRocketMQListenerContainer,rocketmq",
            "com.wind.rocketmq.DefaultMqProducerBeanPostProcessor,rocketmq",
            "RocketmqClient,rocketmq",
            "RocketmqRemoting,rocketmq",
            "RocketmqCommon,rocketmq",
            "org.apache.kafka.clients.producer.KafkaProducer,kafka",
            "org.apache.kafka.clients.NetworkClient,kafka",
            "com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager,sentinel",
            "com.wind.sentinel.SentinelRuleListenRegister,sentinel",
            "sentinelRecordLogger,sentinel",
            "io.lettuce.core.cluster.ClusterNodeEndpoint,redis",
            "redis.clients.jedis.MultiNodePipelineBase,redis",
            "com.rabbitmq.client.impl.SocketFrameHandler,rabbitmq",
            "org.springframework.amqp.rabbit.connection.CachingConnectionFactory,rabbitmq",
            "org.apache.zookeeper.ClientCnxn,zookeeper",
            "org.apache.curator.framework.state.ConnectionStateManager,zookeeper",
            "org.apache.dubbo.rpc.protocol.dubbo.DubboProtocol,dubbo",
            "com.zaxxer.hikari.pool.HikariPool,hikari",
            "com.alibaba.druid.pool.DruidDataSource,druid",
            "org.quartz.core.QuartzScheduler,quartz",
            "io.netty.channel.DefaultChannelPipeline,unknown",
            "org.springframework.web.servlet.DispatcherServlet,unknown"
    })
    void testCommonMiddlewareLoggerNamesAreClassified(String loggerName, String middlewareType) {
        context.getLogger(loggerName).info("middleware-event");

        assertEquals(1, applicationOutput.list.size());
        ILoggingEvent event = applicationOutput.list.getFirst();
        assertEquals(loggerName, event.getLoggerName());
        assertEquals(middlewareType, event.getMDCPropertyMap().get(WindConstants.MIDDLEWARE_MDC_VARIABLE_NAME));
    }

    /**
     * mapping 只提供分类，未配置专属 logger/Appender 时仍由已有 root 路由输出。
     */
    @Test
    void testMappingDoesNotCreateMiddlewareRoute() {
        String packageName = "compatibility.middleware.unrouted";
        MiddlewareTagTurboFilter.mapping("custom-sdk", packageName);
        var logger = context.getLogger(packageName + ".Client");

        logger.info("uses-existing-application-route");

        assertTrue(logger.isAdditive());
        assertFalse(logger.iteratorForAppenders().hasNext());
        assertEquals(1, applicationOutput.list.size());
        assertEquals("uses-existing-application-route", applicationOutput.list.getFirst().getFormattedMessage());
        assertEquals("custom-sdk", applicationOutput.list.getFirst().getMDCPropertyMap().get(WindConstants.MIDDLEWARE_MDC_VARIABLE_NAME));
    }

    /**
     * 记录兼容路径的已知限制：等级探测也会覆盖调用线程的 middlewareType，并不表示已修复污染。
     */
    @Test
    void testEnabledProbeRetainsLegacyMdcSideEffect() {
        MDC.put(WindConstants.MIDDLEWARE_MDC_VARIABLE_NAME, "caller-owned");
        MDC.put("tenantId", "tenant-42");

        boolean enabled = context.getLogger("org.redisson.client.Client").isDebugEnabled();

        assertFalse(enabled);
        assertTrue(applicationOutput.list.isEmpty());
        assertEquals("redisson", MDC.get(WindConstants.MIDDLEWARE_MDC_VARIABLE_NAME));
        assertEquals("tenant-42", MDC.get("tenantId"));
    }

    @Test
    void testUnmatchedLoggerKeepsLegacyUnknownTag() {
        MDC.put(WindConstants.MIDDLEWARE_MDC_VARIABLE_NAME, "caller-owned");
        MDC.put("traceId", "trace-42");

        context.getLogger("compatibility.application.Service").info("application-event");

        assertEquals(1, applicationOutput.list.size());
        Map<String, String> eventMdc = applicationOutput.list.getFirst().getMDCPropertyMap();
        assertEquals("unknown", eventMdc.get(WindConstants.MIDDLEWARE_MDC_VARIABLE_NAME));
        assertEquals("trace-42", eventMdc.get("traceId"));
        assertEquals("unknown", MDC.get(WindConstants.MIDDLEWARE_MDC_VARIABLE_NAME));
    }
}
