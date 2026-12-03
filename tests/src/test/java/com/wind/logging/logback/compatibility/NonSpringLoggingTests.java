package com.wind.logging.logback.compatibility;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.core.status.Status;
import com.wind.common.WindConstants;
import com.wind.logging.logback.kafka.KafkaAppender;
import com.wind.logging.logback.mask.MaskingMessageConverter;
import com.wind.mask.MaskRuleGroup;
import com.wind.mask.masker.StringRangMasker;
import com.wind.mask.masker.json.MapObjectMasker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.slf4j.Logger;
import org.slf4j.MDC;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/**
 * 验证使用者自行提供标准 Logback 配置时，组件不依赖 Spring 运行库。
 */
@ResourceLock(Resources.SYSTEM_PROPERTIES)
@ResourceLock("logback")
class NonSpringLoggingTests {

    @TempDir
    Path logDirectory;

    @Test
    void testUserConfigurationWritesAndMasksWithStandardJoran() {
        assertDoesNotThrow(() -> NonSpringProbe.verifyOutput(logDirectory));
    }

    /**
     * 在排除 Spring 的 classpath 中独立执行，不调用 JUnit 或 Spring。
     */
    public static final class NonSpringProbe {

        private static final String KAFKA_ENABLED_PROPERTY = "spring.logging.logback.kafka-appender.enabled";

        private NonSpringProbe() {
        }

        public static void main(String[] args) throws Exception {
            ClassLoader loader = NonSpringProbe.class.getClassLoader();
            for (String resource : List.of("org/springframework/core/SpringVersion.class",
                    "org/springframework/boot/SpringApplication.class", "org/springframework/context/ApplicationContext.class",
                    "org/springframework/beans/factory/BeanFactory.class")) {
                require(loader.getResource(resource) == null, "独立进程不能带入 Spring: " + resource);
            }
            Path output = Path.of(args[0]);
            Files.createDirectories(output);
            verifyOutput(output);
            System.out.println("User-configured non-Spring logging verified");
        }

        public static void verifyOutput(Path directory) throws Exception {
            String previousKafkaEnabled = System.getProperty(KAFKA_ENABLED_PROPERTY);
            Map<String, String> previousMdc = MDC.getCopyOfContextMap();
            PrintStream previousOutput = System.out;
            ByteArrayOutputStream capturedBytes = new ByteArrayOutputStream();
            PrintStream capturedOutput = new PrintStream(capturedBytes, true, StandardCharsets.UTF_8);
            LoggerContext context = new LoggerContext();
            try {
                System.setProperty(KAFKA_ENABLED_PROPERTY, "false");
                System.setOut(capturedOutput);
                MDC.clear();
                context.setMDCAdapter(MDC.getMDCAdapter());
                context.putProperty("TEST_LOG_DIRECTORY", directory.toString());
                JoranConfigurator configurator = new JoranConfigurator();
                configurator.setContext(context);
                configurator.doConfigure(NonSpringProbe.class.getClassLoader().getResource("compatibility/user-logback.xml"));
                context.start();

                var root = context.getLogger(Logger.ROOT_LOGGER_NAME);
                require(root.getAppender("FILE").isStarted(), "调用方文件配置应启动");
                require(root.getAppender("CONSOLE").isStarted(), "调用方控制台配置应启动");
                require(root.getAppender("KAFKA") instanceof KafkaAppender<?>, "调用方可以直接配置 KafkaAppender");
                KafkaAppender<?> kafka = (KafkaAppender<?>) root.getAppender("KAFKA");
                require(!kafka.isStarted(), "保留原 JVM 禁用开关");
                require("7".equals(kafka.getProducerConfig().get("retries")), "保留调用方 Producer 配置");

                MaskingMessageConverter.LOG_MASK_RULE_REGISTRY.registerRules(MaskRuleGroup.builder().form(PrivateContact.class)
                        .of("phone", StringRangMasker.phone())
                        .markMapFieldKeys(new MapObjectMasker(), "details", "$.token").build());
                PrivateContact contact = new PrivateContact("18900234567");
                MDC.put(WindConstants.TRACE_ID_NAME, "user-trace");
                context.getLogger("user.application").info("contact {}", contact);
                context.getLogger("org.redisson.client").error("middleware-error", new IllegalStateException("synthetic-failure"));
                context.stop();

                String file = Files.readString(directory.resolve("application.log"));
                String console = capturedBytes.toString(StandardCharsets.UTF_8);
                for (String output : List.of(file, console)) {
                    require(output.contains("contact") && output.contains("189****4567"), "调用方输出应使用原对象规则");
                    require(!output.contains(contact.phone), "输出不得含原始手机号");
                    require(!output.contains("synthetic-map-secret"), "字段 Map 脱敏依赖应能在无 Spring 环境执行");
                    require(output.contains("token=******"), "字段 Map 应实际脱敏，不能因缺类丢弃整个对象");
                    require(output.contains("user-trace"), "标准 MDC 应输出");
                    require(output.contains("redisson middleware-error"), "中间件分类可单独使用");
                    require(output.contains("IllegalStateException: synthetic-failure"), "异常堆栈应输出");
                    require(!output.contains("PARSER_ERROR"), "转换器不能依赖 Boot");
                }
                require("18900234567".equals(contact.phone), "打印不能修改此对象字段");
                require("synthetic-map-secret".equals(contact.details.get("token")), "Map 字段副本隔离不能修改源值");
                List<String> errors = context.getStatusManager().getCopyOfStatusList().stream()
                        .filter(status -> status.getEffectiveLevel() >= Status.ERROR).map(Object::toString).toList();
                require(errors.isEmpty(), "调用方配置不能产生 Logback ERROR: " + errors);
            } finally {
                context.stop();
                MaskingMessageConverter.LOG_MASK_RULE_REGISTRY.clearRules(PrivateContact.class);
                System.setOut(previousOutput);
                capturedOutput.close();
                if (previousKafkaEnabled == null) {
                    System.clearProperty(KAFKA_ENABLED_PROPERTY);
                } else {
                    System.setProperty(KAFKA_ENABLED_PROPERTY, previousKafkaEnabled);
                }
                if (previousMdc == null) {
                    MDC.clear();
                } else {
                    MDC.setContextMap(previousMdc);
                }
            }
        }

        private static void require(boolean condition, String message) {
            if (!condition) {
                throw new AssertionError(message);
            }
        }

        private static final class PrivateContact {
            private final String phone;

            private final Map<String, Object> details = new LinkedHashMap<>(Map.of("token", "synthetic-map-secret"));

            private PrivateContact(String phone) {
                this.phone = phone;
            }
        }
    }
}
