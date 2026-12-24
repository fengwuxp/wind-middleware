# Wind 项目与文档导航

Wind 为后端服务提供工程约定、公共组件和基础设施接入能力，分别由 Middleware、Security 和 Integration 三个项目维护。选用组件时，根据它承担的问题和结果责任确定所属项目，再查看模型、执行过程及接入方式。[共同设计与应用组成](../overview.md)

## 三个项目的职责

| 项目 | 提供的能力 | Maven groupId 与 BOM |
| --- | --- | --- |
| Wind Middleware | 应用配置加载、HTTP 请求与响应处理、Trace 上下文、国际化、日志、通用工具，以及 Nacos、Sentinel、RocketMQ、ElasticJob 的集成 | `com.wind.middleware` / `wind-dependencies` |
| Wind Security | Spring Security 认证与访问控制、JWT、验证码、MFA，以及角色和权限相关接口 | `com.wind.security` / `wind-security-dependencies` |
| Wind Integration | 面向业务应用的共享能力与外部系统接入。包含资源与消息接口、供应商实现、基础设施与持久层扩展，以及指标、金额、流程和即时消息模型及执行组件 | `com.wind.integration` / `wind-integration-dependencies` |

各项目分别维护自己的组件指南。按上表选择项目后，进入 [Wind Middleware 开发者 Wiki](../README.md)、[Wind Security 开发者 Wiki](https://github.com/fengwuxp/wind-security/blob/main/docs/README.md) 或 [Wind Integration 开发者 Wiki](https://github.com/fengwuxp/wind-integration/blob/main/docs/README.md)。

三个项目当前均以 `4.1.0-SNAPSHOT` 为开发版本。Security 和 Integration 的根 POM 继承 Middleware 的父 POM，Integration 还管理 Security 依赖。使用某个具体模块时，根据其 POM 和所属 BOM 选择依赖。

支付渠道另由 [Wind Payment Plugin](https://github.com/fengwuxp/wind-payment-plugin) 提供，当前同为 `4.1.0-SNAPSHOT`，BOM 为 `com.wind.payment:wind-payment-plugin-dependencies`。它适配支付宝、微信支付的预下单、查询、退款和通知；业务订单、支付流水、幂等更新及对账由应用负责。四个项目的组合接入见[快速开始](../getting-started/quickstart.md)。

## 常见需求应该从哪里开始

| 需求 | 负责项目及入口 | 与相邻项目的关系 |
| --- | --- | --- |
| 从 Nacos 读取配置、分组和共享配置 | Middleware 的 [Nacos 配置](../guides/nacos-config.md) | 配置中的 `CRE` 表达式调用凭据 SPI，KMS 凭据实现由 Integration 提供 |
| 从请求追到线程池和下游日志 | Middleware 的 [请求追踪](../guides/request-tracing.md) | 应用和各适配组件在执行入口传递 Trace 上下文 |
| 国际化、统一响应、控制器拦截、响应脱敏 | Middleware 的 [服务端接入](../guides/web-server.md)与[国际化](../guides/i18n.md) | 当前登录用户由 Security 或应用提供，参数注入组件读取这些已存在的上下文 |
| 直接处理字符串、JSON、Map 或 DTO 的敏感字段 | Middleware 的[通用脱敏指南](../guides/data-masking.md) | HTTP 与日志使用各自的处理入口和规则注册表；独立调用无需先接入 Security |
| 用户登录、JWT、角色和权限判断 | Security 的[认证与 HTTP 授权](https://github.com/fengwuxp/wind-security/blob/main/docs/guides/authentication.md)及[功能权限与对象访问](https://github.com/fengwuxp/wind-security/blob/main/docs/guides/authorization.md) | 应用提供账号及权限数据，HTTP 错误响应可使用 Middleware 的响应模型 |
| 图片、短信、邮箱和二维码验证码 | Security 的[验证码与 MFA](https://github.com/fengwuxp/wind-security/blob/main/docs/guides/captcha-and-mfa.md) | 验证码生成、存储与校验由 Security 处理，短信或邮件的实际投递由应用接入发送器 |
| OSS 上传下载、KMS 加解密和托管凭据 | Integration 的[公共接口](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/common-apis.md)与[阿里云接入](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/alibabacloud/index.md) | 云凭据、区域、实例和供应商客户端由 Integration 的适配模块装配 |
| 邮件、钉钉等消息发送 | Integration 的[消息接口](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/common-apis.md#调用与实现装配)与[供应商适配](https://github.com/fengwuxp/wind-integration/blob/main/docs/reference/modules.md#供应商实现与-spring-装配) | 业务应用决定内容和收件人，发送器负责调用目标渠道 |
| MyBatis-Flex 查询扩展与数据隔离 | Integration 的[MyBatis-Flex 查询](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/mybatis-flex.md)与[数据隔离](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/data-isolation.md) | 业务和安全层提供可信的访问范围，持久层按配置应用查询约束 |
| 指标、金额、工作流和即时消息 | Integration 的[共享业务模型与计算](https://github.com/fengwuxp/wind-integration/blob/main/docs/reference/modules.md#共享业务模型与计算) | 按具体模块的 API 和装配要求接入 |
| API 签名校验 | Middleware 的[请求加签与验签](../guides/request-signing.md) | 应用负责访问标识和密钥来源，登录身份和角色授权继续由安全组件处理 |
| 通用加解密 | Middleware 的 [wind-crypto 模块](modules.md#通用库) | 调用云 KMS 管理的密钥时使用 Integration 的 KMS 接口与实现 |
| 统一开发约定、构建镜像和发布流程 | Middleware 的[开发规范](../development/conventions.md)及[运行与排查](../README.md#运行与排查) | 这些是团队可采用的工程实践，实际流水线和运行资源由应用团队维护 |

## 组合使用时的配置归属

### 配置中心读取 KMS 凭据

应用在 Nacos 配置中写入 `@{CRE('database','password')}`。Middleware 加载配置并解析表达式，然后调用 `WindCredentialsProvider`。采用云 KMS 时，Integration 的实现读取托管凭据并返回内容。Nacos 的 Group、Data ID 和共享规则在 Middleware 文档中维护，KMS 的凭据来源、客户端和权限配置在 Integration 文档中维护。

### 验证码与通知渠道

验证码的有效期、生成次数、验证次数和状态由 Security 管理。邮箱或手机验证码需要应用提供发送逻辑。发送端可以组合 Integration 的消息接口和具体渠道实现，渠道的地址、凭据与模板配置随该实现维护。

### 访问控制与数据隔离

角色、权限和访问判断查看 Security 的接口契约。查询条件和隔离字段如何作用于 SQL，查看 Integration 的持久层扩展。接入应用需要明确访问范围的来源，并把可信范围传给执行层。具体授权语义以业务资源所属域的规则为准。

服务开发的各主题入口见 [Wiki 首页](../README.md)。规范、最佳实践和通用工程经验在本项目维护，Security、Integration 的专属能力由各自 Wiki 维护。
