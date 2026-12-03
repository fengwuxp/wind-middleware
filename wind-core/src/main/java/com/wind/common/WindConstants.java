package com.wind.common;

/**
 * 通用常量类
 *
 * @author wuxp
 */
public final class WindConstants {

    private WindConstants() {
        throw new AssertionError();
    }

    public static final String WIND = "Wind";

    public static final String SPACE = " ";
    public static final String TAB = "\t";
    public static final String DOT = ".";
    public static final String AT = "@";
    public static final String SHARP = "#";
    public static final String EQ = "=";

    public static final String AND = "&";

    public static final String DOUBLE_DOT = "..";
    public static final String SLASH = "/";
    public static final String QUESTION_MARK = "?";
    public static final String BACKSLASH = "\\";
    public static final String EMPTY = "";
    public static final String NULL = "null";
    public static final String CR = "\r";
    public static final String LF = "\n";
    public static final String CRLF = "\r\n";
    public static final String UNDERLINE = "_";
    public static final String DASHED = "-";
    public static final String COMMA = ",";
    public static final String DELIM_START = "{";
    public static final String DELIM_END = "}";
    public static final String BRACKET_START = "[";
    public static final String BRACKET_END = "]";
    public static final String COLON = ":";
    public static final String EMPTY_JSON = "{}";
    public static final String EMPTY_JSON_ARRAY = "[]";


    public static final String DEFAULT_TEXT = "default";

    /**
     * 未知 text
     */
    public static final String UNKNOWN = "unknown";

    /**
     * 开发环境
     */
    public static final String DEV = "dev";

    /**
     * 集成测试环境
     */
    public static final String SIT = "sit";

    /**
     * 联调（稳定）环境
     */
    public static final String STABLE = "stable";

    /**
     * 用户验收测试环境
     */
    public static final String UAT = "uat";

    /**
     * 预付（灰度）环境
     */
    public static final String PRE = "pre";

    /**
     * 生产环境
     */
    public static final String PROD = "prod";

    /**
     * 应用当前激活的环境
     */
    public static final String SPRING_PROFILES_ACTIVE = "spring.profiles.active";

    /**
     * 应用名称
     */
    public static final String SPRING_APPLICATION_NAME = "spring.application.name";

    /**
     * 应用使用的中间件类型，用于选择需要加载的中间件配置。
     * 多个类型以英文逗号分隔，例如 MYSQL,REDIS,OSS。
     */
    public static final String WIND_APP_MIDDLEWARE_TYPES = "wind.app.middleware.types";

    /**
     * 旧版应用中间件类型配置，仅在新配置未设置时使用。
     *
     * @deprecated 使用 {@link #WIND_APP_MIDDLEWARE_TYPES}
     */
    @Deprecated
    public static final String WIND_SERVER_USED_MIDDLEWARE = "wind.server.use.middleware";

    /**
     * 中间件在多个应用下共享时，统一配置的配置名称
     */
    @Deprecated(forRemoval = true)
    public static final String WIND_MIDDLEWARE_SHARE_NAME = "wind.server.middleware.share.name";

    /**
     * 应用关联的基础设施配置名称，用于中间件配置及 APP 分组的基础设施配置定位。
     * 未配置时使用 spring.application.name；多个应用配置相同值时共享对应配置。
     */
    public static final String WIND_APP_INFRASTRUCTURE_CONFIG_NAME = "wind.app.infrastructure.config.name";

    /**
     * 基础设施提供商相关配置，支持配置多个，例如：多云、混合云场景
     */
    public static final String WIND_INFRASTRUCTURE_PROVIDER_NAME = "wind.infrastructure.provider.name";

    /**
     * 基础设施提供商配置所在的分组
     */
    public static final String WIND_INFRASTRUCTURE_PROVIDER_GROUP = "wind.infrastructure.provider.group";

    /**
     * Mysql 配置名称
     */
    public static final String WIND_MYSQL_NAME = "wind.mysql.name";

    /**
     * redis 配置名称
     */
    public static final String WIND_REDIS_NAME = "wind.redis.name";

    /**
     * redisson 配置 PropertySource 名称
     */
    public static final String WIND_REDISSON_PROPERTY_SOURCE_NAME = "redissonProperties";

    /**
     * redisson 配置名称
     */
    public static final String SPRING_REDISSON_CONFIG_NAME = "spring.redis.redisson.config";

    /**
     * rocketmq 配置名称
     */
    public static final String WIND_ROCKETMQ_NAME = "wind.rocketmq.name";

    /**
     * sentinel 配置名称
     */
    public static final String WIND_SENTINEL_NAME = "wind.sentinel.name";

    /**
     * elastic-job 名称
     */
    public static final String WIND_ELASTIC_JOB_NAME = "wind.elastic-job.name";

    /**
     * oss 配置名称
     */
    public static final String WIND_OSS_NAME = "wind.oss.name";

    /**
     * dynamic-tp 配置名称
     */
    public static final String WIND_DYNAMIC_TP = "wind.dynamic-tp.name";

    /**
     * redisson 名称
     */
    public static final String REDISSON_NAME = "redisson";

    /**
     * i18n 消息配置
     */
    public static final String WIND_I18N_MESSAGE_PREFIX = "wind.i18n.messages";

    /**
     * Wind Server 配置前缀
     */
    public static final String WIND_SERVER_PROPERTIES_PREFIX = "wind.server";

    /**
     * Wind Security 配置前缀
     */
    public static final String WIND_SECURITY_PROPERTIES_PREFIX = "wind.secuiry";

    /**
     * Wind Security MFA 配置前缀
     */
    public static final String WIND_SECURITY_MFA_PROPERTIES_PREFIX = WIND_SECURITY_PROPERTIES_PREFIX + ".mfa";

    public static final String ENABLED_NAME = "enabled";

    public static final String FALSE = "false";

    public static final String TRUE = "true";

    /**
     * http status 同步设置 advice
     */
    public static final String WIND_SERVER_HTTP_RESPONSE_STATUS_ADVICE = "wind.server.http-status.advice";

    /**
     * 对象脱敏 advice
     */
    public static final String WIND_SERVER_OBJECT_MASK_ADVICE = "wind.server.object-mask.advice";

    /**
     * 配置中心支持
     */
    public static final String WIND_SERVER_CONFIG_CENTER_PROPERTIES_PREFIX = "wind.server.config-center";

    /**
     * index html Filter 开启表达式
     */
    public static final String INDEX_HTML_FILTER_EXPRESSION = "wind.server.filter.index-html-filter";

    /**
     * 请求幂等性过滤器开启表达式
     */
    public static final String HTTP_REQUEST_IDEMPOTENT_FILTER_EXPRESSION = "wind.server.filter.request-idempotent-filter";

    /**
     * trace Filter 开启表达式
     */
    public static final String TRACE_FILTER_EXPRESSION = "wind.server.filter.trace-filter";

    /**
     * 控制器方法拦截配置
     */
    public static final String CONTROLLER_METHOD_ASPECT_NAME = "wind.server.controller-method-aspect";

    /**
     * 应用配置名称
     */
    public static final String GLOBAL_CONFIG_NAME = "wind-global";

    /**
     * 全局配置分组
     */
    public static final String GLOBAL_CONFIG_GROUP = "GLOBAL";

    /**
     * 应用配置分组
     */
    public static final String APP_CONFIG_GROUP = "APP";

    /**
     * 应用共享配置分组
     */
    public static final String APP_SHARE_CONFIG_GROUP = "APP_SHARE";

    /**
     * traceId 变量名称
     */
    public static final String TRACE_ID_NAME = "__traceId__";


    /**
     * spanId 变量名称
     */
    public static final String SPAND_ID_NAME = "__spanId__";

    /**
     * parentSpanId 变量名称
     */
    public static final String PARENT_SPAND_ID_NAME = "__parentSpanId__";

    /**
     * 测试标记属性名，用于标记整个上下文链路的数据属于测试数据
     */
    @Deprecated
    public static final String TRACE_TEST_DATA_CLASSIFICATION_ATTRIBUTE_NAME = "TRACE_TEST_DATA_CLASSIFICATION";

    /**
     * 租户标记属性名，用于标记整个上下文链路的数据归属的租户
     */
    public static final String ISOLATION_TENANT_ID_ATTRIBUTE_NAME = " ISOLATION_TENANT_ID";

    /**
     * 测试标记属性名，用于标记整个上下文链路的数据属于测试数据
     */
    public static final String ISOLATION_TEST_DATA_CLASSIFICATION_ATTRIBUTE_NAME = "ISOLATION_TEST_DATA_CLASSIFICATION";

    /**
     * 环境标记属性名，用于标记整个上下文链路的数据归属的环境
     */
    public static final String ISOLATION_ENV_ATTRIBUTE_NAME = "ISOLATION_ENV";

    /**
     * 工作空间标记属性名，用于标记整个上下文链路的数据归属的工作空间
     */
    public static final String ISOLATION_WORKSPACE_ID_ATTRIBUTE_NAME = "ISOLATION_WORKSPACE_ID";

    /**
     * trace id http header name
     */
    public static final String WIND_TRANCE_ID_HEADER_NAME = "Wind-Trace-Id";


    /**
     * http 请求 url 变量
     */
    public static final String HTTP_REQUEST_URL_TRACE_NAME = "requestUrl";

    /**
     * 本机 ipv4 地址
     */
    public static final String LOCALHOST_IP_V4 = "localhostIpv4";

    /**
     * 本机 ipv6 地址
     */
    public static final String LOCALHOST_IP_V6 = "localhostIpv6";

    /**
     * 中间件类型变量名称
     */
    public static final String MIDDLEWARE_MDC_VARIABLE_NAME = "__middlewareType__";

}
