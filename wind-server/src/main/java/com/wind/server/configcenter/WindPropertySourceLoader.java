package com.wind.server.configcenter;

import com.wind.common.WindConstants;
import com.wind.common.enums.ConfigFileType;
import com.wind.common.enums.WindMiddlewareType;
import com.wind.common.exception.AssertUtils;
import com.wind.common.util.StringJoinSplitUtils;
import com.wind.configcenter.core.ConfigRepository;
import com.wind.configcenter.core.ConfigRepository.ConfigDescriptor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.CompositePropertySource;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.util.ObjectUtils;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static com.wind.common.WindConstants.APP_CONFIG_GROUP;
import static com.wind.common.WindConstants.GLOBAL_CONFIG_GROUP;
import static com.wind.common.WindConstants.SPRING_APPLICATION_NAME;
import static com.wind.common.WindConstants.SPRING_REDISSON_CONFIG_NAME;
import static com.wind.common.WindConstants.WIND_APP_INFRASTRUCTURE_CONFIG_NAME;
import static com.wind.common.WindConstants.WIND_APP_MIDDLEWARE_TYPES;
import static com.wind.common.WindConstants.WIND_INFRASTRUCTURE_PROVIDER_GROUP;
import static com.wind.common.WindConstants.WIND_INFRASTRUCTURE_PROVIDER_NAME;
import static com.wind.common.WindConstants.WIND_MIDDLEWARE_SHARE_NAME;
import static com.wind.common.WindConstants.WIND_REDISSON_PROPERTY_SOURCE_NAME;
import static com.wind.common.WindConstants.WIND_SERVER_USED_MIDDLEWARE;

/**
 * 配置中心配置加载器
 * 配置相关参见：https://www.yuque.com/suiyuerufeng-akjad/wind/lb2kacr9ch1l70td
 *
 * @author wuxp
 * @date 2023-10-15 12:30
 **/
@Slf4j
public record WindPropertySourceLoader(ConfigRepository repository, WindConfigCenterProperties properties) {

    /**
     * 加载全局配置
     *
     * @param environment spring environment
     */
    public void loadGlobalConfigs(ConfigurableEnvironment environment) {
        CompositePropertySource globalProperties = new CompositePropertySource(WindConstants.GLOBAL_CONFIG_NAME);
        ConfigDescriptor descriptor = ConfigDescriptor.immutable(WindConstants.GLOBAL_CONFIG_NAME, GLOBAL_CONFIG_GROUP);
        log.info("加载全局配置 id = {}, group = {}", descriptor.getConfigId(), descriptor.getGroup());
        List<PropertySource<?>> configs = repository.getConfigs(descriptor);
        configs.forEach(globalProperties::addFirstPropertySource);
        environment.getPropertySources().addLast(globalProperties);
    }

    /**
     * 加载应用、中间件配置
     *
     * @param environment spring environment
     */
    public void loadConfigs(ConfigurableEnvironment environment) {
        environment.getPropertySources().addLast(locateConfigs(environment));
    }

    private PropertySource<?> locateConfigs(Environment environment) {
        CompositePropertySource result = new CompositePropertySource(repository.getConfigSourceName());
        String applicationName = environment.getProperty(SPRING_APPLICATION_NAME);
        AssertUtils.hasText(applicationName, () -> String.format("%s must not empty", SPRING_APPLICATION_NAME));
        // 应用关联的基础设施配置名称
        String appInfrastructureName = environment.getProperty(WIND_APP_INFRASTRUCTURE_CONFIG_NAME, environment.getProperty(WIND_MIDDLEWARE_SHARE_NAME, applicationName));

        // 加载基础设施相关配置
        Set<String> providers = getInfrastructureProviders(environment);
        Set<String> providerGroups = StringJoinSplitUtils.split(environment.getProperty(WIND_INFRASTRUCTURE_PROVIDER_GROUP));
        log.info("基础设施配置 application = {}, providers = {}, groups = {}", applicationName, providers, providerGroups.isEmpty() ? Set.of(GLOBAL_CONFIG_GROUP) : providerGroups);
        for (String provider : providers) {
            if (ObjectUtils.isEmpty(providerGroups)) {
                // 未配置分组，使用 GLOBAL 分组
                loadConfigs(buildDescriptor(WindConstants.WIND.toLowerCase() + WindConstants.DASHED + provider.toLowerCase(), GLOBAL_CONFIG_GROUP), result);
            } else {
                for (String group : providerGroups) {
                    if (Objects.equals(group, APP_CONFIG_GROUP)) {
                        // 应用分组使用应用名称 + 基础设施名称
                        loadConfigs(buildDescriptor(appInfrastructureName + WindConstants.DASHED + provider.toLowerCase(), group), result);
                    } else {
                        loadConfigs(buildDescriptor(provider.toLowerCase(), group), result);
                    }
                }
            }
        }

        // 加载中间件配置
        List<WindMiddlewareType> middlewareTypes = getUsedMiddlewareTypes(environment);
        log.info("中间件配置 application = {}, configName = {}, types = {}", applicationName, appInfrastructureName, middlewareTypes);
        for (WindMiddlewareType type : middlewareTypes) {
            String name = environment.getProperty(type.getConfigName(), appInfrastructureName);
            AssertUtils.notNull(name, type.getConfigName() + " must not empty");
            if (Objects.equals(type, WindMiddlewareType.REDIS) && WindInfrastructureDetector.useRedisson()) {
                // redisson 配置支持
                loadRedissonConfig(name, result);
            } else if (Objects.equals(type, WindMiddlewareType.DYNAMIC_TP)) {
                // dynamic-tp 使用 yaml
                WindDynamicTpConfigDescriptorDetector.getConfigDescriptors(appInfrastructureName).forEach(descriptor -> loadConfigs(descriptor, result));
            } else {
                SimpleConfigDescriptor descriptor = buildDescriptor(name + WindConstants.DASHED + type.name().toLowerCase(), type.name());
                loadConfigs(descriptor, result);
            }
        }

        // 加载应用配置
        loadConfigs(buildDescriptor(applicationName, APP_CONFIG_GROUP), result);
        if (!ObjectUtils.isEmpty(properties.getAppShareConfigs())) {
            // 加载应用间的共享配置
            properties.getAppShareConfigs().forEach(name -> loadConfigs(buildDescriptor(name, WindConstants.APP_SHARE_CONFIG_GROUP), result));
        }
        if (!ObjectUtils.isEmpty(properties.getExtensionConfigs())) {
            // 加载额外的自定义配置
            properties.getExtensionConfigs().forEach(descriptor -> loadConfigs(descriptor, result));
        }
        return result;
    }

    private static Set<String> getInfrastructureProviders(Environment environment) {
        String config = environment.getProperty(WIND_INFRASTRUCTURE_PROVIDER_NAME);
        // 非空白的显式列表优先，否则使用自动探测结果。
        if (StringUtils.hasText(config)) {
            return StringJoinSplitUtils.split(config);
        }
        return WindInfrastructureDetector.detectInfrastructureProviders().stream()
                .map(Enum::name)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static List<WindMiddlewareType> getUsedMiddlewareTypes(Environment environment) {
        String config = environment.getProperty(WIND_APP_MIDDLEWARE_TYPES);
        if (config == null) {
            config = environment.getProperty(WIND_SERVER_USED_MIDDLEWARE);
        }
        List<WindMiddlewareType> result = new ArrayList<>(WindInfrastructureDetector.getDependenciesMiddlewareTypes());
        if (StringUtils.hasText(config)) {
            Set<WindMiddlewareType> middlewareTypes = StringJoinSplitUtils.splitAsEnums(config, WindMiddlewareType.class);
            result.addAll(middlewareTypes);
        }
        return result;
    }

    private SimpleConfigDescriptor buildDescriptor(String name, String group) {
        return buildDescriptor(name, group, properties.getConfigFileType());
    }

    private SimpleConfigDescriptor buildDescriptor(String name, String group, ConfigFileType fileType) {
        SimpleConfigDescriptor result = SimpleConfigDescriptor.of(name, group);
        if (result.getFileType() == null) {
            result.setFileType(fileType);
        }
        // 开启 RefreshScope 支持
        result.setRefreshable(true);
        return result;
    }

    private void loadConfigs(ConfigDescriptor descriptor, CompositePropertySource result) {
        if (log.isDebugEnabled()) {
            log.debug("加载配置 id = {}, group = {}, refreshable = {}", descriptor.getConfigId(), descriptor.getGroup(),
                    descriptor.isRefreshable());
        }
        repository.getConfigs(descriptor).forEach(result::addFirstPropertySource);
    }

    private void loadRedissonConfig(String redissonName, CompositePropertySource result) {
        if (StringUtils.hasLength(redissonName)) {
            String name = String.format("%s%s%s", redissonName, WindConstants.DASHED, WindConstants.REDISSON_NAME);
            ConfigDescriptor descriptor = ConfigDescriptor.immutable(name, WindMiddlewareType.REDIS.name(), ConfigFileType.YAML);
            if (log.isDebugEnabled()) {
                log.debug("加载 Redisson 配置 id = {}, group = {}, refreshable = {}", descriptor.getConfigId(), descriptor.getGroup(),
                        descriptor.isRefreshable());
            }
            Map<String, Object> source = Map.of(SPRING_REDISSON_CONFIG_NAME, repository.getTextConfig(descriptor));
            result.addFirstPropertySource(new MapPropertySource(WIND_REDISSON_PROPERTY_SOURCE_NAME, source));
        }
    }
}
