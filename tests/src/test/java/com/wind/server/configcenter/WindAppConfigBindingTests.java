package com.wind.server.configcenter;

import com.wind.common.enums.ConfigFileType;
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
import org.springframework.boot.SpringApplication;
import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static com.wind.common.WindConstants.SPRING_APPLICATION_NAME;
import static com.wind.common.WindConstants.WIND_APP_CONFIG_PROPERTIES_PREFIX;
import static com.wind.common.WindConstants.WIND_INFRASTRUCTURE_PROVIDER_NAME;

/**
 * 从启动事件入口验证应用配置的属性绑定及加载行为。
 */
class WindAppConfigBindingTests {

    private static final String SHARED_CONFIGS = WIND_APP_CONFIG_PROPERTIES_PREFIX + ".shared-configs";

    private static final String IMPORTS = WIND_APP_CONFIG_PROPERTIES_PREFIX + ".imports";

    @Test
    void testRetiredConfigCenterPrefixIsNotRead() {
        MockEnvironment environment = applicationEnvironment()
                .withProperty("wind.server.config-center.app-share-configs[0]", "legacy-shared")
                .withProperty("wind.server.config-center.extension-configs[0].name", "legacy-import")
                .withProperty("wind.server.config-center.extension-configs[0].group", "CUSTOM")
                .withProperty("wind.server.config-center.extension-configs[0].file-type", "PROPERTIES");
        ConfigRepository repository = repositoryWithConfigs(Map.of(
                "APP/test-app.properties", Map.of("application.value", "selected"),
                "APP_SHARE/legacy-shared.properties", Map.of("selected.shared", "legacy"),
                "CUSTOM/legacy-import.properties", Map.of("selected.import", "legacy")));

        loadApplicationConfigs(environment, repository);

        Assertions.assertEquals("selected", environment.getProperty("application.value"));
        Assertions.assertNull(environment.getProperty("selected.shared"));
        Assertions.assertNull(environment.getProperty("selected.import"));
    }

    @Test
    void testListsPreserveSharedAndImportOverrideOrder() {
        MockEnvironment environment = applicationEnvironment()
                .withProperty(SHARED_CONFIGS + "[0]", "first-shared")
                .withProperty(SHARED_CONFIGS + "[1]", "second-shared")
                .withProperty(IMPORTS + "[0].name", "first-import")
                .withProperty(IMPORTS + "[0].group", "CUSTOM")
                .withProperty(IMPORTS + "[0].file-type", "PROPERTIES")
                .withProperty(IMPORTS + "[1].name", "second-import")
                .withProperty(IMPORTS + "[1].group", "CUSTOM")
                .withProperty(IMPORTS + "[1].file-type", "PROPERTIES");
        ConfigRepository repository = repositoryWithConfigs(Map.of(
                "APP/test-app.properties", Map.of("shared.winner", "application", "import.winner", "application"),
                "APP_SHARE/first-shared.properties", Map.of("shared.winner", "first", "import.winner", "shared"),
                "APP_SHARE/second-shared.properties", Map.of("shared.winner", "second"),
                "CUSTOM/first-import.properties", Map.of("import.winner", "first"),
                "CUSTOM/second-import.properties", Map.of("import.winner", "second")));

        loadApplicationConfigs(environment, repository);

        Assertions.assertEquals("second", environment.getProperty("shared.winner"));
        Assertions.assertEquals("second", environment.getProperty("import.winner"));
    }

    @ParameterizedTest
    @CsvSource({"true,false", "false,true", "false,false"})
    void testConfigListsCanBeOmittedIndependently(boolean includeShared, boolean includeImports) {
        MockEnvironment environment = applicationEnvironment();
        if (includeShared) {
            environment.setProperty(SHARED_CONFIGS + "[0]", "shared");
        }
        if (includeImports) {
            environment.setProperty(IMPORTS + "[0].name", "imported");
            environment.setProperty(IMPORTS + "[0].group", "CUSTOM");
            environment.setProperty(IMPORTS + "[0].file-type", "PROPERTIES");
        }
        ConfigRepository repository = repositoryWithConfigs(Map.of(
                "APP/test-app.properties", Map.of("application.value", "selected"),
                "APP_SHARE/shared.properties", Map.of("selected.shared", "loaded"),
                "CUSTOM/imported.properties", Map.of("selected.import", "loaded")));

        loadApplicationConfigs(environment, repository);

        Assertions.assertEquals("selected", environment.getProperty("application.value"));
        Assertions.assertEquals(includeShared, environment.containsProperty("selected.shared"));
        Assertions.assertEquals(includeImports, environment.containsProperty("selected.import"));
    }

    @Test
    void testEmptyYamlListsKeepApplicationConfiguration() throws IOException {
        MockEnvironment environment = applicationEnvironment();
        String yaml = """
                wind:
                  app:
                    config:
                      shared-configs: []
                      imports: []
                """;
        ByteArrayResource resource = new ByteArrayResource(yaml.getBytes(StandardCharsets.UTF_8));
        new YamlPropertySourceLoader().load("empty-app-config.yml", resource).forEach(environment.getPropertySources()::addFirst);
        ConfigRepository repository = repositoryWithConfigs(Map.of(
                "APP/test-app.properties", Map.of("application.loaded", "true")));

        loadApplicationConfigs(environment, repository);

        Assertions.assertEquals("true", environment.getProperty("application.loaded"));
    }

    /**
     * 描述符的分组、标签、格式和刷新设置经真实绑定传递至配置仓库端口。
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void testImportDescriptorOptionsReachRepository(boolean refreshable) {
        MockEnvironment environment = applicationEnvironment()
                .withProperty(IMPORTS + "[0].name", "reports")
                .withProperty(IMPORTS + "[0].group", "REPORTING")
                .withProperty(IMPORTS + "[0].label", "blue")
                .withProperty(IMPORTS + "[0].file-type", "JSON")
                .withProperty(IMPORTS + "[0].refreshable", Boolean.toString(refreshable));
        ConfigRepository repository = Mockito.mock(ConfigRepository.class);
        Mockito.when(repository.getConfigSourceName()).thenReturn("test-config-center");
        AtomicReference<ConfigDescriptor> selected = new AtomicReference<>();
        Mockito.when(repository.getConfigs(Mockito.any(ConfigDescriptor.class))).thenAnswer(invocation -> {
            ConfigDescriptor descriptor = invocation.getArgument(0);
            if ("reports-blue.json".equals(descriptor.getConfigId()) && "REPORTING".equals(descriptor.getGroup())) {
                selected.set(descriptor);
                return List.of(new MapPropertySource("reports", Map.of("report.selected", "blue")));
            }
            return List.of();
        });

        loadApplicationConfigs(environment, repository);

        Assertions.assertEquals("blue", environment.getProperty("report.selected"));
        ConfigDescriptor descriptor = selected.get();
        Assertions.assertNotNull(descriptor);
        Assertions.assertEquals("reports", descriptor.getName());
        Assertions.assertEquals("REPORTING", descriptor.getGroup());
        Assertions.assertEquals("blue", descriptor.getLabel());
        Assertions.assertEquals(ConfigFileType.JSON, descriptor.getFileType());
        Assertions.assertEquals(refreshable, descriptor.isRefreshable());
    }

    private MockEnvironment applicationEnvironment() {
        return new MockEnvironment()
                .withProperty(SPRING_APPLICATION_NAME, "test-app")
                .withProperty(WIND_INFRASTRUCTURE_PROVIDER_NAME, "DEFAULT");
    }

    private void loadApplicationConfigs(MockEnvironment environment, ConfigRepository repository) {
        DefaultBootstrapContext bootstrapContext = new DefaultBootstrapContext();
        bootstrapContext.register(ConfigRepository.class, context -> repository);
        SpringApplication application = new SpringApplication(WindAppConfigBindingTests.class);
        ApplicationEnvironmentPreparedEvent event = new ApplicationEnvironmentPreparedEvent(bootstrapContext, application, new String[0], environment);
        try (MockedStatic<WindClassUtils> classes = Mockito.mockStatic(WindClassUtils.class)) {
            new WindPropertySourceInitializer().onApplicationEvent(event);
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
