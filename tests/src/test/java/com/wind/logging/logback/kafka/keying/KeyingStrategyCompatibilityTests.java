package com.wind.logging.logback.kafka.keying;

import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.core.ContextBase;
import ch.qos.logback.core.CoreConstants;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

class KeyingStrategyCompatibilityTests {

    @Test
    void testNoKeyAcceptsArbitraryEvents() {
        NoKeyKeyingStrategy strategy = new NoKeyKeyingStrategy();

        Assertions.assertNull(strategy.createKey(new Object()));
        Assertions.assertNull(strategy.createKey(null));
    }

    @Test
    void testLoggerKeyPreservesFourByteHashAndNullName() {
        LoggerNameKeyingStrategy strategy = new LoggerNameKeyingStrategy();
        LoggingEvent event = new LoggingEvent();
        event.setLoggerName("Aa");

        Assertions.assertArrayEquals(new byte[]{0, 0, 8, 64}, strategy.createKey(event));
        Assertions.assertArrayEquals(new byte[]{0, 0, 0, 0}, strategy.createKey(new LoggingEvent()));
    }

    @Test
    void testThreadKeyPreservesFourByteHash() {
        ThreadNameKeyingStrategy strategy = new ThreadNameKeyingStrategy();
        LoggingEvent event = new LoggingEvent();
        event.setThreadName("Aa");

        Assertions.assertArrayEquals(new byte[]{0, 0, 8, 64}, strategy.createKey(event));
    }

    @Test
    void testContextKeyUsesLogbackContextName() {
        ContextNameKeyingStrategy strategy = new ContextNameKeyingStrategy();
        ContextBase context = new ContextBase();
        context.setName("Aa");
        strategy.setContext(context);

        Assertions.assertArrayEquals(new byte[]{0, 0, 8, 64}, strategy.createKey(new LoggingEvent()));
    }

    @Test
    void testHostKeyAndExistingLifecycleContract() {
        HostNameKeyingStrategy strategy = new HostNameKeyingStrategy();
        ContextBase context = new ContextBase();
        context.putProperty(CoreConstants.HOSTNAME_KEY, "Aa");
        strategy.setContext(context);
        strategy.start();

        Assertions.assertTrue(strategy.isStarted());
        Assertions.assertArrayEquals(new byte[]{0, 0, 8, 64}, strategy.createKey(new Object()));
        strategy.stop();
        Assertions.assertTrue(strategy.isStarted());
        Assertions.assertArrayEquals(new byte[]{0, 0, 8, 64}, strategy.createKey(new Object()));
    }

    @Test
    void testHostKeyResultCannotChangeCachedKey() {
        HostNameKeyingStrategy strategy = new HostNameKeyingStrategy();
        ContextBase context = new ContextBase();
        context.putProperty(CoreConstants.HOSTNAME_KEY, "Aa");
        strategy.setContext(context);
        byte[] first = strategy.createKey(null);

        first[0] = 127;
        byte[] second = strategy.createKey(null);

        Assertions.assertArrayEquals(new byte[]{0, 0, 8, 64}, second);
        Assertions.assertNotSame(first, second);
        Assertions.assertNotSame(second, strategy.createKey(null));
    }

    @Test
    void testContextKeyResultCannotChangeCachedKey() {
        ContextNameKeyingStrategy strategy = new ContextNameKeyingStrategy();
        ContextBase context = new ContextBase();
        context.setName("Aa");
        strategy.setContext(context);
        byte[] first = strategy.createKey(null);

        first[0] = 127;
        byte[] second = strategy.createKey(null);

        Assertions.assertArrayEquals(new byte[]{0, 0, 8, 64}, second);
        Assertions.assertNotSame(first, second);
        Assertions.assertNotSame(second, strategy.createKey(null));
    }

    @Test
    void testMissingPropertiesKeepNullKeys() {
        HostNameKeyingStrategy hostStrategy = new HostNameKeyingStrategy();
        ContextNameKeyingStrategy contextStrategy = new ContextNameKeyingStrategy();
        Assertions.assertNull(hostStrategy.createKey(null));
        Assertions.assertNull(contextStrategy.createKey(null));
        ContextBase context = contextWithoutProperties();

        hostStrategy.setContext(context);
        contextStrategy.setContext(context);

        Assertions.assertNull(hostStrategy.createKey(null));
        Assertions.assertNull(contextStrategy.createKey(null));
    }

    @Test
    void testMissingPropertiesOnSameContextKeepPreviouslyConfiguredKeys() {
        Map<String, String> properties = new HashMap<>(Map.of(
                CoreConstants.CONTEXT_NAME_KEY, "Aa", CoreConstants.HOSTNAME_KEY, "Aa"));
        ContextBase context = new ContextBase() {
            @Override
            public String getProperty(String key) {
                return properties.get(key);
            }
        };
        HostNameKeyingStrategy hostStrategy = new HostNameKeyingStrategy();
        ContextNameKeyingStrategy contextStrategy = new ContextNameKeyingStrategy();
        hostStrategy.setContext(context);
        contextStrategy.setContext(context);
        properties.clear();

        hostStrategy.setContext(context);
        contextStrategy.setContext(context);

        Assertions.assertArrayEquals(new byte[]{0, 0, 8, 64}, hostStrategy.createKey(null));
        Assertions.assertArrayEquals(new byte[]{0, 0, 8, 64}, contextStrategy.createKey(null));
    }

    @Test
    void testNegativeHashKeepsSignBitForEveryNamedStrategy() {
        LoggingEvent event = new LoggingEvent();
        event.setLoggerName("zzzzzz");
        event.setThreadName("zzzzzz");
        ContextBase context = new ContextBase();
        context.setName("zzzzzz");
        context.putProperty(CoreConstants.HOSTNAME_KEY, "zzzzzz");
        ContextNameKeyingStrategy contextStrategy = new ContextNameKeyingStrategy();
        contextStrategy.setContext(context);
        HostNameKeyingStrategy hostStrategy = new HostNameKeyingStrategy();
        hostStrategy.setContext(context);

        byte[] expected = {(byte) 0xD7, 0x1F, (byte) 0xBD, (byte) 0xC0};
        Assertions.assertArrayEquals(expected, new LoggerNameKeyingStrategy().createKey(event));
        Assertions.assertArrayEquals(expected, new ThreadNameKeyingStrategy().createKey(event));
        Assertions.assertArrayEquals(expected, contextStrategy.createKey(event));
        Assertions.assertArrayEquals(expected, hostStrategy.createKey(event));
    }

    private ContextBase contextWithoutProperties() {
        return new ContextBase() {
            @Override
            public String getProperty(String key) {
                return null;
            }
        };
    }
}
