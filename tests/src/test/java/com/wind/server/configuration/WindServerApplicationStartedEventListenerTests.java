package com.wind.server.configuration;

import com.wind.server.initialization.SystemInitializer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationStartedEvent;
import org.springframework.boot.web.server.context.ConfigurableWebServerApplicationContext;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.transaction.PlatformTransactionManager;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 验证 Web 应用未注册 {@link PlatformTransactionManager} 时启动监听器仍可正常完成初始化。
 *
 * @author wuxp
 * @since 2026-12-25
 */
class WindServerApplicationStartedEventListenerTests {

    @Test
    void testWebContextStartsWithoutTransactionManager() {
        AtomicBoolean initializerExecuted = new AtomicBoolean(false);
        try (AnnotationConfigApplicationContext delegate = new AnnotationConfigApplicationContext()) {
            delegate.registerBean(SystemInitializer.class, () -> () -> initializerExecuted.set(true));
            delegate.refresh();

            ConfigurableWebServerApplicationContext webContext = (ConfigurableWebServerApplicationContext) Proxy.newProxyInstance(
                    ConfigurableWebServerApplicationContext.class.getClassLoader(),
                    new Class<?>[]{ConfigurableWebServerApplicationContext.class},
                    (proxy, method, args) -> {
                        try {
                            return delegate.getClass().getMethod(method.getName(), method.getParameterTypes()).invoke(delegate, args);
                        } catch (InvocationTargetException exception) {
                            throw exception.getTargetException();
                        } catch (NoSuchMethodException exception) {
                            return null;
                        }
                    });

            WindServerApplicationStartedEventListener listener = new WindServerApplicationStartedEventListener();
            ApplicationStartedEvent event = new ApplicationStartedEvent(
                    new SpringApplication(Object.class), new String[0], webContext, Duration.ofMillis(10));

            Assertions.assertDoesNotThrow(() -> listener.onApplicationEvent(event));
            Assertions.assertTrue(initializerExecuted.get());
        }
    }
}
