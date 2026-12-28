# Wind 项目全景与文档导航

Wind 面向 Java 后端与多端应用开发，将跨项目重复出现的运行机制、安全边界、外部连接、任务调度、资金核算与实时通信拆分为职责独立的组件项目。选用能力时，先按要解决的问题和结果责任确定所属项目，再进入对应文档查看模型、执行流程与接入方式。[共同设计与应用组成](../overview.md)

## 周天星象与项目分工

> 清风吹万，各成其性；冯虚负翼，星转青冥。  
> 风起箕宿，象列周天；律度相契，文明以止。

![Wind · 周天生态架构全景，展示多端请求、宿主装配、七个服务端项目的契约协作与新旧选型](../assets/wind-zhoutian-panorama.svg)

[查看高清 PNG](../assets/wind-zhoutian-panorama.png)

`Wind` 之本象为**风**。《庄子·齐物论》言“吹万不同，而使其自己也”，《逍遥游》言“风之积也不厚，则其负大翼也无力”——公共组件之于业务应用，正如清风吹拂万窍而不夺其本声（低侵入、默认零重型外部依赖即可本地启动，让宿主专注自身领域逻辑），又在虚拟线程与云原生运行底座上“冯虚”厚积（苏轼《前赤壁赋》“浩浩乎如冯虚御风”），将多端发起的业务调用托举入分布式运行的“青冥”深空（李白《梦游天姥吟留别》“青冥浩荡不见底”）。

进入服务端体系后，各项目取传统天文学“观象授时、辨方正位”与经典“律度相契、各守其止”的秩序意象划分边界：《史记·天官书》载“杓携龙角”，北斗**天枢**居中运转，斗柄牵引东方青龙七宿（角、亢、氐、房、心、尾、箕）之首，青龙摆尾于箕宿而鼓荡八风（《尚书·洪范》孔传言“箕星好风，毕星好雨”，《晋书·天文志上》载箕宿“主八风”）；《尚书·尧典》（传世孔传本析入《舜典》）言“在璿玑玉衡，以齐七政”，《周易·贲·彖》言“刚柔交错，天文也；文明以止，人文也”。由此，多端框架与容器镜像在入口承接调用与运行基座，**天枢**（Middleware）作为公共枢机培风托举，各服务端独立项目以周天星官作为中文展示名、各守职责躔度：

- **中文星官名**用于 README、开发者 Wiki、控制台与架构介绍，表达项目在生态中的职责边界（如“璇玑司时，玉衡司度”）。
- **英文工程标识**（仓库名、Maven `groupId` / `artifactId`、Java 包名、配置前缀与协议字段）保持稳定技术语义，不随展示名改变。

### 服务端项目体系

| 项目 | 星官名与天文取意 | 承担的核心职责 | Maven `groupId` / BOM | 状态与入口 |
| --- | --- | --- | --- | --- |
| **Wind Middleware** | **天枢**（北斗第一星，公共枢机） | 配置加载、HTTP 请求与响应、Trace 上下文、国际化、日志、脱敏、序号、幂等及 Nacos / Sentinel / RocketMQ 集成 | `com.wind.middleware` / `wind-dependencies` | 现行主力 · [天枢 Wiki](../README.md) |
| **Wind Security** | **天关**（毕宿星官，主边事与关闭） | Spring Security 认证与路由授权、JWT 签发刷新与撤销、验证码、MFA 及对象访问控制契约 | `com.wind.security` / `wind-security-dependencies` | 现行主力 · [天关 Wiki](https://github.com/fengwuxp/wind-security/blob/main/docs/README.md) |
| **Wind Integration** | **阁道**（奎宿星官，飞阁通道） | 外部云资源与通知接口及阿里云适配（OSS、KMS、邮件、钉钉）、MyBatis-Flex 查询与数据隔离、不可信输入净化、Excel、指标、金额与工作流路径组件 | `com.wind.integration` / `wind-integration-dependencies` | 现行主力 · [阁道 Wiki](https://github.com/fengwuxp/wind-integration/blob/main/docs/README.md) |
| **Wind Job** | **璇玑**（北斗二三星 / 浑仪运转，司时） | 无注册中心分布式任务调度，支持单机、静态分片、定向广播与流式游标批处理，自带管控控制台 | `com.wind.job` | 现行主力 · [璇玑仓库](https://github.com/fengwuxp/wind-job) |
| **Wind Funds** | **玉衡**（北斗第五星 / 玉衡窥管，司度） | 可嵌入宿主的资金公共底座，负责资金账户、复式记账、留置冻结、周期消费限额、双边清分与交割结算 | `com.wind.funds` | 现行主力 · [玉衡仓库](https://github.com/fengwuxp/wind-funds) |
| **Wind Socket.IO** | **河鼓**（牛宿三星，旗鼓传信，远近相应） | 面向 JDK 25 虚拟线程与 Spring Boot 4 的 Socket.IO v5 服务端、双连接器、分布式连接路由与 IM 会话领域抽象 | `com.wind.socketio` / `wind-socketio-dependencies` | 现行主力 · [河鼓仓库](https://github.com/fengwuxp/wind-socketio) |
| **Wind Payment Plugin** | **市楼**（天市垣星官，临箕宿，司市易关津） | 支付宝、微信支付的预下单、查单、退款与异步通知协议适配插件；订单、流水与账务由宿主及玉衡负责 | `com.wind.payment` / `wind-payment-plugin-dependencies` | 现行主力 · [支付渠道接入](../guides/payment-plugin.md) · [仓库](https://github.com/fengwuxp/wind-payment-plugin) |

Middleware、Security、Integration 与 Payment Plugin 当前以 `4.1.0-SNAPSHOT`（JDK 25 / Spring Boot 4.1.3）协同演进；Security 和 Integration 继承 Middleware 父 POM。Job、Funds、Socket.IO 保持各自独立演进版本与零重依赖核心契约（`core` 模块不耦合业务框架），接入时按对应项目的 BOM 或 Starter 声明依赖。多项目组合接入见[快速开始](../getting-started/quickstart.md)。

### 客户端与基础设施配套仓库

以下配套工程承担多端通信接入与容器运行基座（与服务端构成“多端起风 → 天枢托举 → 诸星分治”的完整协作链路），直接沿用英文工程名，不另授服务端星官名：

- **[wind-framework-ts](https://github.com/fengwuxp/wind-framework-ts)**：面向浏览器、Node.js、React Native、Taro 与 Playwright 的 TypeScript 客户端通信框架，提供声明式 Feign 客户端、`wind-http` 及与服务端配套的 `wind-api-signature` 请求签名。
- **[wind_framework_dart](https://github.com/fengwuxp/wind_framework_dart)**：面向 Dart / Flutter 客户端的 HTTP 通信、API 请求签名与通用工具库。
- **[wind-k8s-imags](https://github.com/fengwuxp/wind-k8s-imags)**：维护 Temurin / GraalVM Java 运行基础镜像与 Web 容器镜像构建脚本。

## 代际演进与选型路标

Wind 正在将早期重度依赖外部中间件的封装模块收敛为边界更清晰的独立项目。新服务选型与存量维护按以下边界区分：

| 场景 | 新建服务推荐选型（现行主力） | 存量维护路径（兼容保留） | 选型依据 |
| --- | --- | --- | --- |
| **分布式定时与分片任务** | **[Wind Job · 璇玑](https://github.com/fengwuxp/wind-job)**（`com.wind.job`） | Middleware `wind-elasticjob` · [分片定时任务](../guides/scheduled-jobs.md) | 璇玑基于共享关系库长轮询，无需部署 ZooKeeper，原生适配 JDK 25 虚拟线程与 Spring Boot 4；仅已绑定 ZooKeeper 的存量作业继续维护于 `wind-elasticjob` |
| **Socket.IO 实时通信与 IM** | **[Wind Socket.IO · 河鼓](https://github.com/fengwuxp/wind-socketio)**（`com.wind.socketio`） | Integration `wind-im` / Middleware `wind-websocket` · [即时消息会话](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/instant-messaging.md) | 河鼓原生实现 Socket.IO v5，支持独立 Netty 端口或复用 Servlet 端口，旨在统一替代 `netty-socketio`、`wind-websocket` 与 `wind-im` |
| **金额计算与资金账本** | **[Wind Funds · 玉衡](https://github.com/fengwuxp/wind-funds)**（账户、账本与清结算） | Integration `wind-money`（仅内存币种与金额值运算） | 纯值对象同币种算术可用 `wind-money`；凡涉及账户余额、复式分录、冻结留置、限额控制或清分结算的业务统一接入玉衡 |

## 常见需求应该从哪里开始

| 需求 | 负责项目及入口 | 与相邻项目的关系 |
| --- | --- | --- |
| 从 Nacos 读取配置、分组和共享配置 | Middleware（天枢）的 [Nacos 配置](../guides/nacos-config.md) | 配置求值器通过凭据 SPI 读取托管凭据，云 KMS 实现由 Integration 提供 |
| 从请求追到线程池和下游日志 | Middleware（天枢）的 [请求追踪](../guides/request-tracing.md) | 应用和各适配组件在执行入口传递 Trace 上下文 |
| 国际化、统一响应、控制器拦截、响应脱敏 | Middleware（天枢）的 [服务端接入](../guides/web-server.md)与[国际化](../guides/i18n.md) | 当前登录用户由 Security 或应用提供，参数注入组件读取这些已存在的上下文 |
| 直接处理字符串、协议文本、JSON、Map 或 DTO 的敏感字段 | Middleware（天枢）的[通用脱敏指南](../guides/data-masking.md) | HTTP 与日志使用各自的处理入口和规则注册表；独立调用无需先接入 Security |
| 校验不可信文本控制符、净化富文本 HTML 片段或检查资源／跳转 URI | Integration（阁道）的[输入校验与 HTML 净化](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/sanitizer.md) | 纯 Java 可直接调用；注意前端资源 URI 校验不能替代服务端出站防 SSRF |
| 上传文件真实 MIME 检测、后缀校验与对象存储上传 | 服务端校验：Middleware [上传文件类型与后缀校验](../guides/web-server.md#校验上传文件类型与后缀)；存储写入：Integration [阿里云 OSS](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/alibabacloud/oss.md#读写对象存储) | 同步回调检测内容类型并清理临时文件，可将已核实的 MIME 显式写入 OSS 标准 `Content-Type` |
| 用户登录、JWT、角色和权限判断 | Security（天关）的[认证与 HTTP 授权](https://github.com/fengwuxp/wind-security/blob/main/docs/guides/authentication.md)及[功能权限与对象访问](https://github.com/fengwuxp/wind-security/blob/main/docs/guides/authorization.md) | 应用提供账号及权限数据，HTTP 错误响应可使用 Middleware 的响应模型 |
| 图片、短信、邮箱和二维码验证码 | Security（天关）的[验证码与 MFA](https://github.com/fengwuxp/wind-security/blob/main/docs/guides/captcha-and-mfa.md) | 验证码生成、存储与校验由 Security 处理，短信或邮件的实际投递由应用接入发送器 |
| OSS 上传下载、KMS 加解密和托管凭据 | Integration（阁道）的[公共接口](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/common-apis.md)与[阿里云接入](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/alibabacloud/index.md) | 云凭据、区域、实例和供应商客户端由 Integration 的适配模块装配 |
| 邮件、钉钉等消息发送 | Integration（阁道）的[消息接口](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/common-apis.md#调用与实现装配)与[供应商适配](https://github.com/fengwuxp/wind-integration/blob/main/docs/reference/modules.md#供应商实现与-spring-装配) | 业务应用决定内容和收件人，发送器负责调用目标渠道 |
| MyBatis-Flex 查询扩展与数据隔离 | Integration（阁道）的[MyBatis-Flex 查询](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/mybatis-flex.md)与[数据隔离](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/data-isolation.md) | 业务和安全层提供可信的访问范围，持久层按配置应用查询约束 |
| 指标、金额、Excel 与工作流路径 | Integration（阁道）的[共享业务模型与计算](https://github.com/fengwuxp/wind-integration/blob/main/docs/reference/modules.md#共享业务模型与计算) | 按具体模块的 API 和装配要求接入 |
| 分布式定时、分片与游标批处理作业 | 新服务：[Wind Job · 璇玑](https://github.com/fengwuxp/wind-job)；存量 ElasticJob：Middleware [分片定时任务](../guides/scheduled-jobs.md) | 业务只依赖 `wind-job-core` 编写幂等处理器。Worker 执行分片时将 `traceId` 等写入 SLF4J MDC，结束后恢复原值。节点通信鉴权由 `WindTransportAuthenticator` 负责 |
| 实时通信、客服会话与多节点消息路由 | 新服务：[Wind Socket.IO · 河鼓](https://github.com/fengwuxp/wind-socketio)；存量 `wind-im`：Integration [即时消息会话](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/instant-messaging.md) | 宿主提供会话成员关系，按需实现消息持久化。Starter 默认接入 `wind-tracer`。宿主未自定义安全上下文仓储时，可引入 `wind-security-authentication` 并提供 `AuthenticationTokenCodecService` Bean 以复用天关令牌校验 |
| 资金账户、复式记账、限额与清结算 | Funds（玉衡）的 [wind-funds](https://github.com/fengwuxp/wind-funds) | 宿主保存业务交易单与外部渠道回执，玉衡保障借贷核平、留置守恒与账期封账 |
| 支付宝、微信支付渠道对接 | Payment Plugin（市楼）的[支付渠道接入](../guides/payment-plugin.md) | 插件处理渠道协议与通知验签；宿主维护支付单状态并衔接玉衡记账 |
| API 签名校验与多端客户端调用 | 服务端：Middleware [请求加签与验签](../guides/request-signing.md)；前端/移动端：[wind-framework-ts](https://github.com/fengwuxp/wind-framework-ts) / [wind_framework_dart](https://github.com/fengwuxp/wind_framework_dart) | 应用负责访问标识和密钥来源，登录身份和角色授权继续由安全组件处理 |
| 通用加解密 | Middleware（天枢）的 [wind-crypto 模块](modules.md#通用库) | 调用云 KMS 管理的密钥时使用 Integration 的 KMS 接口与实现 |
| 团队研发约定、镜像构建与部署流水线 | Middleware 附录区的[团队工程与交付实践](../README.md#团队工程与交付实践) | 属于团队可选工程参考，不是使用 Wind 组件的前置绑定条件 |

## 组合使用时的配置归属

### 配置中心读取 KMS 凭据

应用在 Nacos 配置中写入 `@{CRE('database','password')}`。Middleware 加载配置并解析表达式，然后调用 `WindCredentialsProvider`。采用云 KMS 时，Integration 的实现读取托管凭据并返回内容。Nacos 的 Group、Data ID 和共享规则在 Middleware 文档中维护，KMS 的凭据来源、客户端和权限配置在 Integration 文档中维护。

### 验证码与通知渠道

验证码的有效期、生成次数、验证次数和状态由 Security 管理。邮箱或手机验证码需要应用提供发送逻辑。发送端可以组合 Integration 的消息接口和具体渠道实现，渠道的地址、凭据与模板配置随该实现维护。

### 访问控制与数据隔离

角色、权限和访问判断查看 Security 的接口契约。查询条件和隔离字段如何作用于 SQL，查看 Integration 的持久层扩展。接入应用需要明确访问范围的来源，并把可信范围传给执行层。具体授权语义以业务资源所属域的规则为准。

服务开发的各主题入口见 [Wiki 首页](../README.md)。各项目的专属能力由所属仓库维护；跨项目的通用研发与运维参考集中在 Middleware Wiki 的附录区维护。
