package com.wind.server.logging;

import ch.qos.logback.classic.LoggerContext;
import com.wind.common.jul.WindJulLogFactory;
import com.wind.server.configcenter.WindGlobalPropertySourceInitializer;
import com.wind.trace.WindTracer;
import org.jspecify.annotations.NonNull;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.boot.context.logging.LoggingApplicationListener;
import org.springframework.context.ApplicationListener;
import org.springframework.core.Ordered;
import org.springframework.util.ClassUtils;

import java.util.logging.Logger;

/**
 * 在 Boot 完成日志初始化后接入共享上下文，不改变应用的 Appender、Encoder 或 XML。
 * 应用显式依赖 wind-logging 时启用；原生 SLF4J MDC 仍由原 Provider 管理。
 */
public final class WindLoggingApplicationListener implements ApplicationListener<@NonNull ApplicationEnvironmentPreparedEvent>, Ordered {

    private static final Logger LOGGER = WindJulLogFactory.getLogger(WindLoggingApplicationListener.class);

    @Override
    public void onApplicationEvent(@NonNull ApplicationEnvironmentPreparedEvent event) {
        ClassLoader classLoader = event.getSpringApplication().getClassLoader();
        if (!ClassUtils.isPresent("com.wind.logging.mdc.WindMDCAdapter", classLoader)) {
            return;
        }
        if (!ClassUtils.isPresent("ch.qos.logback.classic.LoggerContext", classLoader)) {
            return;
        }
        LogbackRegistration.install();
    }

    @Override
    public int getOrder() {
        return LoggingApplicationListener.DEFAULT_ORDER + 1;
    }

    /**
     * 隔离可选依赖的类解析，只有检查通过后才进入 Logback 接入。
     */
    private static final class LogbackRegistration {

        private static void install() {
            if (!(LoggerFactory.getILoggerFactory() instanceof LoggerContext context)) {
                return;
            }
            if (context.getMDCAdapter() instanceof WindTraceLogbackMdcAdapter) {
                return;
            }
            context.setMDCAdapter(new WindTraceLogbackMdcAdapter(context, context.getMDCAdapter(), WindTracer.TRACER));
            LOGGER.info("Install WindTraceLogbackMdcAdapter");
        }
    }
}
