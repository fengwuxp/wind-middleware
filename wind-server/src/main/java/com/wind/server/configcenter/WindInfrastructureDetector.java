package com.wind.server.configcenter;

import com.wind.common.enums.WindInfrastructureProvider;
import com.wind.common.enums.WindMiddlewareType;
import com.wind.common.util.WindClassUtils;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 为配置加载识别中间件依赖及基础设施提供方。
 * <p>
 * 根据类路径中的组件和进程环境变量提供候选结果，由 {@link WindPropertySourceLoader}
 * 决定加载的配置名称、分组及覆盖顺序。
 * 探测结果仅表示依赖或环境标识存在，不代表客户端已启用、认证有效或服务可达。
 *
 * @author wuxp
 * @date 2024-12-25 14:19
 **/
public final class WindInfrastructureDetector {

    private WindInfrastructureDetector() {
        throw new AssertionError();
    }

    /**
     * 根据当前类路径识别中间件类型，始终包含 Wind 框架配置类型。
     *
     * @return 本次探测得到的只读集合，按探测顺序排列
     */
    public static Set<WindMiddlewareType> getDependenciesMiddlewareTypes() {
        Set<WindMiddlewareType> result = new LinkedHashSet<>();
        result.add(WindMiddlewareType.WIND);
        if (WindClassUtils.isPresent("com.mysql.cj.jdbc.Driver")) {
            result.add(WindMiddlewareType.MYSQL);
        }
        if (WindClassUtils.isPresent("org.springframework.data.redis.core.Cursor")) {
            result.add(WindMiddlewareType.REDIS);
        }
        if (WindClassUtils.isPresent("org.apache.shardingsphere.elasticjob.api.ElasticJob")) {
            result.add(WindMiddlewareType.ELASTIC_JOB);
        }
        if (WindClassUtils.isPresent("com.wind.integration.oss.WindOssClient")) {
            result.add(WindMiddlewareType.OSS);
        }
        if (WindClassUtils.isPresent("org.apache.rocketmq.spring.core.RocketMQListener")) {
            result.add(WindMiddlewareType.ROCKETMQ);
        }
        if (WindClassUtils.isPresent("org.dromara.dynamictp.core.aware.DtpAware")) {
            result.add(WindMiddlewareType.DYNAMIC_TP);
        }
        return Collections.unmodifiableSet(result);
    }

    /**
     * 根据当前类路径和进程环境变量识别基础设施提供方候选。
     * <p>
     * 存在 {@code com.aliyuncs.IAcsClient}，或环境变量 {@code ALIBABA_CLOUD_ROLE_ARN}
     * 为非空白值时，识别为阿里云。该判断不要求完整的 OIDC 配置，也不用于确认 ACK 部署环境。
     * 探测过程不读取 Token 文件、不创建客户端或发起网络请求。
     *
     * @return 按探测顺序去重的只读提供方集合；无匹配时为空，不自动添加默认提供方
     */
    public static Set<WindInfrastructureProvider> detectInfrastructureProviders() {
        Set<WindInfrastructureProvider> result = new LinkedHashSet<>();
        boolean hasAlibabaCloudSdk = WindClassUtils.isPresent("com.aliyuncs.IAcsClient");
        boolean hasAlibabaCloudOidc = StringUtils.hasText(System.getenv("ALIBABA_CLOUD_ROLE_ARN"));
        if (hasAlibabaCloudSdk || hasAlibabaCloudOidc) {
            result.add(WindInfrastructureProvider.ALIBABA_CLOUD);
        }
        return Collections.unmodifiableSet(result);
    }

    /**
     * 检查类路径中是否存在 Redisson 客户端接口，供加载器选择 Redis 配置格式。
     *
     * @return 存在 {@code org.redisson.api.RedissonClient} 时返回 true
     */
    public static boolean useRedisson() {
        return WindClassUtils.isPresent("org.redisson.api.RedissonClient");
    }

}
