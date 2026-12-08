# 应用日志与 Kafka 输出

服务日志需要同时满足本地排障和集中查询。`wind-logging` 接收 Logback 事件，按配置把同一事件输出到控制台、滚动文件和 Kafka。Kafka 中的 JSON 消息包含应用名、级别、正文和追踪字段，日志平台消费后可以写入 Elasticsearch，供 Kibana 检索。

本页统一说明 `wind-logging` 的接入、配置、上下文适配和扩展边界。业务继续使用 SLF4J，不需要额外的日志启动 API。旧 `logback-kafka-appender` 模块已移除，已有应用需替换依赖，并排除传递引入的旧 JAR。业务日志内容和异常记录方式见[日志编写规范](../development/logging.md)。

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

日志里记录哪些业务信息由应用选择，Trace 模块负责请求作用域与上下文传播，日志适配层负责让事件读取这些值。部署环境提供 Kafka 地址与 topic，日志平台负责接收后的存储和查询。[请求追踪](request-tracing.md) · [输出配置](../../wind-logging/src/main/resources/com/wind/logging/logback/app-appender.xml)

### 消息脱敏发生在哪里

`wind.xml` 将 `%msg` 配置为 `MaskingMessageConverter`。当 `log.info("客户 {}", customer)` 传入带脱敏规则的对象时，转换器先处理对象参数，再把结果填进消息模板。规则可以通过 `@Sensitive` 声明，或注册到 `MaskingMessageConverter.LOG_MASK_RULE_REGISTRY`。这个注册表用于日志输出，HTTP 响应脱敏使用另一个注册表。

已经拼成 String 的消息只会按原文输出，MDC 字段和异常堆栈也分别由各自的编码配置处理。转换器处理对象参数失败时会回退到原始格式化消息，因此应用仍需选择适合写入日志的内容。[消息转换器](../../wind-logging/src/main/java/com/wind/logging/logback/mask/MaskingMessageConverter.java) · [对象脱敏规则](../../object-mask/src/main/java/com/wind/mask/MaskRuleRegistry.java)

### 文本与 JSON 使用同一份追踪信息

控制台和文件 pattern 从事件可见的 MDC 数据读取 `__traceId__`。Kafka 编码器将它写成 `A-TraceId`，并保留 `spanId`、`parentSpanId`、应用名、线程、请求来源和消息正文等字段。因此用 HTTP 响应头的 `Wind-Trace-Id` 检索集中日志时，对应的是 `A-TraceId` 字段。

当前默认 Trace 使用 ScopedValue，共享变量不会自动复制到原生 `org.slf4j.MDC`。显式引入 `wind-logging` 且使用当前 `wind-server`、Logback 时，启动监听器在 Boot 日志初始化后安装事件读取适配器，将 Trace 变量与原生 MDC 合并。单看 `MDC.get("__traceId__")` 为空，也不能判断最终日志是否缺少追踪字段。用实际输出验证，线程间传播按[请求追踪手册](request-tracing.md)处理。[日志接入监听器](../../wind-server/src/main/java/com/wind/server/logging/WindLoggingApplicationListener.java)

## 在 Spring Boot 中启用输出

以下步骤适用于使用 Logback 的 Spring Boot 应用。先配置 Wind BOM，并准备应用能够连接的 Kafka 地址和可写的 topic。示例使用 `catalog-logs`。[Maven 依赖配置](../getting-started/existing-project.md)

### 添加日志组件

在启动模块的 `pom.xml` 中添加下面的依赖。它提供 Wind 的 appender 和 XML 配置，并传递引入 `logstash-logback-encoder`，提供 JSON 编码器和异步 appender。版本由 Wind BOM 管理。

```xml
<dependency>
    <groupId>com.wind.middleware</groupId>
    <artifactId>wind-logging</artifactId>
</dependency>
```

`wind-server` 对日志模块是可选依赖，应用需显式引入 `wind-logging`。JSON 编码器已由本模块提供；应用直接使用该库 API 或需要管理版本时，可保留直接依赖。升级后核对实际 JAR、XML 来源以及文本和 Kafka 输出。

### 日志后端与依赖

当前组件面向 Logback。虽然本模块直接将 `logback-classic` 声明为 provided，但当前运行依赖仍通过 `wind-object-mask → wind-common → wind-tracer` 传递引入它。因此当前制品尚未实现日志后端独立；消费者应核对最终依赖树，不能仅依据 provided 判断后端是否存在。

### 配置 Logback

在启动模块的 `src/main/resources/logback-spring.xml` 中放入下面的内容。Wind 模板已经带有这个文件，补齐依赖即可使用。已有自定义 Logback 配置的服务，先核对现有的 root logger 和 appender，再合并需要的配置。

```xml
<?xml version="1.0" encoding="UTF-8"?>
<configuration>
    <include resource="com/wind/logging/logback/wind.xml"/>
    <include resource="com/wind/logging/logback/profiles/logback-${SPRING_PROFILES_ACTIVE}.xml"/>
</configuration>
```

第二个 include 按 `spring.profiles.active` 的完整值选择文件。内置配置支持 `dev`、`sit`、`pre`、`prod` 四个单独的值。使用其他名称或同时启用多个 profile 时，把第二个 include 改成自己要使用的具体文件，例如 `com/wind/logging/logback/profiles/logback-dev.xml`。[内置 profile 配置](../../wind-logging/src/main/resources/com/wind/logging/logback/profiles)

原 `spring.kafka.log.*`、`logging.file.path`、JVM 禁用开关及自定义 Encoder、KeyingStrategy、DeliveryStrategy、fallback Appender 继续有效。Kafka 在原 profile 中默认启用；本地禁用仍使用 `-Dspring.logging.logback.kafka-appender.enabled=false`。

### 设置 Kafka 地址和 topic

将 Kafka 地址和 topic 放在 JVM 启动参数中，IDE 中填写到 VM options。日志初始化时就会用到这两个值，不能依赖后续加载的应用配置或 Nacos 配置。下面的地址替换成自己的 broker 地址，topic 填写最终名称。

```sh
java -Dspring.application.name=catalog \
     -Dspring.profiles.active=dev \
     -Dspring.kafka.log.bootstrap-servers=127.0.0.1:9092 \
     -Dspring.kafka.log.topic=catalog-logs \
     -jar catalog.jar
```

`KafkaAppenderConfig` 的补取逻辑先读同名 JVM 系统属性，再读同名环境变量；这里不做大写下划线转换，也不展开 `${spring.application.name}`。部署工具使用环境变量管理参数时，可在启动命令中写 `-Dspring.kafka.log.bootstrap-servers="$KAFKA_LOG_SERVERS" -Dspring.kafka.log.topic="$KAFKA_LOG_TOPIC"`，由 shell 传入实际值。[参数读取实现](../../wind-logging/src/main/java/com/wind/logging/logback/kafka/KafkaAppenderConfig.java)

启动应用后，在业务方法里输出一条容易辨认的 INFO 日志，例如 `日志接入检查 catalog-01`。同一条正文应出现在控制台和 `${user.home}/logs/catalog/catalog.log` 中。消费 `catalog-logs` 时，应找到包含这条正文的 JSON 消息，其中 `appName` 为 `catalog`，`message` 为日志正文。

三种输出的出现时间由各自的异步处理决定。确认 Kafka 发送时，应实际消费 topic 检查消息。[Kafka 消息字段与生产者参数](../../wind-logging/src/main/resources/com/wind/logging/logback/kafka-appender.xml)

## 本地只输出控制台和文件

本地运行时，可以通过 JVM 参数关闭 Kafka 发送。将参数放在 `-jar` 前，JAR 名替换成应用的可执行包。

```sh
java -Dspring.logging.logback.kafka-appender.enabled=false -jar catalog.jar
```

IDE 运行配置中把同一项 `-D` 参数填入 VM options。再次启用 Kafka 时移除该参数并重启。

## 非 Spring 应用

组件可由应用自行装配，不要求启动 Spring 容器。当前复用 wind-core 的变量接口和原 object-mask，其传递依赖仍包含 Spring 工具库；“运行依赖完全没有 Spring JAR”目前未达成。

非 Spring 应用由使用者自行编写标准 `logback.xml`，选择 Appender、Encoder、属性、路由及关闭方式，并核对所选依赖闭包。本模块暂不提供内置 standalone 配置入口。

原 `wind.xml` 中的 `springProperty` 和 Boot 转换器需要 Spring 日志初始化，不能直接用标准 Joran 加载。logstash encoder 已由本模块传递提供；调用方自备配置可以按需使用它的 Encoder 和异步 Appender。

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

### 覆盖文件与滚动配置

完整 `wind.xml` 入口默认保留30天历史、每个滚动策略20GB归档上限、单文件10MB；应用可通过 Boot 的 `logging.logback.rollingpolicy.max-history`、`total-size-cap`、`max-file-size` 覆盖，`logging.pattern.file/console` 也优先于内置默认格式。20GB不是整个日志目录共用的总额度。

`logging.file.path` 只指定目录时，主文件仍为 `{目录}/{应用名}.log`。`logging.file.name` 可以单独指定主文件；错误文件默认仍为 `{目录}/{应用名}-error.log`。主归档使用标准 `logging.logback.rollingpolicy.file-name-pattern`，错误归档使用 **Wind 扩展** `logging.logback.rollingpolicy.error-file-name-pattern`，避免两者误用同一归档路径。自定义归档模式应包含日期和分片索引，例如：

```properties
logging.file.path=/var/log/myapp
logging.logback.rollingpolicy.max-history=14
logging.logback.rollingpolicy.max-file-size=20MB
logging.logback.rollingpolicy.total-size-cap=5GB
logging.logback.rollingpolicy.file-name-pattern=/var/log/myapp/archive/app.%d{yyyy-MM-dd}.%i.gz
logging.logback.rollingpolicy.error-file-name-pattern=/var/log/myapp/archive/error.%d{yyyy-MM-dd}.%i.gz
```

本模块保留原 10 个 XML 资源路径；文件属性覆盖和归档规则以当前 `wind.xml`、`app-appender.xml` 为准。

普通日志与错误日志各自使用滚动策略，错误事件也可能同时进入普通文件。Kafka topic 的保留时间和日志平台的索引生命周期由各自服务配置。[滚动规则](../../wind-logging/src/main/resources/com/wind/logging/logback/app-appender.xml) · [日志属性](../../wind-logging/src/main/resources/com/wind/logging/logback/wind.xml)

Kafka 发送采用异步策略。发送异常会产生限频的 Logback Status 诊断，并调用已配置的失败输出 appender；诊断不依赖失败输出配置。默认 XML 未配置失败输出 appender。控制台和文件仍按各自的输出链处理事件，模块没有从本地文件重新投递 Kafka 的流程。需要补投日志时，由采集或日志平台安排。[发送策略](../../wind-logging/src/main/java/com/wind/logging/logback/kafka/delivery/AsynchronousDeliveryStrategy.java) · [Kafka appender](../../wind-logging/src/main/java/com/wind/logging/logback/kafka/KafkaAppender.java)

## 只读日志上下文

`WindMDCAdapter` 实现 SLF4J 的 `MDCAdapter`，构造参数为 `ReadonlyContextVariables`。每次读取当前源，MDC 写入只保存在适配器自己的普通 ThreadLocal 中，不修改 WindTracer。

```java
MDCAdapter mdc = new WindMDCAdapter(WindTracer.TRACER);
WindTracer.TRACER.run(() -> {
    WindTracer.TRACER.putVariable("tenantId", "tenant-a");
    try {
        mdc.put("tenantId", "local-tenant");
        // mdc.get("tenantId") 为 local-tenant，Tracer 中仍是 tenant-a。
        mdc.remove("tenantId");
        // 删除本地覆盖后，mdc.get("tenantId") 重新读到 tenant-a。
    } finally {
        mdc.clear();
    }
});
```

导入 `org.slf4j.spi.MDCAdapter`、`com.wind.logging.mdc.WindMDCAdapter` 和 `com.wind.trace.WindTracer`。也可以传入应用已有的 `ReadonlyContextVariables`。适配器持有稳定的源引用，不缓存某次请求的 `writeView()`；源的存储与作用域由源负责。

- `put/remove/clear/setContextMap` 只清改当前线程的本地字段；所有字段本地优先，删除本地值后重新显示源值。null 是明确的本地覆盖；`setContextMap(null)` 清空本地 Map。
- 通用适配器不识别身份键，`__traceId__ / __spanId__ / __parentSpanId__` 同样允许本地覆盖。Server 同样直接合并这些字段，不再根据 Trace 属性纠正身份副本；删除或覆盖副本会反映到日志。
- 栈委托 SLF4J 的 `ThreadLocalMapOfStacks`，不再向源写入 `.deques` 内部项。Map 与同名栈独立，分别由 `clear` 和 `clearDequeByKey` 清理。
- 本地 Map 和栈不跨线程继承，也不随 Tracer 作用域退出自动清除。复用线程时由调用方清理；Tracer 上下文仍须通过现有任务装饰器显式传播。
- `get/getCopyOfContextMap` 保留源的无绑定异常；本地写入、清理和栈操作不访问源。快照先浅复制并合并，再格式化选中的值，不深复制业务对象。

`wind-server` 在 Boot 日志初始化后安装事件读取适配器，应用须依赖 `wind-logging`。原生 `org.slf4j.MDC` 继续使用原 Provider：`MDC.put` 写入其线程本地字段，日志事件读取时与只读 Tracer 合并，所有本地字段优先，包括身份字段。直接创建的 WindMDCAdapter 是独立实例，不会自动替换原生 MDC Provider。

TraceMdcBridge 已移除，Tracer 不再写入或清空原生 MDC。内置模板使用 `%X{__traceId__:-}`、`%X{__spanId__:-}`、`%X{__parentSpanId__:-}`；Kafka JSON 的输出字段仍为 `A-TraceId`、`spanId`、`parentSpanId`。不提供旧 MDC 键别名，自定义模板须同步调整。

直接输出、AsyncAppender 和 Disruptor 复用事件准备过程，在异步交接前固定快照。自定义异步 Appender 同样必须准备事件，不能到输出线程再读取调用方上下文。普通线程池不会自动传播 Tracer，ScopedValue 绑定也不保证其内部可变变量的并发写隔离。

构造器可接收 `Function<Object, String>` 统一指定文本表示；默认转换与源访问错误继续传播。Server 的输出策略仅隔离单字段格式化的 RuntimeException，使用 `[MDC_VALUE_UNAVAILABLE]` 并报告限频状态，不记录字段值或异常原文；源错误和 Error 继续传播。重入日志合并原生 MDC 与上下文中的 String/null 字段，跳过其他对象，不再触发业务对象格式化；通常身份副本是 String，因此仍可进入重入日志。

### 排查 userAgent 为空

当前 HTTP 链路读取请求头 `User-Agent`，保存为共享变量 `userAgent`，Kafka JSON 按 `%X{userAgent:-}` 输出。字段是原始字符串 `userAgent`，不自动生成 ELK 的 `user_agent.name` 等解析字段。没有请求头时输出空字符串；在请求scope外打日志也可能没有请求字段。

若同一条日志的 `A-TraceId` 和 `requestUrl` 正常但只有 `userAgent` 空，先确认请求实际带头，并核对测试/部署包中的 wind-web 是否包含 `3be0849f` 的键名修复；旧实现曾存成 `User-Agent`，与JSON读取键不同。版本号相同的SNAPSHOT不能证明二进制相同。原生 `MDC.get("userAgent")` 空也不能单独判断日志失败，因为ScopedValue通过事件读取接入。

测试环境可向会产生日志的现有HTTP接口发送固定 `User-Agent: Wind-UA-Probe/1.0` 和唯一 `Wind-Trace-Id`，先看对应Kafka JSON的 `userAgent`，再看ELK原始 `_source`。Kafka有值而ELK无值时再查采集解析/重命名；Kafka即为空时回查请求头、运行构件与日志产生的位置。不要只据Kibana某个展示列下结论。

## 组件职责

- `KafkaAppenderConfig` 接收原 XML 和 setter 配置，补齐缺值后校验。
- `KafkaAppender` 负责事件到 Kafka 记录的适配；私有生命周期对象管理 Producer 的懒创建、发布、关闭和重启隔离。用户策略、Encoder、泛型事件及子类扩展保持可用。
- `MaskingMessageConverter` 对命中规则的对象参数生成脱敏文本，再遵循 SLF4J 格式化语义。没有命中时保留事件原 formattedMessage；它不是 MDC、异常堆栈或任意字符串的通用脱敏器。
- `MiddlewareTagTurboFilter` 按“中间件类型 → logger 前缀集合”配置，将类别写入 MDC 的 `__middlewareType__`；JSON 字段仍为 `middlewareType`。重叠映射选择最长前缀，实际文件路由仍由 XML 的 logger/Appender/additivity 决定，`mapping(type, loggerPrefixes...)` 注册或替换该类型整组前缀，不会自动创建新路由；相同前缀不能同时归属两个类型。 内置类别包括 OSS、KMS、ElasticJob、Redisson，以及 Nacos、RocketMQ、Kafka、Sentinel、Redis（Lettuce/Jedis）、RabbitMQ、ZooKeeper（含 Curator）、Dubbo、Hikari、Druid、Quartz；RocketMQ 的 `RocketmqClient/RocketmqRemoting/RocketmqCommon` 等固定 logger 名称也可识别。识别只作用于进入当前 Logback 的事件，不自动接管中间件独立日志系统。

`MaskingMessageConverter.LOG_MASK_RULE_REGISTRY` 仍是日志规则注册入口。对象规则及容器处理边界见下文。

## 扩展与运行边界

### 脱敏规则与容器

消息转换保留 Throwable 占位参数，具体脱敏范围如下。

字段上的 `@Sensitive` 与类上的 `@Sensitive(names=...)` 均可独立触发规则，只有空类标记时不会默认脱敏全部字段。打印器调用内置 `MapObjectMasker` 前复用 `WindDeepCopyUtils` 复制字段输入，保护原嵌套 Map/List；直接使用 `MapObjectMasker` 仍按原契约修改输入。自定义 masker 的副作用仍由其契约决定，未扩大为任意对象无副作用保证。

已注册敏感 DTO 直接作为参数，或放入 List、Object[]、Map 值及其组合，都进入同一对象规则处理。Map 值包装不会要求使用者重复注册 DTO 规则；没有命中对象或容器规则时继续保留原 formattedMessage。该转换器作用于使用它的 `%msg` 输出，不自动扫描任意字符串、MDC、异常堆栈或 Map 键，也不提供调用瞬间的参数深快照。

Map 的 String 键使用 `Map.class` 通用规则或已有字段级 Map 规则，不新增具体 Map 运行类型的逐键覆盖与回退层。仅注册 `LinkedHashMap.class` 等具体类型不会触发键脱敏；Map 值中的敏感 DTO 仍按其自身规则处理。

脱敏失败仍回退原始格式化消息，不保证回退结果已经脱敏，也不保证任意用户 masker 无副作用或调用时的对象深快照。

### 异步事件与生命周期

Kafka 配置在补读系统属性后校验；Producer 生命周期隔离停止期间的晚到实例与重启实例。

直接使用 KafkaAppender 时，支持延迟处理的事件会在异步交接前原地准备 MDC、线程名等字段，仍向策略和 fallback 传递原事件。普通 Kafka stop 不关闭共享 fallback；LoggerContext 复位或关闭时停止仍挂接的失败目标，其他 Context 的失败目标生命周期由调用方管理。

通过 SLF4J 生成的事件由 Logback 提供所需元数据；手动构造 LoggingEvent 时应提供 LoggerContext 或显式 MDC 快照，满足延迟处理契约。

以下能力不在当前保证范围内：

- 任意自定义异步组合、任意线程池的上下文自动传播，以及共享可变上下文的并发写隔离。
- 发送与关闭之间的完整在途排空保证、任意自定义异步 fallback 的反馈隔离、持久补投。
- TurboFilter 等级探测不修改 MDC：为兼容原 `%X` 和 Sifting 读取点，目前仍保留这个副作用。

自定义 Appender 的生命周期与超时仍由其实现负责。Kafka 模拟 Producer 测试不等于真实 broker、网络或生产吞吐验收。

### Kafka 自日志与失败诊断

当前 KafkaAppender 不维护内部自日志延迟队列：`org.apache.kafka` 及其子包日志不进入当前 Kafka 目标，也不转发失败 Appender；原文件/控制台路由仍可输出它们。只有 Kafka 目标的应用需另外配置本地输出才能保留这些诊断。普通业务日志不受该命名空间规则影响。

内置异步发送策略每次发送最多通知一次失败；失败处理自身抛出的异常不触发第二次通知。Appender 使用 Logback 原生同线程重入保护，防止自定义工厂或策略打日志后等待自身创建；保护在同一实例重启时保持，不增加发送队列。

Kafka 发送失败的诊断与 fallback 分开：fallback 接收原事件，Appender 在其后独立尝试向 Logback Status 报告失败及异常类型，不要求挂接 fallback。诊断复用 Logback 默认限频窗口，当前每个 Appender 每 30 分钟最多两次；限频不减少失败事件分发，同一实例重启也不重置窗口。发送失败状态只关联 Appender 并记录异常类型，不包含日志正文、Producer 配置或异常原文。StatusListener 的普通运行异常不改变原 fallback 结果，但监听器仍同步执行，应尽快返回。

Status 是有限的进程内诊断，不是告警或完整失败计数；可通过当前 LoggerContext 的 StatusManager 查询，若要控制台实时显示，可在 Logback 配置中添加原生监听器：

```xml
<statusListener class="ch.qos.logback.core.status.OnConsoleStatusListener"/>
```

此监听器显示所有组件状态。若自定义监听器抛异常，Logback 可能未保存本条状态；自定义 DeliveryStrategy 未回调的失败也无法由 Appender 推断。配置和 Producer 创建失败仍使用原诊断路径，不重复报告为 Kafka 发送失败。

### 键策略扩展

HostName、ContextName 内置 key 策略每次返回缓存键的独立副本，调用方修改结果不会污染后续消息；原四字节 hash、null 和生命周期行为保持。

## 测试与设计资料

日志测试统一位于 [tests/src/test/java/com/wind/logging](../../tests/src/test/java/com/wind/logging)，配套 XML 位于 [tests/src/test/resources](../../tests/src/test/resources)。`tests` 只依赖 `wind-logging` 日志实现，并提供 Spring Boot、logstash encoder 等测试依赖；生产资源位于 `wind-logging/src/main/resources`。历史设计、修复范围和验证结果见[设计](../design/wind-logging.md)和[实施记录](../design/wind-logging-progress.md)。

本模块 fork 自 [danielwegener/logback-kafka-appender](https://github.com/danielwegener/logback-kafka-appender)。

[返回 Wiki](../README.md)
