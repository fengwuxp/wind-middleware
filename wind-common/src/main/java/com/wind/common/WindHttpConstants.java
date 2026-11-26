package com.wind.common;

/**
 * http 相关常量
 *
 * @author wuxp
 * @date 2023-10-18 22:08
 **/
public final class WindHttpConstants {

    private WindHttpConstants() {
        throw new AssertionError();
    }

    /**
     * http request 来源 ip
     */
    public static final String HTTP_REQUEST_IP_ATTRIBUTE_NAME = "requestSourceIp";

    /**
     * http request 来源 host
     */
    public static final String HTTP_REQUEST_HOST_ATTRIBUTE_NAME = "requestSourceHost";

    /**
     * http request 来源 referer
     */
    public static final String HTTP_REQUEST_REFERER_ATTRIBUTE_NAME = "requestSourceReferer";

    /**
     * http request 请求 user-agent
     */
    public static final String HTTP_REQUEST_USER_AGENT_ATTRIBUTE_NAME = "userAgent";

    /**
     * api 请求账号
     */
    public static final String API_SECRET_ACCOUNT_ATTRIBUTE_NAME = "Wind-Attribute-Api-Secret-Account";

    /**
     * http request Host header name
     */
    public static final String HTTP_HOST_HEADER_NAME = "Host";

    /**
     * http request Referer header name
     */
    public static final String HTTP_REFERER_HEADER_NAME = "Referer";

    /**
     * http request User-Agent header name
     */
    public static final String HTTP_USER_AGENT_HEADER_NAME = "User-Agent";

    /**
     * http request client id header name
     */
    public static final String HTTP_REQUEST_CLIENT_ID_HEADER_NAME = "Wind-Device-Id";

    /**
     * http request client device type header name
     */
    public static final String HTTP_REQUEST_CLIENT_DEVICE_TYPE_HEADER_NAME = "Wind-Device-Type";

    /**
     * http request Idempotent header name
     */
    public static final String HTTP_REQUEST_IDEMPOTENT_HEADER_NAME = "Wind-Idempotent-Key";

    /**
     * http request client timezone header name
     */
    public static final String HTTP_REQUEST_CLIENT_TIMEZONE_HEADER_NAME = "Wind-Client-Timezone";

    /**
     * http request Idempotent result attribute name
     */
    public static final String HTTP_REQUEST_IDEMPOTENT_RESULT_ATTRIBUTE_NAME = "http-request-idempotent-result";

    /**
     * http request Idempotent execute prefix, 业务侧可以根据该前缀进行额外的处理
     */
    public static final String HTTP_REQUEST_IDEMPOTENT_EXECUTE_PREFIX = "Wind-Http@";

    /**
     * 匹配所有路径的 pattern
     */
    public static final String ALL_PATH_PATTERN = "/**";

    /**
     * 链路追踪 用户ID 属性名称
     */
    public static final String TRACE_USER_ID_ATTRIBUTE_NAME = "userId";

    /**
     * 链路追踪 租户 ID 属性名称
     */
    public static final String TRACE_TENANT_ID_NAME_ATTRIBUTE_NAME = "tenantId";

    /**
     * 链路追踪 租户名称属性名称
     */
    public static final String TRACE_TENANT_NAME_ATTRIBUTE_NAME = "tenant";

    /**
     * api token bearer prefix
     *
     * @see <a href="https://datatracker.ietf.org/doc/html/rfc6750 "> The OAuth 2.0 Authorization Framework: Bearer Token Usage</a>
     */
    public static final String API_TOKEN_BEARER_PREFIX = "Bearer ";

    /**
     * 请求异常日志输出标记
     */
    public static String getRequestExceptionLogOutputMarkerAttributeName(Throwable throwable) {
        return String.format("%s-Log-Output-Marker", throwable.getClass().getName());
    }
}
