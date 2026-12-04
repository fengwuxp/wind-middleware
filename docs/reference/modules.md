# 模块参考

下表中的名称是 Maven `artifactId`。除开发工具外，`groupId` 均为 `com.wind.middleware`，版本由 `wind-dependencies` BOM 管理。目录名有时与构件名不同，例如 `object-mask` 对应 `wind-object-mask`。[添加依赖](../getting-started/existing-project.md)

需要认证、验证码、OSS 或 KMS 时，参见 [Wind 三项目分工](wind-projects.md)。

## 服务端与客户端

| 构件 | 用途 | 文档或源码 |
| --- | --- | --- |
| `wind-server` | Spring Boot 服务端配置、异常响应、控制器方法拦截及国际化装配 | [服务端接入](../guides/web-server.md) |
| `wind-web` | Servlet 过滤器、请求追踪及 HTTP 工具 | [请求追踪](../guides/request-tracing.md) |
| `wind-restful` | Spring HTTP 客户端的请求签名、追踪、日志与响应处理 | [调用下游 HTTP 服务](../guides/http-clients.md) |
| `wind-retrofit` | 创建和配置 Retrofit 客户端 | [Retrofit 源码](../../wind-client/wind-retrofit/) |
| `wind-websocket` | WebSocket 会话、消息发送及连接管理接口 | [WebSocket 源码](../../wind-websocket/) |

`wind-server` 会带入 Web、追踪、脚本、脱敏等组件。已有 Spring Boot 服务接入时，应按所需功能加载配置类，HTTP 过滤器的注册方式见[请求追踪指南](../guides/request-tracing.md)。当前版本的 Web 服务启动还依赖应用提供事务管理器，见[启动常见问题](../faq.md#transaction-manager)。

## 配置、日志与中间件

| 构件 | 用途 | 文档或源码 |
| --- | --- | --- |
| `wind-config-center-core` | 配置读取、监听及配置表达式的接口与公共实现 | [配置中心接口](../../wind-config-center/core/) |
| `wind-nacos-spring-cloud-config-starter` | 在启动阶段连接 Nacos，读取和订阅配置 | [Nacos 配置](../guides/nacos-config.md) |
| `wind-tracer` | 维护 Trace 身份、上下文变量及 ScopedValue 作用域 | [请求追踪](../guides/request-tracing.md) |
| `wind-logging` | 承接文件、Kafka、分类与脱敏日志能力，提供共享变量的 MDCAdapter；由 wind-server 装配事件读取 | [接入与迁移](../../wind-logging/README.md) |
| `logback-kafka-appender` | 保留的旧日志坐标，应用可按配套依赖要求替换为 wind-logging | [原 Kafka 配置](../guides/kafka-logging.md) |
| `wind-rocketmq-spring-boot-starter` | RocketMQ 的 Spring Boot 集成、发送追踪属性及消费限流 | [消息发送与消费](../guides/rocketmq.md) · [源码](../../wind-rocketmq/) |
| `wind-elasticjob` | ElasticJob 作业注册、分片上下文和执行扩展 | [分片定时任务](../guides/scheduled-jobs.md) · [源码](../../wind-elasticjob/) |
| `wind-sentinel` | Sentinel 资源定义、规则数据源及指标扩展 | [流量控制与规则更新](../guides/flow-control.md) · [源码](../../wind-sentinel/) |

## 通用库

| 构件 | 用途 | 文档或源码 |
| --- | --- | --- |
| `wind-core` | 通用异常、分页与游标查询类型、请求签名和基础接口 | [分页与游标指南](../guides/pagination-and-cursors.md) · [核心源码](../../wind-core/) |
| `wind-common` | Spring 上下文、事务调用、国际化辅助方法及常用工具 | [异步任务与执行限制](../guides/async-tasks.md) · [公共组件源码](../../wind-common/) |
| `wind-jackson` | JSON 读写、对象转换及 Jackson 模块配置 | [调用示例](../getting-started/existing-project.md) |
| `wind-context-annotations` | 声明方法参数所需上下文变量的注解 | [参数与注解](../guides/web-server.md#注解与可注入范围) · [源码](../../context-variable/annotations/) |
| `wind-context-injection` | 按注解将上下文变量注入方法参数 | [控制器参数注入](../guides/web-server.md#控制器调用中的上下文与审计) · [源码](../../context-variable/injection/) |
| `wind-object-mask` | 字符串和对象字段的脱敏规则及输出 | [对象脱敏源码](../../object-mask/) |
| `wind-idempotent` | 幂等键存储接口、重复调用控制与结果包装 | [业务幂等](../guides/web-server.md#重试请求与已完成结果的复用) · [源码](../../wind-idempotent/) |
| `wind-sequence-core` | 数字序号、日期格式与可替换计数来源 | [生成业务序号](../guides/sequence-generation.md) · [源码](../../wind-sequence/core/) |
| `wind-sequence-jdbc` | 使用 JDBC 存储序号 | [JDBC 接入与事务](../guides/sequence-generation.md#使用-jdbc-保存共享计数) · [源码](../../wind-sequence/jdbc/) |
| `wind-crypto` | AES、PGP 加解密和密钥加载 | [加解密源码](../../wind-crypto/) |
| `wind-script` | Spring 表达式、JavaScript 执行和审计日志内容生成 | [审计记录](../guides/web-server.md#审计记录如何形成和保存) · [源码](../../wind-script/) |

## 开发工具与工程模板

以下工具的 `groupId` 为 `com.wind.tools`。

| 构件 | 用途 | 文档或源码 |
| --- | --- | --- |
| `wind-mybatis-flex-processor` | MyBatis-Flex 编译期代码生成扩展 | [注解处理器](../../tools/mybatis-flex-processor/) |
| `mybatis-flex-codegen` | MyBatis-Flex 代码生成工具 | [代码生成器](../../tools/mybatis-flex-codegen/) |
| `wind-codegen-sources-supports` | 为代码生成读取和解析 Java 源码 | [源码加载说明](../contributing.md#source-code-loading) |
| `h2-functions-for-mysql` | 在 H2 测试环境中提供部分 MySQL 函数 | [函数实现](../../tools/h2-functions-for-mysql/) |

工程模板坐标为 `com.wind.archetype:wind-archetype`，用法见[创建 Spring Boot 应用](../getting-started/quickstart.md)。
