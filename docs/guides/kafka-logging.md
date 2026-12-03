# 应用日志与 Kafka 输出

服务日志需要同时满足本地排障和集中查询。`logback-kafka-appender` 接收 Logback 事件，按配置把同一事件输出到控制台、滚动文件和 Kafka。Kafka 中的 JSON 消息包含应用名、级别、正文和追踪字段，日志平台消费后可以写入 Elasticsearch，供 Kibana 检索。

本页保留旧 `logback-kafka-appender` 的接入与配置参考；当前分支另提供 `wind-logging`，用于接入新的 Trace 日志上下文读取方式。两者包含重名类和 XML 资源，应用只选择一个实现 JAR。迁移条件见下文；业务日志内容和异常记录方式见[日志编写规范](../development/logging.md)。

## 一条日志如何输出

业务代码通过 SLF4J 生成日志事件，事件带有 logger、级别、消息模板、参数、异常和 MDC 值。Wind 的配套 Logback 配置决定事件进入哪些 appender，以及每种输出的格式。

```text
业务代码 / 中间件调用 SLF4J
             ↓
   Logback 事件与可用的上下文字段
             ↓
      profile 选择输出
             ├── 控制台 appender → 文本
             ├── 文件 appender   → 文本与滚动文件
             └── Kafka appender  → JSON → Kafka topic → 日志平台
```

内置 profile 使用异步 appender，把事件分别交给控制台、普通日志文件、错误日志文件和 Kafka 输出。各个输出独立处理事件，Kafka 消费端需要自己安排订阅、索引字段、检索权限和保留策略。本地滚动文件的保留范围由 Logback 配置决定。

日志里记录哪些业务信息由应用选择，Trace 模块负责请求作用域与上下文传播，日志适配层负责让事件读取这些值。部署环境提供 Kafka 地址与 topic，日志平台负责接收后的存储和查询。[请求追踪](request-tracing.md) · [旧组件输出配置](../../logback-kafka-appender/src/main/resources/com/wind/logging/logback/app-appender.xml)

### 消息脱敏发生在哪里

`wind.xml` 将 `%msg` 配置为 `MaskingMessageConverter`。当 `log.info("客户 {}", customer)` 传入带脱敏规则的对象时，转换器先处理对象参数，再把结果填进消息模板。规则可以通过 `@Sensitive` 声明，或注册到 `MaskingMessageConverter.LOG_MASK_RULE_REGISTRY`。这个注册表用于日志输出，HTTP 响应脱敏使用另一个注册表。

已经拼成 String 的消息只会按原文输出，MDC 字段和异常堆栈也分别由各自的编码配置处理。转换器处理对象参数失败时会回退到原始格式化消息，因此应用仍需选择适合写入日志的内容。[消息转换器](../../logback-kafka-appender/src/main/java/com/wind/logging/logback/mask/MaskingMessageConverter.java) · [对象脱敏规则](../../object-mask/src/main/java/com/wind/mask/MaskRuleRegistry.java)

### 文本与 JSON 使用同一份追踪信息

控制台和文件 pattern 从事件可见的 MDC 数据读取 `traceId`。Kafka 编码器将它写成 `A-TraceId`，并保留 `spanId`、`parentSpanId`、应用名、线程、请求来源和消息正文等字段。因此用 HTTP 响应头的 `Wind-Trace-Id` 检索集中日志时，对应的是 `A-TraceId` 字段。

当前默认 Trace 使用 ScopedValue，共享变量不会自动复制到原生 `org.slf4j.MDC`。显式引入 `wind-logging` 且使用当前 `wind-server`、Logback 时，启动监听器在 Boot 日志初始化后安装事件读取适配器，将 Trace 变量与原生 MDC 合并。只有旧日志组件时不会启用这条接入；单看 `MDC.get("traceId")` 为空，也不能判断最终日志是否缺少追踪字段。用实际输出验证，线程间传播按[请求追踪手册](request-tracing.md)处理。[日志接入监听器](../../wind-server/src/main/java/com/wind/server/logging/WindLoggingApplicationListener.java)

## 在 Spring Boot 中启用输出

以下步骤适用于使用 Logback 的 Spring Boot 应用。先配置 Wind BOM，并准备应用能够连接的 Kafka 地址和可写的 topic。示例使用 `catalog-logs`。[Maven 依赖配置](../getting-started/existing-project.md)

### 添加日志组件

在启动模块的 `pom.xml` 中添加下面两个依赖。第一个提供 Wind 的 appender 和 XML 配置，第二个提供 JSON 编码器和异步 appender。版本由 Wind BOM 管理。

```xml
<dependency>
    <groupId>com.wind.middleware</groupId>
    <artifactId>logback-kafka-appender</artifactId>
</dependency>
<dependency>
    <groupId>net.logstash.logback</groupId>
    <artifactId>logstash-logback-encoder</artifactId>
</dependency>
```

使用当前分支的新 Trace 日志接入时，将第一个依赖替换为 `com.wind.middleware:wind-logging`，并排除其他依赖传递带入的旧 `logback-kafka-appender`。JSON 编码器可继续显式声明；所选版本是否已传递提供它，以该版本的实际依赖树为准。`wind-server` 对新日志模块是可选依赖，不能仅依赖 `wind-server` 就假定已引入。完成替换后核对实际 JAR、XML 来源以及文本和 Kafka 输出，避免两个实现靠 classpath 顺序互相覆盖。

### 配置 Logback

在启动模块的 `src/main/resources/logback-spring.xml` 中放入下面的内容。Wind 模板已经带有这个文件，补齐依赖即可使用。已有自定义 Logback 配置的服务，先核对现有的 root logger 和 appender，再合并需要的配置。

```xml
<?xml version="1.0" encoding="UTF-8"?>
<configuration>
    <include resource="com/wind/logging/logback/wind.xml"/>
    <include resource="com/wind/logging/logback/profiles/logback-${SPRING_PROFILES_ACTIVE}.xml"/>
</configuration>
```

第二个 include 按 `spring.profiles.active` 的完整值选择文件。内置配置支持 `dev`、`sit`、`pre`、`prod` 四个单独的值。使用其他名称或同时启用多个 profile 时，把第二个 include 改成自己要使用的具体文件，例如 `com/wind/logging/logback/profiles/logback-dev.xml`。[内置 profile 配置](../../logback-kafka-appender/src/main/resources/com/wind/logging/logback/profiles)

### 设置 Kafka 地址和 topic

将 Kafka 地址和 topic 放在 JVM 启动参数中，IDE 中填写到 VM options。日志初始化时就会用到这两个值，不能依赖后续加载的应用配置或 Nacos 配置。下面的地址替换成自己的 broker 地址，topic 填写最终名称。

```sh
java -Dspring.application.name=catalog \
     -Dspring.profiles.active=dev \
     -Dspring.kafka.log.bootstrap-servers=127.0.0.1:9092 \
     -Dspring.kafka.log.topic=catalog-logs \
     -jar catalog.jar
```

`KafkaAppenderConfig` 的补取逻辑先读同名 JVM 系统属性，再读同名环境变量；这里不做大写下划线转换，也不展开 `${spring.application.name}`。部署工具使用环境变量管理参数时，可在启动命令中写 `-Dspring.kafka.log.bootstrap-servers="$KAFKA_LOG_SERVERS" -Dspring.kafka.log.topic="$KAFKA_LOG_TOPIC"`，由 shell 传入实际值。[参数读取实现](../../logback-kafka-appender/src/main/java/com/wind/logging/logback/kafka/KafkaAppenderConfig.java)

启动应用后，在业务方法里输出一条容易辨认的 INFO 日志，例如 `日志接入检查 catalog-01`。同一条正文应出现在控制台和 `${user.home}/logs/catalog/catalog.log` 中。消费 `catalog-logs` 时，应找到包含这条正文的 JSON 消息，其中 `appName` 为 `catalog`，`message` 为日志正文。

三种输出的出现时间由各自的异步处理决定。确认 Kafka 发送时，应实际消费 topic 检查消息。[Kafka 消息字段与生产者参数](../../logback-kafka-appender/src/main/resources/com/wind/logging/logback/kafka-appender.xml)

## 本地只输出控制台和文件

本地运行时，可以通过 JVM 参数关闭 Kafka 发送。将参数放在 `-jar` 前，JAR 名替换成应用的可执行包。

```sh
java -Dspring.logging.logback.kafka-appender.enabled=false -jar catalog.jar
```

IDE 运行配置中把同一项 `-D` 参数填入 VM options。再次启用 Kafka 时移除该参数并重启。

## 输出参数与保留范围

| 配置 | 默认值 | 用途 |
| --- | --- | --- |
| `logging.file.path` | `${user.home}/logs/${spring.application.name}` | 普通和错误日志文件所在目录 |
| `spring.kafka.log.bootstrap-servers` | JVM 启动时提供 | Kafka broker 地址 |
| `spring.kafka.log.topic` | JVM 启动时提供 | 日志消息目标 topic，填写最终值 |
| `spring.kafka.log.acks` | `all` | Kafka 生产者的确认方式 |
| `spring.kafka.log.retries` | `3` | 生产者重试参数 |
| `spring.kafka.log.compression.type` | `zstd` | 消息压缩方式 |
| `spring.kafka.log.batch-size` | `32768` | 批量发送大小 |
| `spring.kafka.log.linger.ms` | `10` | 批量发送等待时间 |

旧组件的 `wind.xml` 将单个日志文件上限设为 10 MB，按天和大小滚动，最多保留 30 个历史时间段，总大小上限为 20 GB。普通日志与错误日志各自使用这套滚动配置，错误事件也可能同时进入普通文件。应用若使用新日志模块或自定义保留要求，以实际加载版本的 XML 和覆盖属性为准。Kafka topic 的保留时间和日志平台的索引生命周期由各自服务配置。[旧组件滚动规则](../../logback-kafka-appender/src/main/resources/com/wind/logging/logback/app-appender.xml) · [旧组件日志属性](../../logback-kafka-appender/src/main/resources/com/wind/logging/logback/wind.xml)

Kafka 发送采用异步策略。发送失败时会调用 appender 内配置的失败回调，默认 XML 没有为该回调挂接额外的输出。控制台和文件仍按各自的输出链处理事件，模块没有从本地文件重新投递 Kafka 的流程。需要补投日志时，由采集或日志平台安排。[发送策略](../../logback-kafka-appender/src/main/java/com/wind/logging/logback/kafka/delivery/AsynchronousDeliveryStrategy.java) · [Kafka appender](../../logback-kafka-appender/src/main/java/com/wind/logging/logback/kafka/KafkaAppender.java)

本模块 fork 自 [danielwegener/logback-kafka-appender](https://github.com/danielwegener/logback-kafka-appender)。

[返回 Wiki](../README.md)
