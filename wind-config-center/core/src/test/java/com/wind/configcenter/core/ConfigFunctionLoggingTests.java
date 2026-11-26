package com.wind.configcenter.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.encrypt.TextEncryptor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import java.util.stream.Collectors;

/**
 * 配置表达式和解密失败日志仅保留诊断摘要，不输出配置或异常中的敏感内容。
 */
class ConfigFunctionLoggingTests {

    private final List<LogRecord> records = new ArrayList<>();

    private final Map<Logger, Level> previousLevels = new HashMap<>();

    private final Handler handler = new Handler() {
        @Override
        public void publish(LogRecord record) {
            records.add(record);
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    };

    @BeforeEach
    void captureLogs() {
        for (Class<?> type : List.of(ConfigFunctionEvaluator.class, ConfigFunctionRootObject.class)) {
            Logger logger = Logger.getLogger(type.getName());
            previousLevels.put(logger, logger.getLevel());
            logger.setLevel(Level.ALL);
            logger.addHandler(handler);
        }
    }

    @AfterEach
    void restoreLoggers() {
        previousLevels.forEach((logger, level) -> {
            logger.removeHandler(handler);
            logger.setLevel(level);
        });
        handler.close();
    }

    @Test
    void testEvalFailureKeepsContentWithoutLoggingSecrets() {
        String configSecret = "fake-config-secret";
        String expressionSecret = "fake-expression-secret";
        String content = "password=" + configSecret + "\nbroken=@{'" + expressionSecret + "' + }";
        ConfigFunctionEvaluator evaluator = new ConfigFunctionEvaluator(new Object());

        String result = evaluator.eval("shared-infrastructure.properties", content);

        Assertions.assertEquals(content, result);
        String logs = formattedLogs();
        Assertions.assertTrue(logs.contains("configName = shared-infrastructure.properties"));
        Assertions.assertTrue(logs.contains("errorType = "));
        Assertions.assertFalse(logs.contains(configSecret));
        Assertions.assertFalse(logs.contains(expressionSecret));
        Assertions.assertTrue(records.stream().allMatch(record -> record.getThrown() == null));
    }

    @Test
    void testDecryptFailureKeepsContentWithoutLoggingSecrets() {
        String encryptedSecret = "fake-encrypted-secret";
        String exceptionSecret = "fake-exception-secret";
        TextEncryptor encryptor = new TextEncryptor() {
            @Override
            public String encrypt(String text) {
                return text;
            }

            @Override
            public String decrypt(String encryptedText) {
                throw new IllegalStateException(exceptionSecret);
            }
        };
        ConfigFunctionRootObject root = new ConfigFunctionRootObject(encryptor, name -> "unused");

        String result = root.DEC(encryptedSecret);

        Assertions.assertEquals(encryptedSecret, result);
        String logs = formattedLogs();
        Assertions.assertTrue(logs.contains("配置解密失败"));
        Assertions.assertTrue(logs.contains("errorType = IllegalStateException"));
        Assertions.assertFalse(logs.contains(encryptedSecret));
        Assertions.assertFalse(logs.contains(exceptionSecret));
        Assertions.assertTrue(records.stream().allMatch(record -> record.getThrown() == null));
    }

    @Test
    void testSuccessfulExpressionKeepsResultWithoutFailureLog() {
        ConfigFunctionEvaluator evaluator = new ConfigFunctionEvaluator(new Object());

        String result = evaluator.eval("example.properties", "value=@{1 + 2}");

        Assertions.assertEquals("value=3", result);
        Assertions.assertTrue(records.isEmpty());
    }

    private String formattedLogs() {
        SimpleFormatter formatter = new SimpleFormatter();
        return records.stream().map(formatter::format).collect(Collectors.joining());
    }
}
