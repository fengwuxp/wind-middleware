# Wind Middleware · 天枢 开发者 Wiki

准备创建新服务，从[快速开始](getting-started/quickstart.md)进入；已有项目按[Maven 接入](getting-started/existing-project.md)选择依赖。需要先理解整体设计、周天项目体系与新旧模块选型时，阅读[设计与应用组成](overview.md)和[项目全景与文档导航](reference/wind-projects.md)。

## 入门

- [快速开始](getting-started/quickstart.md) — 生成工程并直接启动验证 HTTP 接口，再按需接入 Nacos、日志及其他 Wind 项目。
- [本地启动与调试](getting-started/local-development.md) — 选择启动模块、配置 IDEA 参数，准备本地数据源、Nacos 配置或按需使用的外部资源。
- [Maven 依赖与版本管理](getting-started/existing-project.md) — 在现有项目中导入 BOM、添加组件依赖并调用 API。

## 功能指南

| 功能 | 内容 |
| --- | --- |
| [服务端接入](guides/web-server.md) | 一次 HTTP 请求的处理流程、响应契约、控制器增强与扩展职责 |
| [控制器参数与审计](guides/web-server.md#控制器调用中的上下文与审计) | 从可信身份注入参数，生成操作记录，接入审计存储 |
| [业务幂等](guides/web-server.md#重试请求与已完成结果的复用) | 确定业务键、保存与复用完成结果，区分通用调用和 HTTP 回放 |
| [上传文件类型与后缀校验](guides/web-server.md#校验上传文件类型与后缀) | 按文件内容与容器结构检测真实 MIME，校验后缀并在同步回调后清理临时文件 |
| [调用下游 HTTP 服务](guides/http-clients.md) | 声明式接口、客户端组装配、查询参数、响应解包与失败处理 |
| [请求加签与验签](guides/request-signing.md) | 两端账号与密钥、HMAC／RSA 协议、客户端与过滤器接线、失败排查 |
| [按字段规则隐藏敏感内容](guides/data-masking.md) | 对象字段、JSON／Map 路径、协议键值对／正则文本脱敏与限长截断，以及 HTTP 与日志入口 |
| [不可信文本、HTML 与跳转地址净化](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/sanitizer.md) | Integration（阁道）的控制符检查、HTML 实体编码、富文本白名单净化及资源／跳转 URI 校验 |
| [分页查询与游标翻页](guides/pagination-and-cursors.md) | 选择页码或游标、组织查询条件、前后翻页及总数与空结果 |
| [从配置中心加载配置启动应用](guides/nacos-config.md) | 配置模型、提供方选择、命名与共享、加载顺序、订阅与凭据 |
| [配置数据库连接池](guides/nacos-config.md#配置-hikaricp-连接池) | HikariCP 的等待、空闲回收、连接寿命与多实例连接数 |
| [请求追踪](guides/request-tracing.md) | HTTP 请求头、日志中的 traceId、线程池传播与下游调用 |
| [异步任务与执行限制](guides/async-tasks.md) | 任务提交与排队、并发和速率限制、超限结果，以及可选的动态线程池配置 |
| [事务提交后发布应用事件](guides/application-events.md) | 立即、提交后与异步投递的选择，重复事件处理及持久化职责 |
| [流量控制与规则更新](guides/flow-control.md) | Sentinel 资源、规则来源、存储刷新、阻断处理与指标观察 |
| [发送与消费 RocketMQ 消息](guides/rocketmq.md) | 消息与消费组、环境隔离、发送结果、重试和消费限流 |
| [分布式任务调度与分片作业](guides/scheduled-jobs.md) | 新服务推荐接入无注册中心的 [Wind Job · 璇玑](https://github.com/fengwuxp/wind-job)；本页维护存量 ElasticJob + ZooKeeper 接入说明 |
| [生成业务序号](guides/sequence-generation.md) | 编号格式、内存与 JDBC 计数、周期和事务边界，以及 Redis 接入入口 |
| [读取、导入与导出 Excel](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/excel.md) | Integration（阁道）的文件读写、批量导入导出、动态列与多 Sheet 渲染 |
| [实时连接与即时消息会话](https://github.com/fengwuxp/wind-socketio) | 新服务推荐接入 [Wind Socket.IO · 河鼓](https://github.com/fengwuxp/wind-socketio)；存量 `wind-im` 维护见 [Integration 即时消息指南](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/instant-messaging.md) |
| [国际化](guides/i18n.md) | 按请求语言查找消息，使用本地资源包或 Nacos 译文 |
| [应用日志与 Kafka 输出](guides/kafka-logging.md) | 日志接入、文件与 Kafka 配置、MDC 适配、脱敏及失败诊断 |
| [资金账户、复式记账与清结算](https://github.com/fengwuxp/wind-funds) | Funds（玉衡）的可嵌入资金公共能力底座；纯内存金额值运算见 Integration `wind-money` |
| [支付渠道接入](guides/payment-plugin.md) | 组合 Payment Plugin（市楼），选择商户与场景，接通支付宝／微信支付请求和通知处理 |

## 模块参考与仓库维护

- [模块参考](reference/modules.md) — 按用途查找本仓库的 Maven `artifactId` 与源码位置。
- [Wind 项目全景与文档导航](reference/wind-projects.md) — 查看周天项目体系、跨项目组合归属及新旧组件代际路标。
- [常见问题](faq.md) — 启动异常、配置未加载、追踪头缺失及译文排查。
- [开发与维护](contributing.md) — 从源码构建 Wind Middleware、运行测试、发布工程模板和维护文档。
- [源码加载工具](contributing.md#source-code-loading) — 为代码生成读取 Java 语法树。
- [镜像与 Kubernetes 示例](contributing.md#container-deployment) — 查找仓库内置部署模板和基础镜像要求。

---

<a id="团队工程与交付实践"></a>

## 附录：团队工程与交付实践（可选参考）

以下文档沉淀了团队内部的研发编码约定、容器发布流水线和独立前端工程实践，供采用相同技术栈的团队参考。**接入 Wind 后端组件不要求绑定以下 CI/CD 平台、云厂商或前端框架。**

### 研发规范与协作

- [Java 与项目开发规范](development/conventions.md) — 模块与接口、命名、模型、数据访问、数据库兼容和 IDE 约定。
- [服务职责与分层](development/service-design.md) — 基础服务、领域读写和场景编排的边界，以及何时需要拆分。
- [内网 API 分级与接入](development/internal-apis.md) — 路径等级、服务身份、验签与授权的职责和接线检查。
- [编写能验证业务结果的测试](development/testing.md) — 测试范围、上下文、H2 自定义函数、JaCoCo 覆盖率与结果核对。
- [日志编写与排障信息](development/logging.md) — 级别、消息格式、异常、敏感信息及追踪关联。
- [Git 协作与发布记录](development/git-workflow.md) — 分支分工、提交与评审、发布标签、冲突及回退。
- [Git 仓库体积与历史清理](development/git-history-maintenance.md) — 区分对象维护与历史改写，核查旧清理脚本的文件选择、备份及恢复条件。

<a id="运行与排查"></a>

### 运行、部署与诊断

- [构建与运行应用镜像](operations/container-images.md) — 可执行 JAR、构建上下文、启动参数与内存配置。
- [维护 Java 基础镜像](operations/java-base-images.md) — Temurin 与 GraalVM、运行用户、工具和网络出口（配套仓库见 [wind-k8s-imags](https://github.com/fengwuxp/wind-k8s-imags)）。
- [滚动发布与优雅下线](operations/kubernetes.md) — 模板渲染、健康探针、流量摘除和关闭过程。
- [使用云效构建与部署](operations/aliyun-devops.md) — 配置构建、镜像推送与部署任务，传递文件、镜像和环境变量。
- [启动阶段与预热](operations/startup-warmup.md) — 区分启动等待、就绪条件和实际预热，安排执行时机并验证效果。
- [监控应用状态与运行指标](operations/observability.md) — 管理端点、健康探针、Prometheus、构件信息和日志级别。
- [用 Arthas 缩小运行时问题范围](operations/troubleshooting.md) — 确认目标 JVM，观察线程和方法，结束诊断并清理增强。

### 配套前端工程实践

这些实践面向配合 Wind 服务的独立前端应用，具体构建与运行由前端工程负责；多端请求客户端与 API 签名配套库见 [wind-framework-ts](https://github.com/fengwuxp/wind-framework-ts) 与 [wind_framework_dart](https://github.com/fengwuxp/wind_framework_dart)。

- [前端开发规范](frontend/conventions.md) — 组件与样式、类型、文件命名、检查及代码审阅。
- [为不同品牌组织主题与页面](frontend/theming.md) — Umi 构建选择、浏览器配置、页面定制与服务端品牌信息。
- [发布前端资源并保留旧页面可用](frontend/deployment.md) — 新旧资源共存、云效与 OSS 实施、Nginx 缓存及发布回退。
- [Service Worker 缓存与更新](frontend/service-worker.md) — 生成与注册、缓存策略、版本接管、退出与排查。
