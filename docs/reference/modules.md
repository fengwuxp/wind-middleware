# 模块参考

下表中的名称是 Maven `artifactId`。除开发工具外，`groupId` 均为 `com.wind.middleware`，版本由 `wind-dependencies` BOM 管理。目录名有时与构件名不同，例如 `object-mask` 对应 `wind-object-mask`。[添加依赖](../getting-started/existing-project.md)

需要认证、云资源、分布式调度、资金账本或实时通信时，参见 [Wind 项目全景与文档导航](wind-projects.md)。

## 服务端与客户端

| 构件 | 用途 | 文档或源码 |
| --- | --- | --- |
| `wind-server` | Spring Boot 服务端配置、异常响应、控制器方法拦截及国际化装配 | [服务端接入](../guides/web-server.md) |
| `wind-web` | Servlet 过滤器、请求追踪、上传文件类型与后缀校验及 HTTP 工具 | [请求追踪](../guides/request-tracing.md) · [上传校验](../guides/web-server.md#校验上传文件类型与后缀) |
| `wind-restful` | Spring HTTP 客户端的请求签名、追踪、日志与响应处理 | [调用下游 HTTP 服务](../guides/http-clients.md) |
| `wind-retrofit` | 创建和配置 Retrofit 客户端 | [Retrofit 源码](../../wind-client/wind-retrofit/) |
| `wind-websocket` | WebSocket 会话、消息发送及连接管理接口（存量维护；新实时通信服务推荐使用 [Wind Socket.IO · 河鼓](https://github.com/fengwuxp/wind-socketio)） | [WebSocket 源码](../../wind-websocket/) |

`wind-server` 会带入 Web、追踪、脚本、脱敏等组件。已有 Spring Boot 服务接入时，应按所需功能加载配置类，HTTP 过滤器的注册方式见[请求追踪指南](../guides/request-tracing.md)。应用仅在使用数据库事务或调用 `SpringProgrammaticTransactions` 时才需提供 `PlatformTransactionManager`，见[常见问题](../faq.md#transaction-manager)。

## 配置、日志与中间件

| 构件 | 用途 | 文档或源码 |
| --- | --- | --- |
| `wind-config-center-core` | 配置读取、监听及配置表达式的接口与公共实现 | [配置中心接口](../../wind-config-center/core/) |
| `wind-nacos-spring-cloud-config-starter` | 在启动阶段连接 Nacos，读取和订阅配置 | [Nacos 配置](../guides/nacos-config.md) |
| `wind-tracer` | 维护 Trace 身份、上下文变量及 ScopedValue 作用域 | [请求追踪](../guides/request-tracing.md) |
| `wind-logging` | 承接文件、Kafka、分类与脱敏日志能力，提供共享变量的 MDCAdapter；由 wind-server 装配事件读取 | [接入与迁移](../guides/kafka-logging.md) |
| `wind-rocketmq-spring-boot-starter` | RocketMQ 的 Spring Boot 集成、发送追踪属性及消费限流 | [消息发送与消费](../guides/rocketmq.md) · [源码](../../wind-rocketmq/) |
| `wind-elasticjob` | ElasticJob 作业注册、分片上下文和执行扩展（存量维护；新服务推荐使用 [Wind Job · 璇玑](https://github.com/fengwuxp/wind-job)） | [分片定时任务](../guides/scheduled-jobs.md) · [源码](../../wind-elasticjob/) |
| `wind-sentinel` | Sentinel 资源定义、规则数据源及指标扩展 | [流量控制与规则更新](../guides/flow-control.md) · [源码](../../wind-sentinel/) |

## 通用库

| 构件 | 用途 | 文档或源码 |
| --- | --- | --- |
| `wind-core` | 通用异常、分页与游标查询类型、请求签名、安全文本限长截断和基础接口 | [分页与游标指南](../guides/pagination-and-cursors.md) · [协议文本限长](../guides/data-masking.md#协议文本脱敏与安全限长) · [核心源码](../../wind-core/) |
| `wind-common` | Spring 上下文、事务调用与事件发布、锁、文件内容 MIME 识别、国际化辅助方法及常用工具 | [异步任务与执行限制](../guides/async-tasks.md) · [应用事件](../guides/application-events.md) · [上传内容识别](../guides/web-server.md#校验上传文件类型与后缀) · [公共组件源码](../../wind-common/) |
| `wind-jackson` | JSON 读写、对象转换及 Jackson 模块配置 | [调用示例](../getting-started/existing-project.md) |
| `wind-context-annotations` | 声明方法参数所需上下文变量的注解 | [参数与注解](../guides/web-server.md#注解与可注入范围) · [源码](../../context-variable/annotations/) |
| `wind-context-injection` | 按注解将上下文变量注入方法参数 | [控制器参数注入](../guides/web-server.md#控制器调用中的上下文与审计) · [源码](../../context-variable/injection/) |
| `wind-object-mask` | 字符串、协议键值对／正则片段和对象字段的脱敏规则及输出 | [字段规则与使用方式](../guides/data-masking.md) · [源码](../../object-mask/) |
| `wind-idempotent` | 幂等键存储接口、重复调用控制与结果包装 | [业务幂等](../guides/web-server.md#重试请求与已完成结果的复用) · [源码](../../wind-idempotent/) |
| `wind-sequence-core` | 数字序号、日期格式与可替换计数来源 | [生成业务序号](../guides/sequence-generation.md) · [源码](../../wind-sequence/core/) |
| `wind-sequence-jdbc` | 使用 JDBC 存储序号 | [JDBC 接入与事务](../guides/sequence-generation.md#使用-jdbc-保存共享计数) · [源码](../../wind-sequence/jdbc/) |
| `wind-crypto` | AES、PGP 加解密和密钥加载 | [加解密源码](../../wind-crypto/) |
| `wind-script` | 将条件描述转为 SpEL、表达式求值、JavaScript 执行和审计日志内容生成 | [审计记录](../guides/web-server.md#审计记录如何形成和保存) · [源码](../../wind-script/) |

业务异常由 `wind-core` 的 `ExceptionCode` 表达错误码，`BaseException` 携带编码、消息及日志级别，`DefaultExceptionCode` 提供通用编码；可用枚举实现应用自己的编码。`AssertUtils` 用于参数或业务前置条件的断言。HTTP 状态和错误响应如何转换，见[异常怎样转成响应](../guides/web-server.md#异常怎样转成响应)，不按 Java 包名推断 Maven 归属。

JavaScript 执行使用 Javet。`wind-script` 对各平台 Javet 构件声明为可选依赖，使用这项能力时需按运行系统与架构选择相应构件；仅使用 SpEL 或审计模板不要求启用 JavaScript。当前依赖与入口见[模块 POM](../../wind-script/pom.xml)和[JavaScript 执行器](../../wind-script/src/main/java/com/wind/script/javet/JavaScriptExecutor.java)。

### 将请求数据传给可信函数或模板

函数、polyfill、表达式和模板由应用提供。请求中的文本通过函数实参或 SpEL 变量传递，保留原文。下面两次调用都得到 `备注：金额 {#amount}`。

```java
String note = "金额 {#amount}";
String message = JavaScriptExecutor.executeFunctionUseClosure(
        "value => '备注：' + value", note);
String rendered = SpringExpressionEvaluator.TEMPLATE.eval(
        "备注：{#note}", Map.of("note", note));
```

[JavaScript 执行器](../../wind-script/src/main/java/com/wind/script/javet/JavaScriptExecutor.java)将参数作为 V8 值传入。字符按单字符字符串处理，`null` 保留在原参数位置，对象按 JSON 传递。普通入口不注册 Java 回调。确需调用 Java 时，使用 `executeFunctionSupportJavaUseClosure` 并仅开放函数所需的方法。

[SpEL 求值器](../../wind-script/src/main/java/com/wind/script/spring/SpringExpressionEvaluator.java)的安全模式限制方法解析。`setSecurityMode` 会影响其他调用，不能按请求切换。普通文本检查通过也不能把输入用作函数源码、表达式或模板。

## 开发工具与工程模板

以下工具的 `groupId` 为 `com.wind.tools`。

| 构件 | 用途 | 文档或源码 |
| --- | --- | --- |
| `mybatis-flex-codegen` | MyBatis-Flex 代码生成工具 | [代码生成器](../../tools/mybatis-flex-codegen/) |
| `wind-codegen-sources-supports` | 为代码生成读取和解析 Java 源码 | [源码加载说明](../contributing.md#source-code-loading) |
| `h2-functions-for-mysql` | 在 H2 测试环境中提供部分 MySQL 函数 | [函数实现](../../tools/h2-functions-for-mysql/) |

工程模板坐标为 `com.wind.archetype:wind-archetype`，用法见[创建 Spring Boot 应用](../getting-started/quickstart.md)。
