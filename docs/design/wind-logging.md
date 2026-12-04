# Wind Logging 迁移详细设计与兼容基线

版本：v0.9；日期：2026-12-02；状态：MDC、脱敏及文件属性覆盖修复完成，HTTP userAgent链路已补验证，最新定向回归209项通过；性能和线程边界见 [评审报告](wind-logging-performance.md)，证据见 [实施记录](wind-logging-progress.md)。

当前状态说明：此前对 wind-tracer 生产源码和 object-mask 的改动已按用户要求回滚。本文及实施记录中的旧测试结果只证明当时版本，不能作为当前 MDC 同步、脱敏增强或运行依赖完全无 Spring 的证据。本轮 MDC 以 5.2 的最新契约为准，不恢复已回滚实现。

本文的设计顺序是：现有能力与用法 → 配置和扩展契约 → 新模块承接位置 → 验证。新 `wind-logging` 必须直接支持现有用法，不能仅以“旧库还能继续使用”代替新模块的兼容性。用户已授权团队实施与阶段审查；不自动提交或发布。

2026-12-04 更新：旧 `logback-kafka-appender` 模块及父 POM/BOM 坐标已移除，当前日志制品统一使用 `wind-logging`。下文基线文件数量、摘要和历史验证保留用于追溯，不代表旧模块仍在仓库。

## 一、需求背景

### 1.1 目标来源与当前事实

将现有 `logback-kafka-appender` 发展为 Wind 的日志接入层，业务继续使用 SLF4J。现阶段只新建一个普通 JAR `wind-logging`，按包组织实现；`WindMDCAdapter` 放在该模块，Spring 接入装配放在现有 `wind-server`。首版实现 Logback，Log4j2 只保留后续适配空间。非 Spring 使用目标与当前依赖验证状态分别记录，不以无需 Spring 容器推定没有 Spring 运行依赖。

迁移后的新模块必须承接应用/中间件分类、控制台/文件/Kafka、对象脱敏、全部旧 XML 组合、自定义 Encoder、策略、子类及失败 Appender。内部优化不能成为删除现有能力或更改默认配置的理由。

当前结构已核对 13 个生产 Java 文件、10 个生产 XML、模块 POM、1 个测试类及其测试 XML、仓库内脚手架/BOM/测试消费者，以及相关本地依赖源码。该范围覆盖本模块文件，不证明所有外部应用已验证。

基线 HEAD：`bd2a14e32ab52a51f0b7d9fc7c2b8ede0e8b41a3`。模块 `pom.xml + src/**` 文件按相对路径排序后，对“路径、零字节、文件内容、零字节”依次计算的 SHA-256 为 `2b9dcb0548119e349aca3ef96504f83dd546c6a889be9d59f114c5ea16aa9c2f`。实施前重新核对当前文件，不能把此摘要当作未来源码不变的保证。

### 1.2 设计依据

| 依据 | 内容 |
| --- | --- |
| [模块 POM](../../wind-logging/pom.xml) | 坐标、直接依赖及 provided 范围 |
| [KafkaAppenderConfig](../../wind-logging/src/main/java/com/wind/logging/logback/kafka/KafkaAppenderConfig.java)、[KafkaAppender](../../wind-logging/src/main/java/com/wind/logging/logback/kafka/KafkaAppender.java) | 公共/protected 契约、配置、发送和生命周期 |
| [主资源目录](../../wind-logging/src/main/resources/com/wind/logging/logback) | 全部 XML 与属性、路由、格式 |
| [当前日志使用指南](../guides/kafka-logging.md) | 依赖、两个 include、JVM 配置与规则注册用法；结论同时核对源码 |
| [脚手架配置](../../wind-archetype/bootstrap/src/main/resources/logback-spring.xml)、[聚合测试 POM](../../tests/pom.xml)、[BOM](../../wind-dependencies/pom.xml) | 仓库内真实消费者 |
| [WindTracer](../../wind-tracer/src/main/java/com/wind/trace/WindTracer.java)、[日志读取适配器](../../wind-server/src/main/java/com/wind/server/logging/WindTraceLogbackMdcAdapter.java) | 当前 Scope 与 MDC 的责任和限制 |
| 本地 Boot 4.1.0、Logback 1.5.34、logstash encoder 8.1 源码/资源 | 原 XML 依赖的默认转换器、字符集及异步行为 |

## 二、目标与边界

### 2.1 兼容成功标准

同一个原应用，将直接依赖从 `logback-kafka-appender` 换成 `wind-logging`，保留 logback-spring.xml、include、JVM 参数和策略扩展，继续使用原日志输出能力。采用本次 ScopedValue 接入时，BOM、logging、server、tracer、object-mask 必须来自同一批构建，不能将相同 SNAPSHOT 版本号视为内容配套。原生 MDC 读取 Trace 的已确认变化见 5.2。新 JAR 必须单独验证，不能补回含旧实现的 JAR。

旧 `logback-kafka-appender` 模块已删除，不再构建或由 BOM 管理。应用显式使用 `wind-logging`，并排除传递引入的旧版本 JAR，避免相同 FQCN/资源冲突；不建立旧坐标转接关系。

### 2.2 范围与非目标

本次定性为日志坐标和配置的兼容迁移，包含明确列出的行为修正。组件可在不启动 Spring 容器的应用中自行装配，运行依赖仍传递包含 Spring 工具库；不提供内置 standalone 入口。上下文接入由现有 Tracer 与 wind-server 协作，Appender、Encoder、Filter、策略及 XML 各负其责，不建设替代性日志引擎。

不新增子模块、独立 starter、JDBC、ELK 直连、日志查询平台、持久补投、公开 WindLogging.start/运行句柄、通用 Sink/Backend SPI、第二套 MDC 存储或全局热切换。Kafka 之后的保存检索仍归日志平台。普通日志不是业务事务或可靠审计账本。

此前 object-mask 去依赖及异常调整已按用户要求回滚，本轮不恢复这些改动，也不更改 Kafka 默认值、日志格式或对象脱敏默认回退策略。其余已知缺陷及增强均按 5.3 单列，不能在“迁移”名下静默改变。

## 三、概要设计

### 3.1 总体结构与制品归属

| 对象 | 迁移后归属 | 必须保持 |
| --- | --- | --- |
| 新 `com.wind.middleware:wind-logging` | 独立的新日志 JAR | 完整承接旧 13 个生产类型、10 个 XML，保留 FQCN 与资源路径，再在新模块内重构 |
| 旧 `com.wind.middleware:logback-kafka-appender` | 已移除 | 消费者改用 `wind-logging`，不提供旧坐标转接 |
| `com.wind.logging.logback.kafka` 及 delivery/keying | wind-logging 中保持原包名 | 原泛型、继承、可见性、无参构造、字段、方法及实际扩展调用 |
| `com.wind.logging.logback.mask`、`.middleware` | wind-logging 中保持原包名 | 原 converter、Filter、静态注册方式 |
| 必要内部重构 | 在 wind-logging 内按原职责归位 | 以资源所有权、消息格式和分类规则为依据调整，不因迁入更名公开类，不预建 Sender/Sink 框架 |
| WindMDCAdapter | wind-logging | 实现标准 MDCAdapter，持有 WritableContextVariables 引用，复用源的存储与作用域 |
| Spring 配置及 MDC 接入装配 | 现有 wind-server 的 logging 包 | 只集成，不复制上下文存储，不自动覆盖用户 XML |

旧 API 和资源的迁移落点均为 wind-logging，而不是只保留在旧 JAR。内置和自定义配置使用同一组原契约，不要求使用者切换到一套能力较少的“新托管模式”。

关键依赖方向为 `wind-server → wind-logging → object-mask/日志依赖`，wind-logging 不反向依赖 server、tracer、wind-core 或 wind-common。Java 级别的后端类型仍留在现有 Logback 包内，不能为了未来 Log4j2 破坏当前公开类型。

目标结构改变代码的制品归属，保留范围包括原公开类、扩展调度、资源路径与配置语义；替换范围仅为物理位置和经过兼容验证的内部依赖实现。不能把迁移落点变化推导成公开契约变化。

### 3.2 主流程

```mermaid
flowchart LR
    A[业务及中间件 SLF4J] --> B[原 Logback logger 与 Filter]
    B --> C[原 XML 配置的 Appender]
    C --> D[控制台与滚动文件]
    C --> E[原 KafkaAppender]
    E --> F[原 Encoder 与 KeyingStrategy]
    F --> G[原 DeliveryStrategy 与 Producer]
    G --> H[配置的失败 Appender]
```

这张图描述能力关系，异步位置由具体 XML 组合决定。默认 profiles 使用 Disruptor，使用者也可选择原生 AsyncAppender 或直接同步 Appender。迁移不能强行统一成唯一同步入口或裁剪后的事件模型。

### 3.3 现有用法原样保留

原 Spring 应用的以下配置无需改写；替换的是 Maven 坐标，不是日志使用方式：

```xml
<configuration>
    <include resource="com/wind/logging/logback/wind.xml"/>
    <include resource="com/wind/logging/logback/profiles/logback-${SPRING_PROFILES_ACTIVE}.xml"/>
</configuration>
```

同时保留手写 KafkaAppender、单独 include 部分资源、自定义 root/logger、多个不同 topic 的 KafkaAppender、fallback、对象规则注册等用法。不得要求增加新的 enabled 开关、改为单个 WIND Appender，或禁止用户自定义 XML。

## 四、详细设计：逐项兼容基线

### 4.1 公开 Java API 与扩展

以下技术契约保护现有输入、输出和扩展方式，不是要求重造这些 API。全部公开类保留无参构造方式、可继承性、原基类及继承能力。

| 类型（省略共同前缀 com.wind.logging.logback） | 必须保留的契约与使用方式 |
| --- | --- |
| `kafka.KafkaAppenderConfig<E>` | `extends UnsynchronizedAppenderBase<E> implements AppenderAttachable<E>`；不能把 E 限定为 ILoggingEvent |
| 同上 protected 字段 | `topic`、`encoder`、`keyingStrategy`、`deliveryStrategy`、`partition`、`appendTimestamp`、`producerConfig` 的名称、类型、可见性保留 |
| 同上配置操作 | `setEncoder(Encoder<E>)`、`setTopic(String)`、`setKeyingStrategy(KeyingStrategy<? super E>)`、`setDeliveryStrategy(DeliveryStrategy)`、`setPartition(Integer)`、`setAppendTimestamp(boolean)`、`isAppendTimestamp()` |
| 同上 Producer 配置 | `addProducerConfig(String)`、`addProducerConfigValue(String,Object)`、`getProducerConfig()`；getter 返回实际可变 Map，不换成只读副本 |
| 同上校验扩展 | protected `checkPrerequisites()` 仍可覆写且实际调用 |
| `kafka.KafkaAppender<E>` | 原继承关系、构造、`doAppend(E)`、`start()`、`stop()`、protected `append(E)` |
| 同上子类扩展 | protected `createProducer(): Producer<byte[],byte[]>`、`getTimestamp(E): Long`；发送路径必须调用覆写方法，不能绕过用户子类 |
| 同上失败目标操作 | `addAppender`、`iteratorForAppenders`、`getAppender`、`isAttached`、`detachAndStopAllAppenders`、两个 `detachAppender` 重载及原参数/返回类型 |
| `delivery.DeliveryStrategy` | `<K,V,E> boolean send(Producer<K,V>, ProducerRecord<K,V>, E, FailedDeliveryCallback<E>)`；保留用户直接控制 Producer 的能力 |
| `delivery.FailedDeliveryCallback<E>` | `void onFailedDelivery(E, Throwable)`；Throwable 在现有生产者创建失败路径中可能为 null |
| `delivery.AsynchronousDeliveryStrategy` | 原 send 签名；正常提交后 true，同步异常触发 callback 后 false，异步失败也通知 callback；true 不是 broker 确认 |
| `keying.KeyingStrategy<E>` | `byte[] createKey(E)`；支持自定义而非只剩固定枚举 |
| `keying.NoKeyKeyingStrategy` | `KeyingStrategy<Object>`，返回 null |
| `keying.LoggerNameKeyingStrategy` | `KeyingStrategy<ILoggingEvent>`，loggerName 为 null 时按空字符串取 Java hashCode |
| `keying.ThreadNameKeyingStrategy` | `KeyingStrategy<ILoggingEvent>`，按 threadName 取 Java hashCode |
| `keying.ContextNameKeyingStrategy` | 原 ContextAwareBase 继承、`setContext(Context)`；从 CONTEXT_NAME 属性取得并缓存 key，缺少时可为 null |
| `keying.HostNameKeyingStrategy` | 原 ContextAwareBase/KeyingStrategy<Object>/LifeCycle；setContext/createKey/start/stop/isStarted；HOSTNAME 属性取 key，当前 isStarted 始终 true |
| `mask.MaskingMessageConverter` | 原 ClassicConverter 继承、`convert(ILoggingEvent)`；公开静态 `LOG_MASK_RULE_REGISTRY` 的字段类型、名称、同一注册表身份 |
| `middleware.MiddlewareTagTurboFilter` | TurboFilter 继承和 NEUTRAL 结果保持；按用户决定注册改为 `mapping(type, loggerPrefixes...)`，不保留原参数方向 |

四个有 key 的内置策略均使用 `ByteBuffer.allocate(4).putInt(hash).array()`，不是 UTF-8 字符串、其他哈希或 traceId 分区。改变编码会改变分区结果，不能作为内部无感重构。

泛型原事件 E 同时传给 Encoder、KeyingStrategy、DeliveryStrategy、callback 和 fallback。使用者可能读取参数、caller 信息、事件子类或对象身份；迁移不得统一替换为新 LogRecord，也不得预格式化后丢掉参数。非 ILoggingEvent 的自定义 E 是独立验收项。

### 4.2 全部 XML 资源与组合

以下资源迁到新 JAR 后路径保持 `com/wind/logging/logback/`，不要求修改 include。

| 资源 | Appender／能力 | 迁移要求 |
| --- | --- | --- |
| `wind.xml` | `%msg` converter、springProperty、contextName、pattern、滚动参数、TurboFilter，Boot defaults/console 和其他 Wind include | 保留顺序与原属性作用域 |
| `app-appender.xml` | APP、APP_ERROR；DISRUPTOR_CONSOLE、DISRUPTOR_APP、DISRUPTOR_APP_ERROR | 保留两个文件目标及各自异步包装 |
| `kafka-appender.xml` | KAFKA、DISRUPTOR_KAFKA、JSON provider | 保留 Encoder 配置与原生 Producer 属性 |
| `middleware-appender.xml` | MIDDLEWARE、DISRUPTOR_MIDDLEWARE、FILE-${__middlewareType__} | 保留 SiftingAppender 和非加性 logger 路由 |
| `async-appender.xml` | ASYNC_CONSOLE、ASYNC_APP、ASYNC_APP_ERROR | 保留可独立 include 的另一种异步方式；默认 wind/profile 未自动 include |
| `logback-safety.xml` | wire 类 logger 的 WARN 门槛 | 保留原 logger 名和级别 |
| `profiles/logback-dev.xml` | root INFO + 四个默认 DISRUPTOR 目标 | 保留 |
| `profiles/logback-sit.xml` | 当前与 dev 完全相同 | 保留，不自行加入环境差异 |
| `profiles/logback-pre.xml` | 当前与 dev 完全相同 | 保留 |
| `profiles/logback-prod.xml` | 当前与 dev 完全相同 | 保留 |

四个 profile 均挂接 `DISRUPTOR_CONSOLE/APP/APP_ERROR/KAFKA`。旧脚手架按完整 `${SPRING_PROFILES_ACTIVE}` 拼接文件名；多 profile/其他名称的使用者需原样保留自定义 include，不擅自换成新的 profile 选择规则。

`logback-safety.xml` 指定 `org.apache.http.impl.conn.Wire`、`org.apache.http.wire`、`okhttp3.logging`、`io.netty.handler.logging` 为 WARN。Boot defaults 继承的转换器和 logger 设置也不能因替换 XML 被遗漏。

### 4.3 配置读取、默认值与覆盖

必须区分 Java Appender 默认、完整 wind.xml 默认、单独 include 的资源默认，以及依赖库默认。不能把一个层次的值统一成所有用法的默认。

#### Kafka 配置

| 配置或操作 | 现有语义 | 迁移后 |
| --- | --- | --- |
| `spring.logging.logback.kafka-appender.enabled` | 构造时读取 JVM 属性；未设置启用，只有精确字符串 `true` 为启用；不是 Spring Bean 属性或热开关 | 保持；不能默认关闭或降低为新属性的备用别名 |
| `spring.kafka.log.topic`、`.bootstrap-servers` | XML 无默认；映射 topic 与 bootstrap.servers | 保持名称与无默认 |
| `.acks` | XML 默认 all | 保留可配置，不强制永远 all |
| `.retries` | XML 默认 3 | 保留，不换 Client 默认 |
| `.compression.type` | XML 默认 zstd | 保留 |
| `.batch-size`、`.linger.ms` | 32768、10 | 保留 |
| `.buffer-memory` | 33554432 | 保留 |
| `.properties.max-request-size` | 2097152 | 保留 |
| `enable.idempotence`、`delivery.timeout.ms` | XML 写入 true、120000 | 保留原 XML；用户自定义 Appender 仍可配置原生参数 |
| `max.block.ms` | XML 未指定，沿用选定 Kafka Client 默认 | 不擅自新增 1000ms |
| `addProducerConfig` | 第一个 `=` 分隔，值可含后续 `=`；不 trim；缺 `=` 当前忽略 | 保留 |
| 任意 Producer 属性 | 可通过 XML、方法和实际可变 Map 设置；构造默认 serializer 仍可后续覆盖 | 保留，不加入 Wind 独有的固定 serializer/事务/参数白名单政策；合法性仍由对应 Client/自定义 Producer 约束 |
| 缺 topic/servers 的补读 | 同名 JVM 属性优先，再原名环境变量；不做大写下划线转换，不展开 `${spring.application.name}` | 保留读取约定；补读成功仍报错的缺陷另列 |
| partition | 默认 null；start 时负数归 null | 保留自动选择含义，不改成拒绝 |
| appendTimestamp | 默认 true；事件时间；非 ILoggingEvent 用当前时间；false 传 null timestamp | 保留 |
| keying / delivery | 默认 NoKey / AsynchronousDeliveryStrategy | 保留，可自定义 |

没有统一的新 `wind.logging.enabled` 或 Kafka 默认 false 作为迁移前提。已配置的日志 XML 是输出选择的依据；仅增加依赖不会强制创建一套替代 root 路由。

#### 应用、文本与文件

| 配置／能力 | 现有语义 | 保护点 |
| --- | --- | --- |
| `spring.application.name` | APP_NAME，无默认；同时设置 contextName | 保留变量与 context 语义 |
| `logging.file.path` | APP_LOG_FILEPATH，缺省 `${user.home}/logs/${APP_NAME}` | 保留目录与解析作用域 |
| `spring.profiles.active` | SPRING_PROFILES_ACTIVE | 保留原字符串和 include 用法 |
| CONSOLE_LOG_PATTERN / FILE_LOG_PATTERN | 外部配置优先，未配置时保留含traceId、日期、等级、PID、线程、logger、正文和异常的原模板 | Boot logging.pattern.console/file实际输出覆盖已验证 |
| LOG_DATEFORMAT_PATTERN / LOG_LEVEL_PATTERN / LOG_EXCEPTION_CONVERSION_WORD | Wind pattern 中回退为 `yyyy-MM-dd HH:mm:ss.SSS` / `%5p` / `%wEx` | 保留覆盖位置与 Boot 转换器 |
| CONSOLE_LOG_CHARSET / FILE_LOG_CHARSET | 消费 Boot defaults 与实际 encoder 属性 | 保留编码行为 |
| CONSOLE_LOG_THRESHOLD | Boot CONSOLE 使用该门槛，缺省 TRACE | 保留；Wind 文件没有 FILE_LOG_THRESHOLD filter，不能虚构该能力 |
| APP_LOG_FILENAME / APP_ERROR_FILENAME | 默认`{目录}/{应用}.log` / `{目录}/{应用}-error.log`；logging.file.name仅覆盖主文件 | 只设path仍保留原应用名文件，不变为Boot的spring.log |
| 完整 wind.xml 滚动参数 | 默认maxHistory=30、totalSizeCap=20GB、maxFileSize=10MB，外部配置优先 | 每个滚动策略分别限制，未改为全目录总配额 |
| 单独 app/middleware include 的回退 | maxHistory=7、totalSizeCap=0、maxFileSize=10MB、cleanHistoryOnStart=false | 保留与完整入口的差异 |
| Logback 滚动属性实际名称 | `LOGBACK_ROLLINGPOLICY_MAX_HISTORY/TOTAL_SIZE_CAP/MAX_FILE_SIZE/CLEAN_HISTORY_ON_START/FILE_NAME_PATTERN` | 保留准确属性名，按原 XML 决定生效范围 |
| APP/APP_ERROR 归档名 | 默认`{原文件}.%d{yyyy-MM-dd}.%i.gz`；标准FILE_NAME_PATTERN只控制APP，错误归档使用APP_ERROR_ROLLINGPOLICY_FILE_NAME_PATTERN | Wind扩展logging.logback.rollingpolicy.error-file-name-pattern，避免同路径冲突 |
| 中间件归档名 | `{目录}/{middlewareType}.%d{yyyy-MM-dd}.%i.gz`，不读取上项归档 pattern | 不错误合并成统一归档策略 |

Boot将其支持的logging.pattern.*、logging.charset.*、logging.threshold.*、logging.logback.rollingpolicy.*映射为系统属性。2026-12-02修复wind.xml对已映射值的遮盖，保留原默认而允许外部覆盖；错误归档模式通过Wind自己的springProperty读取，不属于Boot原生属性。新旧资源保留相同路径，wind.xml/app-appender.xml内容已有这项明确行为修正，不再宣称全部XML字节一致。

#### 异步选择与参数

| 路径 | 原配置／依赖默认 | 保护点 |
| --- | --- | --- |
| 五个 DISRUPTOR_* | encoder 8.1 默认 ringBufferSize=8192；Kafka XML 显式设置8192 | 保留独立目标与原生可配置属性 |
| Disruptor 默认 | appendTimeout=0、shutdownGracePeriod=1分钟、daemon=true、BlockingWaitStrategy、MULTI producer、droppedWarnFrequency=1000 | 不以迁移名义改成统一10秒或新等待策略 |
| 三个 ASYNC_* | queueSize=4096、discardingThreshold=0、neverBlock=true；原生 maxFlushTime 默认1秒 | 保留另一套组合，不替换成仅有Disruptor |
| 队列满载 | 两种配置均可能拒绝事件；关闭低级别预先丢弃不等于零丢失 | 验证真实行为，不沿用注释作可靠性证明 |

### 4.4 中间件分类与路由

默认 root INFO 并行输出 console、APP、APP_ERROR、Kafka；APP_ERROR 的 ERROR threshold 使普通应用 ERROR 同时出现在 APP 和 APP_ERROR。

以下 logger 的 additivity=false，只输出 console、MIDDLEWARE、Kafka，不进入 APP/APP_ERROR：`com.aliyun.oss`、`com.aliyun.kms20160120`、`org.apache.shardingsphere.elasticjob`、`com.wind.elasticjob`、`org.redisson`。

分类 Filter 保留 `com.aliyun.oss→oss`、`com.aliyun.kms→kms`、两个 elasticjob 前缀→elasticjob、`org.redisson→redisson`；新模块另识别 Nacos、RocketMQ、Kafka、Sentinel，并覆盖 RocketmqClient/RocketmqRemoting/RocketmqCommon 和 sentinelRecordLogger 这些固定 logger 名称。它通过 startsWith 匹配并写入 MDC __middlewareType__；未匹配写 unknown，返回 NEUTRAL。kms 映射前缀和 XML logger 名不同，现有 startsWith 可覆盖，不能迁移时直接改成包边界匹配而漏掉它。

公开注册已改为 `mapping(middlewareType, loggerPrefixes...)`，同类型替换整组，相同前缀不能归属多个类型；配置以类型分组，匹配仍选择最长前缀。MDCBasedDiscriminator 与内置模板统一使用 `__middlewareType__`。注册分类不会自动新增 XML logger 路由，二者各自可配置。新模块的重叠规则采用最长前缀优先；新增分类仍沿用现有 XML 路由，不自动创建独立中间件文件。

### 4.5 编码、脱敏与输出数据

默认 Kafka 使用 `LoggingEventCompositeJsonEncoder` 的 pattern provider，不以新固定编码器替换用户 Encoder。默认字段为：

`date`、`A-TraceId`、`spanId`、`parentSpanId`、`tenant`、`tenantId`、`userId`、`appName`、`env`、`requestUrl`、`requestSourceIp`、`requestSourceHost`、`requestSourceReferer`、`userAgent`、`podIp`、`middlewareType`、`thread`、`virtualThreadId`、`logger`、`message`、`level`、`stack_trace`。

必须保留 traceId→A-TraceId、localhostIpv4→podIp、env 缺省 `unkown`、日期 `yyyy-MM-dd HH:mm:ss.SSS`。空字段、JSON 转义、异常换行、时区以及日志等级使用旧 encoder 真实输出建立黄金样例；XML 的字符串表达式不能代替运行证据。

`MaskingMessageConverter.LOG_MASK_RULE_REGISTRY` 继续是同一全局日志规则注册表。保留 @Sensitive、显式规则注册、对象参数、数组/集合参数的既有使用方式；保持普通对象日志打印不修改源值的目标，不把 HTTP 响应规则混入日志规则；可变容器的用户masker副作用限制见4.7。

当前 converter 无参数时直接 formattedMessage；有参数时按规则处理对象，再通过 MessageFormatter 格式化；Throwable 不作为脱敏对象。字符串、MDC 与异常堆栈不自动受该对象算法完整覆盖。catch 后回退原消息及 ObjectMaskPrinter 内部失败回退存在风险，按 5.3 独立处理，不能一边改变默认输出一边宣称无行为变化。

### 4.6 Producer、失败目标与生命周期

迁移保留以下可观察行为：

- start 完成 prerequisite 检查，默认策略按原逻辑补齐，Producer 仍在首次实际发送时通过可覆写 createProducer 懒创建。
- 未发送日志时 stop 不创建 Producer；createProducer 返回的 Producer 按原生命周期关闭，包括子类提供的实现。
- createProducer 失败进入失败 callback，当前 Throwable 可为 null；不能改成所有日志目标或应用必然启动失败。
- 默认 AsynchronousDeliveryStrategy 的同步提交异常和异步回调异常均触发失败 callback；成功返回 true 仅是已提交。
- 默认失败 callback 将原事件 E 交给所有 attached Appender；默认 XML 未挂 fallback，因此文件并行输出不是失败缓存或补投。
- 多个 KafkaAppender 可配置不同 topic、Encoder、策略和失败目标。防止重复自动装配不能变成“只准一个 Appender”的新限制。
- encoder/keying/delivery/fallback 的先后、事件类型与异常边界以原实现为基线；私有提取不得绕过覆写方法或改成一套统一回调协议。
- 新模块已移除 Kafka 自日志延迟队列，改为在当前 Kafka 出口排除 `org.apache.kafka` 及其点号子包；原本地路由保持。原 stop 无显式 Producer 超时的行为暂不改变，不混入参数禁用或默认超时变化。具体行为修正见 4.8。

### 4.7 组件定性、初衷与本轮实质重构

| 组件 | 所解决的问题与职责 | 不应承担的职责 | 本轮改造与验证 |
| --- | --- | --- | --- |
| KafkaAppenderConfig | 将原 Logback/XML 输入补全为有效配置，保留公开可变配置契约 | 自建配置框架、强制覆盖用户 Producer 参数 | 先补读再校验；系统属性有效补齐场景由 RED 保护 |
| KafkaAppender | 把原事件 E 交给 encoder/keying/timestamp/delivery，组织失败目标 | 通用日志引擎、持久队列或新的公共 Sender | 私有 Producer 生命周期持有者统一懒创建/发布/关闭；停止后晚创建的资源必须关闭，重启代次不串用 |
| DeliveryStrategy | 提供用户控制提交与失败处理的原扩展点 | 宣称 send 返回 true 即远程保存成功 | 保留签名和自定义控制权；内置异步策略已按单次发送隔离失败通知状态，失败处理自身异常不再重复通知 |
| MaskingMessageConverter | 将命中规则的对象参数转换为脱敏文本，保留 SLF4J 消息格式语义 | 处理整个日志的所有敏感信息、管理MDC/传播/发送 | 无规则沿用 formattedMessage；保留Throwable参数；实际元素匹配容器；规则发现与注解意图一致 |
| MiddlewareTagTurboFilter | 按logger前缀标识 middlewareType，兼容旧MDC读取点 | 自动新增文件路由或管理请求上下文 | 分类计算与MDC写入分开；最长前缀有确定优先级，保留KMS旧前缀；XML继续决定路由 |

Kafka 的 deferred queue 是避免 Producer 自日志立即重入的旧补丁，不是可靠发送队列。其最终仍回到同一 Kafka 输出，存在反馈与无界积压；本轮 Kafka 专项已删除此队列，以当前出口的命名空间隔离和同线程重入保护替代，行为差异明确记录在 4.8。

MaskingMessageConverter 的初衷可实现，但旧实现只看数组声明类型或集合首项，造成 Object[]、首null、混合成员漏脱敏；两参 MessageFormatter 还可能再次截掉已与cause分离的Throwable参数。这些属于对原意的修正，必须同时验证原成功格式、原对象不变和异常堆栈仍由原encoder处理。没有规则的普通对象保留自身toString，不无条件反射展开。

Converter 对已命中对象仍在转换执行时读取参数，不能独自提供打日志时的深快照。新增容器预处理的单成员 toString 失败已局部隔离，不再撤销其它参数的脱敏；Throwable 成员不作为内部单元素格式化的 cause 抽取。Printer 的内置 MapObjectMasker 字段路径先复制字段值，再执行原地算法，保护源对象；用户自定义 masker、原反射失败回退及全失败不泄露仍不是当前已证明能力。

此前继承规则来源和复合对象打印深度增强已回滚，本轮不恢复。当前仅修复两项有原注解契约支撑的入口：字段注解与类 names 可分别触发，空类标记不表示全部字段敏感。打印内置 MapObjectMasker 字段时使用既有深复制工具保护源数据，直接使用该 masker 的原地修改语义不变。Map 键规则沿用 Map.class 或字段规则，不采用具体 Map 类型逐键覆盖再回退的新语义；Converter 的判断与此保持一致。

MiddlewareTagTurboFilter 的分类初衷可实现，但 mapping 只改变标签，不自动增加XML路由。TurboFilter 在事件生成前执行，isInfoEnabled 等探测也会触发；它没有after回调，无法在保持旧MDCBasedDiscriminator/%X挂接不变时既不写MDC又使事件取得标签。本轮保留这个兼容副作用并用特征测试明确；若进一步消除污染，需要验证事件级富化接入，不能靠finally恢复或format==null判断伪装修复。

### 4.8 Kafka 专项职责与架构 CR 结论

本轮只完善新模块 Kafka 链路；原模块、配置默认值、参数自由度和非 Kafka 逻辑不扩改。判断依据为真实调用与失败场景，不按类数量套分层。

| 责任 | 应由谁承担 | 本轮裁决 |
| --- | --- | --- |
| 读取/补全配置 | KafkaAppenderConfig | 保留已有可变配置及覆写入口；配置不负责网络重试，不支持并发重配 |
| 原事件到记录适配 | KafkaAppender | Encoder、keying、timestamp、delivery按原扩展调用；不引入新事件DTO/Sink框架 |
| Producer资源 | 私有ProducerLifecycle | 每次启动独立代次；创建/关闭/用户发送在状态锁外，不承诺在途排空 |
| 提交与失败通知 | DeliveryStrategy及内置异步实现 | 内置每次send局部AtomicBoolean保证最多一次失败通知；自定义策略保持控制权 |
| 分区键 | KeyingStrategy | 影响分区亲和，不保证均衡、业务顺序或消费者完成顺序；保留四字节hash算法 |
| 故障诊断隔离 | 当前KafkaAppender出口 | 不通过相同Producer发送Kafka自己的诊断，不以另一个排队层掩盖反馈 |
| 发送失败状态 | KafkaAppender / Logback Status | fallback 转交原事件；收到非空失败回调时独立限频报告失败类型，不增加诊断 SPI 或自动告警流程 |

已修复并有回归证据的问题：

1. **Kafka内部日志反馈与停止后重放**：识别精确 `org.apache.kafka` 或 `org.apache.kafka.` 前缀，当前 KafkaAppender 直接返回，不进入fallback，不留待下一事件重放。`org.apache.kafkautils` 等相似业务名不受影响。原console/file logger路由不变；若只配置Kafka一个目标，Kafka自身诊断没有其他输出，这属于明确行为差异。
2. **用户工厂重入自等待**：项目Logback 1.5.34基类的默认ReentryGuard是NOP，自定义createProducer中的普通日志可再次进入同一Appender并等待自己的创建。复用Logback原生THREAD_LOCAL guard，无新增线程池或队列。同一实例跨stop/start复用guard，防止旧调用栈恢复后进入新代次。此保护只覆盖同线程调用栈，不宣称任意自定义异步fallback都无反馈。
3. **失败处理异常被再次通知**：Producer可在send内同步执行失败callback，handler抛异常后旧catch会再次调用handler。内置策略在handler调用前原子标记已通知；随后异常保持可观察，不再作为第二笔投递失败。普通同步提交失败仍返回false；正常返回true仍不是远程确认。异步handler异常按Producer回调线程机制处理，不回传原业务线程。
4. **注释过度承诺**：原keying注释声称顺序或均衡保证，已改为准确的分区亲和、hash碰撞与配置前提。Config、Appender、策略和回调的中文注释明确资源、线程、失败和兼容边界。
5. **缓存键暴露可变数组**：HostName、ContextName 在 createKey 返回独立副本，防止用户策略或序列化器改写键后影响后续日志；哈希字节、null、同一 Context 缺属性保留缓存和 Host 生命周期保持原行为。其他策略及公共接口不变。
6. **发送失败缺少组件诊断**：内置策略捕获的同步提交异常和异步失败原先只进入 fallback，异常原因未被 Appender 使用；即使配置了 fallback，也不等于能看到 Kafka 失败事实。现在先按原行为分发事件，在 finally 中对非空原因尝试报告 Status。复用 SimpleTimeBasedGuard 默认窗口，当前每 Appender 每 30 分钟最多两次，同一实例重启不重置，且不限制 fallback。新状态只记录异常类型并以 Appender 为 origin，不输出事件、配置、异常原文；隔离新增 StatusListener 的 RuntimeException，不改变原 fallback 的异常传播。

新增测试在修复前复现7项失败，再以独立CR发现的跨重启guard场景补1项RED。编码期间stop/restart、发送策略与close交错也补充了场景验证。既有配置、扩展、原事件身份和本地路由测试继续执行；真实broker与网络吞吐尚未验证。

2026-11-28 的补充判断：不能概括为“所有 Kafka 失败原来都没有诊断”。配置、Producer 创建/关闭以及冒出到 Logback 基类的编码等异常已有 Status，本轮仅补发送回调的缺口。fallback 是原事件补救，Status 是组件状态，两者互不代替；限频状态不证明原日志永久丢失、fallback 保存成功或 broker 恢复。BasicStatusManager 只保存有限状态，外部呈现由宿主监听器决定，监听器同步抛异常还可能阻止状态入库；因此承诺是限频诊断尝试，不是逐条可见或自动告警。自定义 DeliveryStrategy 未通知 callback 的失败不在可观测范围，null 原因路径不虚构一次 broker 失败。

## 五、运行时场景、迁移与增强规则

业务入口仍为应用和中间件的 SLF4J 调用。迁移的关键流程是先验证原配置在新制品上的等价运行，再增加独立使用与上下文增强；任何优化的失败语义变化都须有单独证据。

### 5.1 两条交付路径必须等价

| 使用路径 | 改动 | 验收 |
| --- | --- | --- |
| 旧应用换新坐标 | 只换为 wind-logging，保留原代码/XML/参数/扩展 | 新 JAR 单独拥有旧能力，不能混入旧实现 JAR |
| 旧应用保持旧坐标 | 继续使用原模块 | 不自动切换实现，旧模块源码/POM无本次改动 |
| 同时依赖两坐标 | 存在同名类型与资源冲突 | 应用替换时移除/排除旧依赖，不支持靠 classpath 顺序混用 |
| 旧版本旧 JAR 与新 JAR 混用 | 属于版本冲突，不靠 classpath 顺序解决 | BOM 对齐版本，诊断重复类/资源；不宣称兼容任意跨版本混用 |

先用原实现建立保护测试，再在新模块承接公开契约并重构明确的内部职责。旧模块不改动；复制仅建立可比较基线，不是本次重构的完成标准。

迁移后新 JAR 保留所有旧 XML，包括含 springProperty 的资源。这些 XML 由原 Spring 应用解释，不等于 wind-logging 的 Java 运行依赖包含 Spring。非 Spring 应用自行提供标准 Logback 配置，不加载旧 Spring 专用入口。

### 5.2 新增能力的接入边界

#### 非 Spring 独立使用

使用者直接组合原 KafkaAppender、Encoder、策略和文件组件，自行提供属性、路由、文本格式及宿主关闭方式。按 2026-11-28 最新决定，移除此前新增的两个 standalone 生产资源；不再为两套 Kafka XML 提取公共片段，不新增 WindLogging.start 或根 logback.xml。

本模块不定义另一套非 Spring 配置契约，原 spring.kafka.log.* 和旧 JVM 禁用开关继续兼容。纯 Logback 无法解释 springProperty/Boot converter，因此不声称“旧 Spring XML 在无 Spring 环境原样运行”。无 Spring 验证使用仅位于测试资源的调用方 XML，不将该夹具发布成产品配置入口。

此前 object-mask 去依赖改动已回滚，当前 wind-logging 复用 wind-core 的上下文接口及原 object-mask，依赖仍传递包含 Spring 工具库。无需启动 Spring 容器与运行依赖完全无 Spring 是不同承诺，后者当前未达成；本轮只验证共享适配器可在不含 Spring 类的独立进程使用，不恢复脱敏改造或排除它必需的依赖。

当前 wind-logging 直接声明 logback-classic 为 provided，但隔离消费者的 runtime dependency:tree 已确认，它仍通过 object-mask → wind-common → wind-tracer 以 compile 范围进入运行依赖。当前制品定位为 Logback 接入，不能宣称日志后端独立或完全零 Spring；消费者按最终依赖树核对后端和版本。依赖收敛另行实施，不为本轮修复拆分模块或重写脱敏库。

2026-12-02 起，内置 XML 使用的 logstash-logback-encoder 由 wind-logging 以默认 compile 范围直接声明，沿用父工程的现有版本管理。应用无需仅为内置 JSON/Disruptor 配置额外声明该依赖；直接使用该库 API 或显式管理版本的消费者仍可保留声明。Logback 后端的原 provided 选择保持。兼容性核对 resolved 依赖闭包与原配置实际输出，不能仅凭 POM 声明认定接入成功。

#### WindMDCAdapter 与 WindTracer（2026-12-02 调整）

`WindMDCAdapter implements MDCAdapter` 接收 `ReadonlyContextVariables`。Tracer 负责身份、作用域与业务变量；适配器只读该源，并将 MDC 写操作保存在自己的普通 ThreadLocal 中。此前“适配器写回共享 WritableContextVariables、在源中存栈”的方案已被本节替代。

适配器持有稳定源引用，每次读取解析当前上下文，不持有某次请求的 writeView，也不直接依赖 WindTracer。wind-server 组合两者完成 Logback 事件读取，wind-tracer 不依赖 wind-logging。

所有字段合并时，本地值覆盖来源值；remove/clear 只删除本地覆盖，随后重新显示源值。setContextMap 复制并验证输入后只替换本地 Map，null 等价于清空。本地写操作与栈操作不访问源；读操作保留源的未绑定异常，不能将任意源异常当作“无 Trace”。

WindTraceContext 在构造时将真实身份写入同一变量 Map，键为 `__traceId__ / __spanId__ / __parentSpanId__`。创建 child/nextSpan 会更新继承的身份副本，root 的 null parent 会移除旧父身份。副本仍可通过普通业务接口改删，不反向改变身份属性；通用 MDC 适配器对这三个键也采用本地覆盖规则，Server 也采用统一字段合并，不再调用身份属性校正结果。

getCopyOfContextMap 仅创建一个 Map：先浅复制源的键和值引用、合并本地值，再以 replaceAll 原地转换为字符串。副本在转换完成前不向外暴露，被覆盖的源值不执行格式化。Function<Object, String> 构造参数保留统一的文本转换策略，不引入新接口。默认转换错误和源访问错误继续传播。

四个 deque 方法直接委托 SLF4J 的 ThreadLocalMapOfStacks，不再在上下文保存 DEQUES_VARIABLE_NAME，也不再复制父子栈表。Map 和栈相互独立，clear/setContextMap 不清栈。适配器本地状态不跨线程继承、不随源作用域退出自动清理，调用方负责在任务边界清理；Tracer 业务上下文仍走现有显式传播入口。

TraceMdcBridge 已删除，默认 ScopedValue 与已有 ThreadLocal Tracer 均只维护自身上下文，不再投影或清空原生 MDC。未新增模式参数、桥接开关或原生 SLF4J Provider 替换。

wind-server 仍通过 LoggerContext.setMDCAdapter 安装 WindTraceLogbackMdcAdapter。它继承 LogbackMDCAdapter，在事件读取的 getPropertyMap 中合并只读来源与原生 MDC：所有原生字段优先，不再单独补写身份或清理 parent。WindTraceContext 构造时处理初始身份，后续对副本的改删按普通字段语义反映到日志。标准 MDC 方法委托原生 Adapter，因此 org.slf4j.MDC.put 不修改 Tracer。无绑定 Trace 时直接使用原生 MDC，不隐式创建上下文。

内置 Console/File/Kafka 模板统一读取新的 __ 身份键，JSON 外层字段仍为 A-TraceId/spanId/parentSpanId；不做旧键别名。RocketMQ 发送与消费仍引用同一 WindConstants 字段，消息属性随本次改名统一，不另设兼容协议。

Boot 监听器在日志初始化后安装事件适配器，wind-server 对 wind-logging 的 optional 依赖不变。非 Spring 应用自行装配配置与事件读取入口；仅将身份存入 Map 不会替换原生 MDC Provider。

Server 保留单字段 RuntimeException 格式化容错、限频诊断及重入保护。重入时仅合并源中的 String/null 值与原生 MDC，不调用业务对象 toString；不再专门读取 Trace 身份属性。事件仍须在第一个异步交接点之前准备独立快照；直接输出、AsyncAppender、Disruptor 和 HTTP 到 Kafka JSON 均以真实日志链路验证。线程传播与事件快照是两个独立边界，不能用本地格式化成功代替线上传播验证。

### 5.3 缺陷修复与兼容迁移分开

以下已有风险不永久冻结，但也不算“可随迁移任意改变的内部细节”。每项先给失败场景、影响的原契约、修改后的行为和回归证据，再决定进入哪个实现切片。

| 风险／缺陷 | 必须保护的能力 | 设计状态 |
| --- | --- | --- |
| 补读到有效 topic/servers 仍判 prerequisite 失败 | 原读取名称、顺序、XML/setter | 候选定向修复，不改成另一套配置入口 |
| Kafka 延迟队列无界、内部日志反馈 | 保留本地路由、用户策略/fallback | 已移除队列，仅排除当前 Kafka 出口并增加原生同线程重入保护；有独立RED/GREEN |
| Producer 无超时 close、反复 start/stop 与竞态 | 原 lazy 时机、子类 createProducer、已配置等待 | 候选限时/生命周期增强；不擅自默认10秒 |
| 分类 startsWith、重叠不确定 | 旧 kms logger覆盖、mapping API、MDC discriminator | 单独比较匹配改变影响，不以新包边界直接替换 |
| 集合首项 null、脱敏原文回退 | 自定义规则、原参数与输出 | 严格失败策略需单列；先记录风险，不能冒充已确认无感优化 |
| TraceMdcBridge 清空/不恢复、变量删除残影 | 原 MDC 与 trace API | 需要覆盖所有写入口和嵌套的定向修复，新 Map 合并本身不足 |
| 异步 MDC/可变参数快照 | Encoder<E>、caller、自定义事件、策略接收原事件 | 不用统一 LogRecord 裁剪原 API；按实际异步实现验证 |

默认值、新 JSON schema、新参数限制、固定文本模板、首次日志前创建 Producer、Kafka 失败导致应用新增启动失败等均不属于首版兼容迁移默认。原行为不足以保证可靠性时明确报告，不虚构 zero-loss、exactly-once 或完全脱敏承诺。

## 六、非功能、风险与验证边界

### 6.1 依赖与生命周期

先保护相同依赖版本下的行为，不混合版本升级。旧模块保持原样；新模块必须核对实际运行依赖。wind-core/wind-common 等在新链路中排除的依赖应列清，不能以本模块 API 未变化宣称全部外部源码已验证。

只关闭 Appender 原来拥有的资源，保留各目标独立性。默认文件与 Kafka 并行输出，Kafka 不可达不能因为迁移被扩大成文件不可用或整应用新增失败。原异步队列和关闭预算按配置保持，优化后再单独量测性能、容量和丢弃窗口。

### 6.2 数据与安全

没有新增数据库，数据设计/DDL/事务不适用。日志数据契约以原文件和 Kafka 输出为准；没有持久补投、重启恢复或端到端幂等保证。保留已有脱敏能力，但原失败回退、字符串、MDC、异常文本仍有覆盖限制；报告这些风险不等于迁移已修复。

### 6.3 当前证据等级

已完成：生产类型、资源、属性、路由和关键依赖行为核对；新模块首轮实现、职责重构与阶段审查。具体命令和证据以[实施记录](wind-logging-progress.md)为准。

原13类型没有移除public/protected签名，原10XML资源路径保留；文件属性修复明确改变wind.xml/app-appender.xml内容，当前不再宣称与旧模块逐字节相同。最新定向回归209项通过，包含MDC实际装配、同步/Async/Disruptor事件快照、文件属性覆盖与滚动、HTTP userAgent到生产JSON、原配置和脱敏契约。旧字节码探针的历史28/29差异与手工事件前置条件见实施记录，不写成当前29/29全部通过。完整NoBe/Nacos、真实Kafka broker故障与生产吞吐仍未验证；局部适配器无Spring进程不代表整个模块的依赖闭包无Spring。

## 七、验收摘要与执行计划

### 7.1 验收摘要

业务结果：新坐标承接原日志能力，旧模块保留，应用不必重写日志配置和扩展；配套依赖及MDC迁移条件见2.1。系统不变量：原FQCN/资源唯一、策略实际调用保持、原事件不被强制裁剪、原配置组合可用、Spring接入不接管用户输出。行为修正及尚未满足的能力不得以兼容迁移名义隐藏。

这是 v0.4 的实施计划与执行依据，已开始按切片实施。第一实施切片是建立原行为特征测试与制品 API/资源清单，再执行搬迁；不能先改完再以新测试自证兼容。

| 验收编号 | 场景 | 证明内容 |
| --- | --- | --- |
| C01 | 只替换新坐标，加载原脚手架两个 include，保留应用原有 encoder 等依赖 | 新制品本身完整包含旧资源与默认输出，原依靠传递链的应用无需额外补 Logback |
| C02 | 旧模块源码/POM保持原样；新应用只使用新坐标 | 旧使用者不自动迁移，新应用无旧JAR和重复class/XML |
| C03 | 原 API 编译扩展 fixture 后，仅换新 JAR 运行 | 二进制与子类 protected 契约，而不仅是重新编译通过 |
| C04 | 自定义 Encoder、keying、delivery、createProducer/getTimestamp | 扩展被真实调用，原事件类型/身份保持 |
| C05 | 非 ILoggingEvent 泛型事件、可变 producer Map、值含等号参数 | 原接口没有被新模型/配置限制收窄 |
| C06 | 五种 key 策略、负/null partition、appendTimestamp 开关 | 原 key 字节及时间戳行为 |
| C07 | 同步/异步发送失败、自定义 fallback、Producer 创建失败 | 原失败目标与 callback 边界，不伪装持久补投 |
| C08 | 默认全套 XML、分资源 include、四 profile、ASYNC 与 Disruptor | 全部配置组合和依赖默认保持 |
| C09 | 自定义 pattern/charset/滚动名称、Boot 属性与 include 顺序 | 实际覆盖顺序、普通与中间件文件差异 |
| C10 | 应用 INFO/ERROR、五类 middleware、多 KafkaAppender 不同 topic | 路由和多实例能力保持 |
| C11 | JVM 开关、未设置、true/false/其他字符串、属性补读 | 原名称、默认和读取时点，缺陷修复另外断言 |
| C12 | 规则静态注册、注解、对象/数组/集合、caller敏感 encoder | 原脱敏与扩展用法，异常差异逐项说明 |
| C13 | 原 Kafka encoder黄金样例与真实消费 | 全字段、映射、空值、转义、异常、时间；不只看 XML |
| C14 | 无 Spring 容器应用使用原组件及调用方自备配置 | 组件真实运行；生产制品不包含 standalone 入口，完整无Spring依赖目标未达成 |
| C15 | WindMDCAdapter 正常/嵌套/退出、两种异步配置、自定义配置 | 事件快照、原生MDC分离及字段优先级符合5.2；未支持增强的组合明确报告 |

| 切片 | 前置条件与写入范围 | 验证／停止条件 | 责任 |
| --- | --- | --- | --- |
| 基线 | 原制品、API、10个资源、真实样例 | C03/C08/C09/C13 的旧结果先可重现 | 模块实现者／独立兼容复核 |
| 等价迁移 | 新模块承接原类/资源，保留旧模块，增加新BOM坐标 | C01—C13；发现缺类/重复/行为变化停止切流 | 模块实现者／消费者验证 |
| 独立使用 | 保留既有工具依赖，使用调用方自备配置，不新增独立资源 | C14，容器独立不推导为运行依赖完全无Spring | 日志与脱敏实现者／独立进程验证 |
| Spring上下文接入 | wind-server 输出适配器与WindMDCAdapter共享源，默认Tracer移除旧投影 | C15，不替换用户旧配置；配套依赖一起迁移 | server/tracer实现者／场景验证 |
| 优化与灰度 | 每项5.3风险分别形成变化说明 | 原契约回归、监控告警与真实消费；不混入默认值升级 | 组件与接入应用维护者 |

灰度先按配套构建替换依赖并验证原配置，记录重复、丢失、字段变化、失败和延迟。出现偏差回滚整批配套依赖及配置，不能只换回旧日志JAR。object-mask本次没有异常体系变化。首版无数据回填/双写。旧坐标下线条件由实际消费者迁移结果另行决定，不能因新JAR测试通过自动删除。

本轮结构与链接检查只验证文档，不替代上述特征测试、契约测试和回归测试；没有运行结果就保持“待验证”。实施命令在真实模块和测试创建后按项目 JDK25/Maven 工具链给出，不提供虚构命令。
