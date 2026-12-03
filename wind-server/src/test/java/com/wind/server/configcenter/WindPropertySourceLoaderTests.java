package com.wind.server.configcenter;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wind.common.util.WindClassUtils;
import com.wind.configcenter.core.ConfigRepository;
import com.wind.configcenter.core.ConfigRepository.ConfigDescriptor;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.wind.common.WindConstants.SPRING_APPLICATION_NAME;
import static com.wind.common.WindConstants.WIND_APP_CONFIG_PROPERTIES_PREFIX;
import static com.wind.common.WindConstants.WIND_APP_INFRASTRUCTURE_CONFIG_NAME;
import static com.wind.common.WindConstants.WIND_APP_MIDDLEWARE_TYPES;
import static com.wind.common.WindConstants.WIND_INFRASTRUCTURE_PROVIDER_GROUP;
import static com.wind.common.WindConstants.WIND_INFRASTRUCTURE_PROVIDER_NAME;
import static com.wind.common.WindConstants.WIND_MIDDLEWARE_SHARE_NAME;
import static com.wind.common.WindConstants.WIND_SERVER_USED_MIDDLEWARE;

/**
 * 基础设施配置的显式选择、自动识别及加载优先级测试。
 */
class WindPropertySourceLoaderTests {

    @Test
    void testExplicitProvidersReplaceDetectedProvider() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(SPRING_APPLICATION_NAME, "test-app")
                .withProperty(WIND_INFRASTRUCTURE_PROVIDER_NAME, "DEFAULT,AWS");
        ConfigRepository repository = repositoryWithConfigs(Map.of(
                "GLOBAL/wind-default.properties", Map.of("test.default", "loaded"),
                "GLOBAL/wind-aws.properties", Map.of("test.aws", "loaded"),
                "GLOBAL/wind-alibaba_cloud.properties", Map.of("test.alibaba", "loaded")));
        try (MockedStatic<WindClassUtils> classes = Mockito.mockStatic(WindClassUtils.class)) {
            classes.when(() -> WindClassUtils.isPresent("com.aliyuncs.IAcsClient")).thenReturn(true);

            new WindPropertySourceLoader(repository, new WindConfigCenterProperties()).loadConfigs(environment);

            Assertions.assertEquals("loaded", environment.getProperty("test.default"));
            Assertions.assertEquals("loaded", environment.getProperty("test.aws"));
            Assertions.assertNull(environment.getProperty("test.alibaba"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " "})
    void testEmptyProvidersUseDetection(String configuredProviders) {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(SPRING_APPLICATION_NAME, "test-app")
                .withProperty(WIND_INFRASTRUCTURE_PROVIDER_NAME, configuredProviders);
        ConfigRepository repository = repositoryWithConfigs(Map.of(
                "GLOBAL/wind-alibaba_cloud.properties", Map.of("test.alibaba", "loaded"),
                "GLOBAL/wind-default.properties", Map.of("test.default", "loaded"),
                "APP/test-app.properties", Map.of("test.application", "loaded")));
        try (MockedStatic<WindClassUtils> classes = Mockito.mockStatic(WindClassUtils.class)) {
            classes.when(() -> WindClassUtils.isPresent("com.aliyuncs.IAcsClient")).thenReturn(true);

            new WindPropertySourceLoader(repository, new WindConfigCenterProperties()).loadConfigs(environment);

            Assertions.assertEquals("loaded", environment.getProperty("test.alibaba"));
            Assertions.assertNull(environment.getProperty("test.default"));
            Assertions.assertEquals("loaded", environment.getProperty("test.application"));
        }
    }

    @Test
    void testAbsentProvidersLoadDetectedProviderFromGlobalGroup() {
        MockEnvironment environment = new MockEnvironment().withProperty(SPRING_APPLICATION_NAME, "test-app");
        ConfigRepository repository = repositoryWithConfigs(Map.of(
                "GLOBAL/wind-alibaba_cloud.properties", Map.of("test.alibaba", "global"),
                "APP/test-app-alibaba_cloud.properties", Map.of("test.alibaba", "application"),
                "GLOBAL/wind-default.properties", Map.of("test.default", "loaded")));
        try (MockedStatic<WindClassUtils> classes = Mockito.mockStatic(WindClassUtils.class)) {
            classes.when(() -> WindClassUtils.isPresent("com.aliyuncs.IAcsClient")).thenReturn(true);

            new WindPropertySourceLoader(repository, new WindConfigCenterProperties()).loadConfigs(environment);

            Assertions.assertEquals("global", environment.getProperty("test.alibaba"));
            Assertions.assertNull(environment.getProperty("test.default"));
        }
    }

    @Test
    void testMiddlewareOverridesInfrastructureDefaults() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(SPRING_APPLICATION_NAME, "test-app")
                .withProperty(WIND_APP_MIDDLEWARE_TYPES, "MYSQL");
        ConfigRepository repository = repositoryWithConfigs(Map.of(
                "GLOBAL/wind-alibaba_cloud.properties", Map.of("test.endpoint", "infrastructure", "test.region", "shared-region"),
                "MYSQL/test-app-mysql.properties", Map.of("test.endpoint", "middleware")));
        try (MockedStatic<WindClassUtils> classes = Mockito.mockStatic(WindClassUtils.class)) {
            classes.when(() -> WindClassUtils.isPresent("com.aliyuncs.IAcsClient")).thenReturn(true);

            new WindPropertySourceLoader(repository, new WindConfigCenterProperties()).loadConfigs(environment);

            Assertions.assertEquals("middleware", environment.getProperty("test.endpoint"));
            Assertions.assertEquals("shared-region", environment.getProperty("test.region"));
        }
    }

    @Test
    void testLogsSelectedConfigsAndMetadataWithoutContents() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(SPRING_APPLICATION_NAME, "test-app")
                .withProperty(WIND_APP_INFRASTRUCTURE_CONFIG_NAME, "shared-infrastructure")
                .withProperty(WIND_INFRASTRUCTURE_PROVIDER_NAME, "DEFAULT,AWS")
                .withProperty(WIND_INFRASTRUCTURE_PROVIDER_GROUP, "APP")
                .withProperty(WIND_APP_MIDDLEWARE_TYPES, "MYSQL,REDIS");
        String configSecret = "test-config-secret-must-not-be-logged";
        String redissonSecret = "test-redisson-secret-must-not-be-logged";
        ConfigRepository repository = repositoryWithConfigs(Map.of(
                "GLOBAL/wind-global.properties", Map.of("test.global", "loaded"),
                "APP/shared-infrastructure-default.properties", Map.of("test.secret", configSecret),
                "APP/shared-infrastructure-aws.properties", Map.of("test.aws", "loaded")));
        Mockito.when(repository.getTextConfig(Mockito.any(ConfigDescriptor.class))).thenReturn("password: " + redissonSecret);
        Logger logger = (Logger) LoggerFactory.getLogger(WindPropertySourceLoader.class);
        Level previousLevel = logger.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.DEBUG);
        try (MockedStatic<WindClassUtils> classes = Mockito.mockStatic(WindClassUtils.class)) {
            classes.when(() -> WindClassUtils.isPresent("com.aliyuncs.IAcsClient")).thenReturn(true);
            classes.when(() -> WindClassUtils.isPresent("org.redisson.api.RedissonClient")).thenReturn(true);
            WindPropertySourceLoader loader = new WindPropertySourceLoader(repository, new WindConfigCenterProperties());

            loader.loadGlobalConfigs(environment);
            loader.loadConfigs(environment);

            Assertions.assertEquals(configSecret, environment.getProperty("test.secret"));
            Assertions.assertEquals("loaded", environment.getProperty("test.aws"));
            String infoMessages = appender.list.stream().filter(event -> event.getLevel() == Level.INFO)
                    .map(ILoggingEvent::getFormattedMessage).collect(Collectors.joining("\n"));
            Assertions.assertTrue(infoMessages.contains("application = test-app"));
            Assertions.assertTrue(infoMessages.contains("configName = shared-infrastructure"));
            Assertions.assertTrue(infoMessages.contains("providers = [DEFAULT, AWS]"));
            Assertions.assertTrue(infoMessages.contains("groups = [APP]"));
            Assertions.assertTrue(infoMessages.contains("types = [WIND"));
            Assertions.assertTrue(infoMessages.contains("MYSQL"));
            Assertions.assertTrue(infoMessages.contains("REDIS"));
            Assertions.assertTrue(infoMessages.contains("id = wind-global.properties"));
            Assertions.assertTrue(infoMessages.contains("group = GLOBAL"));
            List<String> debugMessages = appender.list.stream().filter(event -> event.getLevel() == Level.DEBUG)
                    .map(ILoggingEvent::getFormattedMessage).toList();
            String providerLog = debugMessages.stream().filter(message -> message.contains("id = shared-infrastructure-default.properties")).findFirst().orElseThrow();
            Assertions.assertTrue(providerLog.contains("group = APP"));
            Assertions.assertTrue(providerLog.contains("refreshable = true"));
            String redissonLog = debugMessages.stream().filter(message -> message.contains("id = shared-infrastructure-redisson.yaml")).findFirst().orElseThrow();
            Assertions.assertTrue(redissonLog.contains("group = REDIS"));
            Assertions.assertTrue(redissonLog.contains("refreshable = true"));
            String allMessages = appender.list.stream().map(ILoggingEvent::getFormattedMessage).collect(Collectors.joining("\n"));
            Assertions.assertFalse(allMessages.contains(configSecret));
            Assertions.assertFalse(allMessages.contains(redissonSecret));
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(previousLevel);
            appender.stop();
        }
    }

    @ParameterizedTest
    @CsvSource(value = {
            "UNSET|GLOBAL/wind-aws.properties",
            "GLOBAL|GLOBAL/aws.properties",
            "APP|APP/test-app-aws.properties",
            "TEAM|TEAM/aws.properties"
    }, delimiter = '|', nullValues = "UNSET")
    void testProviderConfigDataIdByGroup(String group, String dataId) {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(SPRING_APPLICATION_NAME, "test-app")
                .withProperty(WIND_INFRASTRUCTURE_PROVIDER_NAME, "AWS");
        if (group != null) {
            environment.setProperty(WIND_INFRASTRUCTURE_PROVIDER_GROUP, group);
        }
        ConfigRepository repository = repositoryWithConfigs(Map.of(dataId, Map.of("provider.value", "selected")));
        try (MockedStatic<WindClassUtils> classes = Mockito.mockStatic(WindClassUtils.class)) {
            new WindPropertySourceLoader(repository, new WindConfigCenterProperties()).loadConfigs(environment);

            Assertions.assertEquals("selected", environment.getProperty("provider.value"));
        }
    }

    @ParameterizedTest
    @CsvSource(value = {
            "new-prefix|old-prefix|new-prefix",
            "''|old-prefix|''",
            "UNSET|old-prefix|old-prefix",
            "UNSET|UNSET|test-app"
    }, delimiter = '|', nullValues = "UNSET")
    @SuppressWarnings("removal")
    void testInfrastructurePrefixPrecedenceKeepsApplicationAndMiddlewareNames(String currentName, String legacyName, String expectedName) {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(SPRING_APPLICATION_NAME, "test-app")
                .withProperty(WIND_INFRASTRUCTURE_PROVIDER_NAME, "AWS")
                .withProperty(WIND_INFRASTRUCTURE_PROVIDER_GROUP, "APP")
                .withProperty(WIND_APP_MIDDLEWARE_TYPES, "MYSQL")
                .withProperty("wind.mysql.name", "database");
        if (currentName != null) {
            environment.setProperty(WIND_APP_INFRASTRUCTURE_CONFIG_NAME, currentName);
        }
        if (legacyName != null) {
            environment.setProperty(WIND_MIDDLEWARE_SHARE_NAME, legacyName);
        }
        ConfigRepository repository = repositoryWithConfigs(Map.of(
                "APP/" + expectedName + "-aws.properties", Map.of("provider.value", "selected"),
                "WIND/" + expectedName + "-wind.properties", Map.of("framework.value", "selected"),
                "MYSQL/database-mysql.properties", Map.of("database.value", "selected"),
                "APP/test-app.properties", Map.of("application.value", "selected")));
        try (MockedStatic<WindClassUtils> classes = Mockito.mockStatic(WindClassUtils.class)) {
            new WindPropertySourceLoader(repository, new WindConfigCenterProperties()).loadConfigs(environment);

            Assertions.assertEquals("selected", environment.getProperty("provider.value"));
            Assertions.assertEquals("selected", environment.getProperty("framework.value"));
            Assertions.assertEquals("selected", environment.getProperty("database.value"));
            Assertions.assertEquals("selected", environment.getProperty("application.value"));
        }
    }

    /**
     * 通过最终属性值验证提供方优先于分组的遍历顺序，以及后续应用配置的覆盖关系。
     */
    @Test
    void testProviderGroupAndApplicationOverrides() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(SPRING_APPLICATION_NAME, "test-app")
                .withProperty(WIND_INFRASTRUCTURE_PROVIDER_NAME, "AWS,DEFAULT")
                .withProperty(WIND_INFRASTRUCTURE_PROVIDER_GROUP, "APP,GLOBAL");
        WindConfigCenterProperties properties = new WindConfigCenterProperties();
        properties.setSharedConfigs(List.of("shared"));
        properties.setImports(List.of(SimpleConfigDescriptor.of("override", "EXTRA")));
        ConfigRepository repository = repositoryWithConfigs(Map.of(
                "APP/test-app-aws.properties", Map.of("provider.group", "aws-app"),
                "GLOBAL/aws.properties", Map.of("provider.group", "aws-global", "provider.order", "aws-global"),
                "APP/test-app-default.properties", Map.of("provider.order", "default-app"),
                "GLOBAL/default.properties", Map.of("application.winner", "provider", "shared.winner", "provider", "extension.winner", "provider"),
                "APP/test-app.properties", Map.of("application.winner", "app", "shared.winner", "app", "extension.winner", "app"),
                "APP_SHARE/shared.properties", Map.of("shared.winner", "shared", "extension.winner", "shared"),
                "EXTRA/override.properties", Map.of("extension.winner", "extension")));
        try (MockedStatic<WindClassUtils> classes = Mockito.mockStatic(WindClassUtils.class)) {
            new WindPropertySourceLoader(repository, properties).loadConfigs(environment);

            Assertions.assertEquals("aws-global", environment.getProperty("provider.group"));
            Assertions.assertEquals("default-app", environment.getProperty("provider.order"));
            Assertions.assertEquals("app", environment.getProperty("application.winner"));
            Assertions.assertEquals("shared", environment.getProperty("shared.winner"));
            Assertions.assertEquals("extension", environment.getProperty("extension.winner"));
        }
    }

    @Test
    void testProviderContentDoesNotChangeCurrentConfigSelection() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(SPRING_APPLICATION_NAME, "test-app")
                .withProperty(WIND_INFRASTRUCTURE_PROVIDER_NAME, "AWS");
        ConfigRepository repository = repositoryWithConfigs(Map.of(
                "GLOBAL/wind-aws.properties", Map.of(WIND_APP_INFRASTRUCTURE_CONFIG_NAME, "late-prefix",
                        WIND_APP_MIDDLEWARE_TYPES, "MYSQL", WIND_APP_CONFIG_PROPERTIES_PREFIX + ".shared-configs[0]", "late-share"),
                "WIND/test-app-wind.properties", Map.of("framework.value", "initial"),
                "WIND/late-prefix-wind.properties", Map.of("framework.value", "late"),
                "MYSQL/late-prefix-mysql.properties", Map.of("unexpected.database", "loaded"),
                "APP_SHARE/late-share.properties", Map.of("unexpected.shared", "loaded")));
        try (MockedStatic<WindClassUtils> classes = Mockito.mockStatic(WindClassUtils.class)) {
            new WindPropertySourceLoader(repository, new WindConfigCenterProperties()).loadConfigs(environment);

            Assertions.assertEquals("initial", environment.getProperty("framework.value"));
            Assertions.assertEquals("late-prefix", environment.getProperty(WIND_APP_INFRASTRUCTURE_CONFIG_NAME));
            Assertions.assertEquals("MYSQL", environment.getProperty(WIND_APP_MIDDLEWARE_TYPES));
            Assertions.assertNull(environment.getProperty("unexpected.database"));
            Assertions.assertNull(environment.getProperty("unexpected.shared"));
        }
    }

    /**
     * 新键存在时完整覆盖旧键，空值也不回退；依赖自动探测的配置始终保留。
     */
    @ParameterizedTest
    @CsvSource(value = {
            "MYSQL|UNSET|true|false",
            "UNSET|OSS|false|true",
            "MYSQL|OSS|true|false",
            "MYSQL|${unresolved.legacy.middleware}|true|false",
            "''|OSS|false|false",
            "' '|OSS|false|false",
            "UNSET|UNSET|false|false"
    }, delimiter = '|', nullValues = "UNSET")
    @SuppressWarnings("deprecation")
    void testMiddlewareTypesPreferNewKeyAndPreserveDetection(String currentTypes, String legacyTypes, boolean mysqlLoaded, boolean ossLoaded) {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(SPRING_APPLICATION_NAME, "test-app")
                .withProperty(WIND_INFRASTRUCTURE_PROVIDER_NAME, "DEFAULT");
        if (currentTypes != null) {
            environment.setProperty(WIND_APP_MIDDLEWARE_TYPES, currentTypes);
        }
        if (legacyTypes != null) {
            environment.setProperty(WIND_SERVER_USED_MIDDLEWARE, legacyTypes);
        }
        ConfigRepository repository = repositoryWithConfigs(Map.of(
                "WIND/test-app-wind.properties", Map.of("middleware.wind", "loaded"),
                "REDIS/test-app-redis.properties", Map.of("middleware.redis", "loaded"),
                "MYSQL/test-app-mysql.properties", Map.of("middleware.mysql", "loaded"),
                "OSS/test-app-oss.properties", Map.of("middleware.oss", "loaded")));
        try (MockedStatic<WindClassUtils> classes = Mockito.mockStatic(WindClassUtils.class)) {
            classes.when(() -> WindClassUtils.isPresent("org.springframework.data.redis.core.Cursor")).thenReturn(true);

            new WindPropertySourceLoader(repository, new WindConfigCenterProperties()).loadConfigs(environment);

            Assertions.assertEquals("loaded", environment.getProperty("middleware.wind"));
            Assertions.assertEquals("loaded", environment.getProperty("middleware.redis"));
            Assertions.assertEquals(mysqlLoaded, environment.containsProperty("middleware.mysql"));
            Assertions.assertEquals(ossLoaded, environment.containsProperty("middleware.oss"));
        }
    }

    private ConfigRepository repositoryWithConfigs(Map<String, Map<String, Object>> configs) {
        ConfigRepository repository = Mockito.mock(ConfigRepository.class);
        Mockito.when(repository.getConfigSourceName()).thenReturn("test-config-center");
        Mockito.when(repository.getConfigs(Mockito.any(ConfigDescriptor.class))).thenAnswer(invocation -> {
            ConfigDescriptor descriptor = invocation.getArgument(0);
            String configName = descriptor.getGroup() + "/" + descriptor.getConfigId();
            Map<String, Object> values = configs.get(configName);
            if (values == null) {
                return List.of();
            }
            return List.of(new MapPropertySource(configName, values));
        });
        return repository;
    }
}
