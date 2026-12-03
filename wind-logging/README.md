# Wind 日志接入

本模块提供 Logback 的控制台、文件、中间件分类、Kafka 和对象参数脱敏能力。业务继续使用 SLF4J，不需要调用额外的日志启动 API。

`logback-kafka-appender` 的生产代码、资源与坐标保持原样。应用迁移时将旧依赖替换为 `wind-logging`，不要同时引入两个实现 JAR；原 Java 包名、策略接口和 10 个 XML 路径保留。日志测试统一维护在 `tests` 模块。

## 依赖与原配置

```xml
<dependency>
    <groupId>com.wind.middleware</groupId>
    <artifactId>wind-logging</artifactId>
</dependency>
```

版本由 Wind BOM 管理。`wind-logging` 直接依赖 `logstash-logback-encoder`，为内置 XML 提供 JSON Encoder 和 Disruptor 异步 Appender，应用无需再为这些配置单独声明它。应用源码直接使用该库 API 或需要显式管理版本时，仍可保留直接声明。

本期组件面向 Logback。虽然本模块直接将 `logback-classic` 声明为 provided，但当前运行依赖仍通过 `wind-object-mask → wind-common → wind-tracer` 传递引入它。因此当前制品尚未实现日志后端独立；消费者应核对最终依赖树，不能仅依据 provided 判断后端是否存在。

原 Spring 应用继续使用原 `logback-spring.xml`：

```xml
<configuration>
    <include resource="com/wind/logging/logback/wind.xml"/>
    <include resource="com/wind/logging/logback/profiles/logback-${SPRING_PROFILES_ACTIVE}.xml"/>
</configuration>
```

原 `spring.kafka.log.*`、`logging.file.path`、JVM 禁用开关及自定义 Encoder、KeyingStrategy、DeliveryStrategy、fallback Appender 继续有效。Kafka 在原 profile 中默认启用；本地禁用仍使用 `-Dspring.logging.logback.kafka-appender.enabled=false`。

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

此修复保留原10个XML资源路径及缺省行为，但 `wind.xml` 和 `app-appender.xml` 已与旧模块文本不同。旧 `logback-kafka-appender` 资源不修改。

## 非 Spring 应用

组件可由应用自行装配，不要求启动 Spring 容器。当前复用 wind-core 的变量接口和原 object-mask，其传递依赖仍包含 Spring 工具库；“运行依赖完全没有 Spring JAR”目前未达成。此前 object-mask 去依赖改动已回滚，本次 MDC 接入不修改它。

非 Spring 应用由使用者自行编写标准 `logback.xml`，选择 Appender、Encoder、属性、路由及关闭方式，并核对所选依赖闭包。本模块暂不提供内置 standalone 配置入口。

原 `wind.xml` 中的 `springProperty` 和 Boot 转换器需要 Spring 日志初始化，不能直接用标准 Joran 加载。logstash encoder 已由本模块传递提供；调用方自备配置可以按需使用它的 Encoder 和异步 Appender。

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

`MaskingMessageConverter.LOG_MASK_RULE_REGISTRY` 仍是日志规则注册入口。object-mask 保留原依赖；本次按已确认范围修复独立注解识别和内置 Map 字段打印隔离，不恢复此前整批脱敏改造。

## 测试位置

日志测试位于 [tests/src/test/java/com/wind/logging/logback](../tests/src/test/java/com/wind/logging/logback)，配套 XML 位于 [tests/src/test/resources](../tests/src/test/resources)。tests 只依赖新日志实现；两处原来相同的 MaskingMessageConverterTests 和 logback.xml 合并为一份。Spring Boot、logstash encoder 等测试依赖由 tests 模块提供，生产资源仍在各日志模块的 src/main/resources。

## 本轮修复与边界

新模块修复了有效系统属性补读后仍无法启动、停止期间晚到 Producer 泄漏和重启资源串用；消息转换保留 Throwable 占位参数，补齐部分容器和注解漏脱敏场景。详细保护范围与实际验证见[设计](../docs/design/wind-logging.md)和[实施记录](../docs/design/wind-logging-progress.md)。

字段上的 `@Sensitive` 与类上的 `@Sensitive(names=...)` 均可独立触发规则，只有空类标记时不会默认脱敏全部字段。打印器调用内置 `MapObjectMasker` 前复用 `WindDeepCopyUtils` 复制字段输入，保护原嵌套 Map/List；直接使用 `MapObjectMasker` 仍按原契约修改输入。自定义 masker 的副作用仍由其契约决定，未扩大为任意对象无副作用保证。

已注册敏感 DTO 直接作为参数，或放入 List、Object[]、Map 值及其组合，都进入同一对象规则处理。Map 值包装不会要求使用者重复注册 DTO 规则；没有命中对象或容器规则时继续保留原 formattedMessage。该转换器作用于使用它的 `%msg` 输出，不自动扫描任意字符串、MDC、异常堆栈或 Map 键，也不提供调用瞬间的参数深快照。

Map 的 String 键使用 `Map.class` 通用规则或已有字段级 Map 规则，不新增具体 Map 运行类型的逐键覆盖与回退层。仅注册 `LinkedHashMap.class` 等具体类型不会触发键脱敏；Map 值中的敏感 DTO 仍按其自身规则处理。

直接使用 KafkaAppender 时，支持延迟处理的事件会在异步交接前原地准备 MDC、线程名等字段，仍向策略和 fallback 传递原事件。普通 Kafka stop 不关闭共享 fallback；LoggerContext 复位或关闭时停止仍挂接的失败目标，其他 Context 的失败目标生命周期由调用方管理。

通过 SLF4J 生成的事件由 Logback 提供所需元数据；手动构造 LoggingEvent 时应提供 LoggerContext 或显式 MDC 快照，满足延迟处理契约。

以下能力尚未被本轮实现或证明：

- 任意自定义异步组合、任意线程池的上下文自动传播，以及共享可变上下文的并发写隔离。
- 发送与关闭之间的完整在途排空保证、任意自定义异步 fallback 的反馈隔离、持久补投。
- 原脱敏失败回退的安全收敛、任意用户 masker 无副作用、调用时对象深快照。
- TurboFilter 等级探测不修改 MDC：为兼容原 `%X` 和 Sifting 读取点，目前仍保留这个副作用。

Kafka 专项修正已移除内部自日志延迟队列：`org.apache.kafka` 及其子包日志不进入当前 Kafka 目标，也不转发失败 Appender；原文件/控制台路由仍可输出它们。只有 Kafka 目标的应用需另外配置本地输出才能保留这些诊断。普通业务日志不受该命名空间规则影响。

内置异步发送策略每次发送最多通知一次失败；失败处理自身抛出的异常不触发第二次通知。Appender 使用 Logback 原生同线程重入保护，防止自定义工厂或策略打日志后等待自身创建；保护在同一实例重启时保持，不增加发送队列。

Kafka 发送失败的诊断与 fallback 分开：fallback 接收原事件，Appender 在其后独立尝试向 Logback Status 报告失败及异常类型，不要求挂接 fallback。诊断复用 Logback 默认限频窗口，当前每个 Appender 每 30 分钟最多两次；限频不减少失败事件分发，同一实例重启也不重置窗口。新增状态只关联 Appender 并记录异常类型，不包含日志正文、Producer 配置或异常原文。StatusListener 的普通运行异常不改变原 fallback 结果，但监听器仍同步执行，应尽快返回。

Status 是有限的进程内诊断，不是告警或完整失败计数；可通过当前 LoggerContext 的 StatusManager 查询，若要控制台实时显示，可在 Logback 配置中添加原生监听器：

```xml
<statusListener class="ch.qos.logback.core.status.OnConsoleStatusListener"/>
```

此监听器显示所有组件状态。若自定义监听器抛异常，Logback 可能未保存本条状态；自定义 DeliveryStrategy 未回调的失败也无法由 Appender 推断。配置和 Producer 创建失败仍使用原诊断路径，不重复报告为 Kafka 发送失败。

HostName、ContextName 内置 key 策略每次返回缓存键的独立副本，调用方修改结果不会污染后续消息；原四字节 hash、null 和生命周期行为保持。

旧 Appender 的自定义生命周期与默认超时未被统一改写。Kafka 模拟 Producer 测试不等于真实 broker、网络或生产吞吐验收。
