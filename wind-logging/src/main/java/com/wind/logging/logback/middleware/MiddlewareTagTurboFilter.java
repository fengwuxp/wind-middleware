package com.wind.logging.logback.middleware;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.core.spi.FilterReply;
import com.wind.common.WindConstants;
import com.wind.common.exception.AssertUtils;
import org.jspecify.annotations.NonNull;
import org.slf4j.MDC;
import org.slf4j.Marker;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static com.wind.common.WindConstants.MIDDLEWARE_MDC_VARIABLE_NAME;


/**
 * 按 logger 名称标记中间件类别，供既有 MDC 编码和 SiftingAppender 使用。
 * 分类映射不负责新增 logger 或输出路由，目标仍由日志配置决定。
 * <p>
 * 为兼容原配置保留当前线程 MDC 写入，包括等级探测调用；不会恢复调用者原有的 middlewareType。
 *
 * @author wuxp
 * @date 2026-02-05 09:28
 **/
public class MiddlewareTagTurboFilter extends TurboFilter {

    private static final Map<String, Set<String>> PACKAGE_MAPPING = new ConcurrentHashMap<>(Map.ofEntries(
            Map.entry("oss", Set.of("com.aliyun.oss")),
            Map.entry("kms", Set.of("com.aliyun.kms")),
            Map.entry("elasticjob", Set.of("org.apache.shardingsphere.elasticjob", "com.wind.elasticjob")),
            Map.entry("redisson", Set.of("org.redisson")),
            Map.entry("nacos", Set.of("com.alibaba.nacos", "com.wind.nacos")),
            // RocketMQ 部分组件使用固定 logger 名称，不使用 Java 包名。
            Map.entry("rocketmq", Set.of("org.apache.rocketmq", "com.wind.rocketmq", "RocketmqClient", "RocketmqRemoting", "RocketmqCommon")),
            Map.entry("kafka", Set.of("org.apache.kafka")),
            Map.entry("sentinel", Set.of("com.alibaba.csp.sentinel", "com.wind.sentinel", "sentinelRecordLogger")),
            Map.entry("redis", Set.of("io.lettuce.core", "redis.clients.jedis")),
            Map.entry("rabbitmq", Set.of("com.rabbitmq.client", "org.springframework.amqp.rabbit")),
            Map.entry("zookeeper", Set.of("org.apache.zookeeper", "org.apache.curator")),
            Map.entry("dubbo", Set.of("org.apache.dubbo")),
            Map.entry("hikari", Set.of("com.zaxxer.hikari")),
            Map.entry("druid", Set.of("com.alibaba.druid")),
            Map.entry("quartz", Set.of("org.quartz"))
    ));

    /**
     * 注册或替换一个中间件的整组 logger 前缀；多个前缀命中时选择最长前缀。
     * 同一前缀不能归属多个中间件，避免相同长度的匹配产生歧义。
     *
     * @param middlewareType 中间件类型
     * @param loggerPrefixes logger 名称或前缀；空数组表示取消该类型的匹配
     */
    public static synchronized void mapping(@NonNull String middlewareType, @NonNull String... loggerPrefixes) {
        Set<String> prefixes = Set.of(loggerPrefixes);
        for (var entry : PACKAGE_MAPPING.entrySet()) {
            if (entry.getKey().equals(middlewareType)) {
                continue;
            }
            for (String prefix : prefixes) {
                AssertUtils.isTrue(!entry.getValue().contains(prefix), "logger prefix {} is already mapped to {}", prefix, entry.getKey());
            }
        }
        PACKAGE_MAPPING.put(middlewareType, prefixes);
    }

    @Override
    public FilterReply decide(Marker marker, Logger logger, Level level, String format, Object[] params, Throwable t) {
        MDC.put(MIDDLEWARE_MDC_VARIABLE_NAME, resolveMiddlewareType(logger.getName()));
        return FilterReply.NEUTRAL;
    }

    private String resolveMiddlewareType(String loggerName) {
        String middlewareType = WindConstants.UNKNOWN;
        int longestPrefixLength = -1;
        for (var entry : PACKAGE_MAPPING.entrySet()) {
            for (String prefix : entry.getValue()) {
                if (prefix.length() > longestPrefixLength && loggerName.startsWith(prefix)) {
                    middlewareType = entry.getKey();
                    longestPrefixLength = prefix.length();
                }
            }
        }
        return middlewareType;
    }
}
