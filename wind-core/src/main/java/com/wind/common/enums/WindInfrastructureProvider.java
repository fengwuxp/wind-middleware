package com.wind.common.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 基础设施配置的提供方标识，包含默认／自建基础设施和各云服务商。
 * <p>
 * 用于组织和选择配置。同一提供方的配置可按应用、应用共享组或全局范围维护，
 * 多个提供方的配置可组合使用，以支持多云、混合云场景。
 * <p>
 * 本枚举仅提供标识和描述，不限定部署位置或具体账号、地域、资源实例。
 * 配置加载及客户端装配由对应组件负责。
 *
 * @author wuxp
 * @date 2026-11-26 10:22
 **/
@AllArgsConstructor
@Getter
public enum WindInfrastructureProvider implements DescriptiveEnum {

    // 国内云服务商
    ALIBABA_CLOUD("阿里云"),

    TENCENT_CLOUD("腾讯云"),

    HUAWEI_CLOUD("华为云"),

    BAIDU_CLOUD("百度智能云"),

    VOLCENGINE("火山引擎"),

    QINIU_CLOUD("七牛云"),

    INSPUR_CLOUD("浪潮云"),

    // 国际云服务商
    AWS("亚马逊云科技"),

    GOOGLE_CLOUD("谷歌云"),

    AZURE("微软 Azure"),

    ORACLE_CLOUD("甲骨文云"),

    IBM_CLOUD("IBM 云"),

    /**
     * 默认基础设施，适用于自建、企业内部平台或未单独区分云服务商的配置，
     * 包括云服务器上自行部署运维的基础设施；不作为其他提供方加载失败时的自动兜底。
     */
    DEFAULT("默认基础设施");

    /**
     * 描述
     */
    private final String desc;
}
