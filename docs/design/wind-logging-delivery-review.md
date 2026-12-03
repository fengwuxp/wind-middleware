# Wind 日志重构交付审查

日期：2026-12-03。结论基于当前工作区日志相关候选，不代表已提交、已部署或线上故障已解决。

## 交付结论

现阶段作为 Wind 的 **Logback 日志接入组件**，模块划分、公开扩展与上下文边界基本合理，可以继续测试环境验证。本轮发现的一项新增性能回归和一项既存失败路径缺陷已按用户授权修复，依赖说明已校准。代码回归与独立复核通过；完整零 Spring、后端独立及真实部署验证仍不据此宣称完成，见文末修复记录。

当前 235 项回归全通过，不能覆盖专项反例暴露的缺口。没有证据说明这两项缺陷就是此前线上 Trace 缺失的原因。

## 当前目标与范围

以用户后续明确决定为准，不继续采用早期已撤回的设计。

| 目标 | 当前实现与判断 |
| --- | --- |
| 应用统一使用 SLF4J | 已实现；不新增日志启动 API。实现层当前支持 Logback，Log4j2 未实现。 |
| 单个 wind-logging 模块 | 按 mdc、logback.kafka、mask、middleware 分包，当前规模无需拆成更多模块。 |
| 应用和中间件日志接入 | 提供控制台、文件、Kafka、分类和对象参数脱敏。ELK 是下游消费目标，当前没有直写 ELK 或数据库的能力。 |
| 只读 Trace 与独立 MDC 写入 | WindMDCAdapter 读取 ReadonlyContextVariables；所有键由线程本地值覆盖，清理本地值后重新显示源值，不回写 Tracer。 |
| Trace 身份与事件输出 | WindTraceContext 构造时保存身份副本；Server 从真实身份属性校正事件。使用 __traceId__/__spanId__/__parentSpanId__，不提供旧键别名。 |
| Spring 集成 | wind-server 在 Boot 日志初始化后安装事件读取适配器；原生 MDC Provider 保留。 |
| 非 Spring 独立使用 | 不要求启动 Spring 容器，消费者自行配置；运行依赖完全没有 Spring JAR 尚未达成。 |
| 迁移旧日志模块 | 新坐标保留原类型、扩展签名和资源路径，两种 JAR 不能同时使用。工作区旧模块 Kafka XML 已被用户改为新身份键，不能再无条件声称旧资源逐字节未改。 |

明确不包含：全局替换 SLF4J Provider、任意线程池自动传播、持久日志补投、任意 masker 无副作用、完全防泄漏脱敏、零丢失队列、数据库 Appender，以及新的启动模式开关。

## 应收口的问题

### F1 · P2 · 新增回归：超限容器仍格式化所有成员

位置：[MaskingMessageConverter.prepareContainer](../../wind-logging/src/main/java/com/wind/logging/logback/mask/MaskingMessageConverter.java#L130)，以及 [ObjectMaskPrinter 的输出上限](../../object-mask/src/main/java/com/wind/mask/ObjectMaskPrinter.java#L291)。

转换器新增的容器预处理先逐项调用无规则对象的 toString；打印器之后才拒绝超过 128 项的集合。包含一个敏感 DTO 和 128 个普通对象的 List，最终只输出超限标记，但新实现仍执行全部 128 次普通对象格式化。

对照结果：同一依赖环境分别编译旧、新转换器，输出相同超限标记；旧实现 toString 调用为 **0**，新实现为 **128**。这不是单纯多分配一个集合，复杂或阻塞的 toString 会在每个输出目标放大日志开销。

最小建议：对已命中的超限容器，在成员预处理前沿用打印器的限额语义，保持超限标记；不要退回原始消息，也不要新增通用深复制框架。验证应覆盖超限 List/Object[]/Map、普通大小容器、敏感对象及异常成员。

证据：[旧输出](/private/tmp/wind-mask-production-review-d8rypz9x/old.log)、[新输出](/private/tmp/wind-mask-production-review-d8rypz9x/new.log)、[复现脚本](/private/tmp/wind-mask-production-review-d8rypz9x/run.py)。

### F2 · P2 · 既存缺陷：创建失败的诊断异常会跳过 fallback

位置：[KafkaAppender.ProducerLifecycle.get](../../wind-logging/src/main/java/com/wind/logging/logback/kafka/KafkaAppender.java#L347)。

Producer 创建失败后直接调用 addError。如果同步 StatusListener 抛 RuntimeException，该异常会使 get 提前退出，原事件无法进入 append 中的 fallback 分支。发送失败路径已隔离诊断异常，创建失败路径没有同样保证。

真实 Appender＋MockProducer/创建失败替身反例：一条日志、Producer 工厂抛错、对应状态监听器再抛错，**fallbackEvents=0**，Appender 仍处于 started 状态。旧模块也存在此问题，不能描述成本轮新引入的回归，但当前交付仍保留了它。

最小建议：隔离这一次状态报告的普通运行异常，让原创建失败仍返回到 fallback；保留原创建重试和 Error 传播语义。补充有、无异常状态监听器的创建失败回归。

证据：[执行结果](/private/tmp/wind-kafka-cr-gw29a1tf/observed.log)、[复现源码](/private/tmp/wind-kafka-cr-gw29a1tf/KafkaFailureBoundaryProbe.java)。

### F3 · P2 · 目标与交付承诺不符：实际仍带入 Logback 和 Spring

位置：[wind-logging POM](../../wind-logging/pom.xml#L19)、[wind-tracer POM](../../wind-tracer/pom.xml#L19)、[README 的后端声明](../../wind-logging/README.md#L18)。

仅依赖 wind-logging 的隔离消费者，使用当前 reactor POM 执行 runtime dependency:tree，确认存在：

```text
wind-logging → wind-core → spring-core
wind-logging → wind-object-mask → wind-common → spring-context
wind-logging → wind-object-mask → wind-common → wind-tracer → logback-classic
```

wind-logging 自己把 logback-classic 标为 provided，并不能阻止其他 compile 路径将它带入消费应用。因此 README 所说“不自动选择日志后端”不成立；完整零 Spring 依赖的早期目标也未完成。

这不阻止当前 Logback 应用试用，但会影响消费者替换 SLF4J 后端、选择运行依赖及未来 Log4j2 接入。最小处理先明确交付定位并修正文档；若仍要求后端独立或完全零 Spring，再在单独授权范围内收敛依赖，并以仅依赖该模块的消费者运行闭包验证。不能借此再次批量改造 object-mask。

证据：[当前 reactor 的消费者运行依赖](/private/tmp/wind-logging-delivery-cr-1nnd9861/consumer-runtime.log)。

## 设计、抽象与使用判断

| 维度 | 判断 |
| --- | --- |
| 能力定位 | 现阶段是 Logback 接入组件加通用 MDC 适配能力；尚不能宣传为已实现所有日志后端与存储的统一平台。 |
| 责任边界 | Tracer 管身份与作用域；通用 Adapter 管只读源和本地覆盖；Server 管原生日志事件合并；Kafka 组件管编码后投递与生命周期；XML 管输出路由。边界成立。 |
| 模块依赖 | 未新增 tracer→logging 反向依赖，Server 组合两者合理；但实际传递依赖仍较重，见 F3。 |
| MDC 抽象 | ReadonlyContextVariables 已足够，不需要新的 Carrier、Context SPI 或模式枚举。ThreadLocal 本地覆盖和 SLF4J 原生栈符合最新要求。 |
| Server 与通用 Adapter | 二者都合并字段，但语义不同：前者保留 Provider 存储、真实身份、容错和事件快照；后者提供独立实例。不能仅因相似而硬合并，也不必新增共享框架。 |
| Kafka 扩展 | Encoder、DeliveryStrategy、KeyingStrategy、fallback 和原泛型事件保留；既有扩展入口有真实用途。内部生命周期不泄露为公共接口，当前分工合理。 |
| 易用性 | 常规应用仍用 SLF4J。必须讲清直接 new WindMDCAdapter 不会替换全局 MDC；MDC.get 只读原生状态；日志事件读取时合并 Trace，%X 使用该事件快照。单看类名不能推断全局接管。 |
| 易理解性 | delegate 表达委托关系；去掉身份特例和共享栈保留键后更清楚。历史设计文档存在多版决策与旧兼容表述，正式交付应以当前 README/本报告的边界为准并精简过期承诺。 |
| 扩展性 | 当前通过厂商原生配置及少量扩展点组合足够；无需现在拆模块或添加通用目标路由层。Log4j2 等将来接入应单独验证 Provider 与事件读取语义，不能从 MDCAdapter 接口存在推出已支持。 |

## 已验证成立的实现

- 委托标准 MDC 操作保持原生 Logback 行为；只在 getPropertyMap 中增强事件，普通字段本地优先、身份由当前 Trace 校正。根上下文移除旧父身份。
- 格式化前固定选中值，被覆盖对象不格式化；重入只读取原生字段与真实身份，finally 释放标记。普通格式化失败有占位和限频诊断，Error 继续传播。
- 每个日志事件在异步交接前固定 MDC；直接、原生 AsyncAppender、Disruptor、HTTP 请求与显式平台任务传播均有行为验证。
- Kafka 懒创建、停止后晚到资源回收、重启代次隔离、失败通知去重和缓存 key 独立副本有回归；未发现这些差量的新阻塞问题。
- 注解脱敏入口修复与内置 Map 脱敏输入隔离符合已确认范围；不扩张用户 masker 契约。
- 日志属性覆盖、主/错误归档隔离、profile 路由与 JSON 输出有现成集成验证。

## 必须随交付说明的限制

1. 消息、线程和日志输出是不同传播边界。普通线程须显式装饰；业务 Map 是执行时浅复制，不能当提交时深快照。用户未使用的 virtual 组合断链属于既存待办，不能解释本次平台线程现象。
2. 三项常量值变化也改变 RocketMQ 消息属性，不仅改变 %X。按用户决定不做旧键兼容，因此发布需协调生产消费端和下游 clean 重编译；public static final String 会被内联。既有 RocketMQ 容器未使用读出的 traceId 绑定上下文是独立旧问题，本次没有修复。
3. 脱敏只覆盖选中的对象参数与规则；普通字符串、MDC、异常堆栈、%m/%message 别名不自动纳入。既有失败路径可能回退原文，不能作为“所有敏感数据必不输出”的安全保证。
4. 异步队列满可丢日志；原生 AsyncAppender 的 neverBlock=true 也不能解释为不丢。Kafka send 可能等待元数据/缓冲区，外层异步只把阻塞转到消费者线程。
5. Kafka 无参 Producer.close 的等待不受外层 Disruptor 关闭宽限自动限制；发送/关闭总预算仍需实际部署评估。
6. 自定义 fallback 再向同一 Kafka 路由打日志可形成反馈。探针确认异步失败回调下，1条业务事件触发3次fallback诊断后累计发送4条；这是已披露的扩展限制，不将其冒充新增回归。仅增加线程 guard 不能保证跨异步队列无反馈。
7. 内置 XML 未泛化绑定 properties.* 或 SASL/SSL；自定义 producerConfig 可以承接这些配置。固定幂等与 acks/retries 配置必须满足 Kafka 自身约束。
8. 中间件分类只处理进入当前 Logback 的事件，不接管 SDK 独立日志系统，也不自动增加独立文件路由。Kafka 自身日志仍不会发回 Kafka 目标。
9. 新实现未重跑性能基准；旧报告已标记为历史数据。没有真实 broker、故障网络、完整 NoBe 部署或 ELK 样本，不能宣布线上丢 Trace 已解决。

## 本轮执行与证据

只执行前一请求已授权的常见识别补充：增加 Redis（Lettuce/Jedis）、RabbitMQ、ZooKeeper（含 Curator）、Dubbo、Hikari、Druid、Quartz 共10条前缀。保留既有分类和最长前缀规则，未扩大为 Netty、Spring 总包；测试保护这些公共库仍为 unknown。审查阶段未修改上述缺陷；随后经用户授权完成修复，见文末记录。

审查基线：HEAD `97b6de6a` 加工作区日志相关差量，71个路径（含删除与新测试）已记录 SHA-256。与 Kafka、上下文/依赖、脱敏/配置三个独立审查分片综合，不用多角色一致意见替代实测。

Open Code Review Delegation preview/rule 用于确定文件和规则；44个生产/配置文件进入其默认清单。默认排除的测试、删除桥文件和无标准扩展名的注册资源由人工源码审查与实际回归补充覆盖。工具只做本地确定性处理，没有调用外部 LLM，也不把工具输出当测试结果。

| 验证 | 本轮结果 |
| --- | --- |
| 扩充分类 RED | 31项中10项因新前缀尚未实现而失败，其余包括公共库unknown对照通过 |
| JDK 25 离线 package | 235 tests，0 failures，0 errors，0 skipped |
| 新旧超限容器对照 | 相同超限输出，旧toString 0次、新128次；F1已复现 |
| Kafka失败边界探针 | 创建失败+异常监听器时fallback 0；F2已复现 |
| 独立消费依赖 | runtime引入Logback及Spring；F3已确认 |
| 改动保护 | 生产、配置与测试代码散列不变；README仅补新增分类说明，暂存区不变；未提交、推送或部署 |

主要证据目录：[本轮证据](/private/tmp/wind-logging-delivery-cr-1nnd9861)。其中 `review-manifest.json`、`review.patch`、`delivery-regression-results.json`、`consumer-runtime.log`、`ocr-preview.json` 与 `ocr-rules.json` 可用于复核。

建议顺序：先修 F1 和 F2，再收口 F3 的定位与依赖承诺；补对应回归后重新审查受影响切片，然后在测试环境验证具体请求到 Kafka/ELK 的链路。无需再次扩大模块或引入新的上下文框架。


## 修复复核（2026-12-03）

- F1 已修复：ObjectMaskPrinter 公开复用现有 isOverPrintSize 判断，Converter 对 List/Object[]/Map 在预处理前跳过超限成员；三类128/129边界和嵌套超限共9项新增用例通过。规则发现、深度与失败回退契约保持。
- F2 已修复：Producer 创建失败诊断仅隔离 RuntimeException，原事件仍到 fallback；新增4项回归覆盖诊断异常、正常失败、Error及后续重试。
- F3 的交付说明已修正：README 明确当前实际传递 Logback 和 Spring，未擅自修改依赖或声称零 Spring 目标达成。
- 用户追加的中间件配置重构已完成：类型映射到不可变前缀集合，同类型整组替换，冲突注册不改旧组；只承诺单组原子替换。MDC 与 Sifting/XML 测试统一使用 __middlewareType__，JSON 外层名称不变。

最终选定日志回归 **250 tests / 0 failures / 0 errors / 0 skipped**，package成功，独立CR无本轮阻塞发现。证据 `/private/tmp/wind-logging-delivery-fixes-g6h65cjf/final-regression-results.json`。此前两个专项缺陷已有正式回归保护。此选择不包含 wind-common 的 ExecutorServiceUtilsTests；用户随后报告的 testVirtual 已单独复现，当前仍失败，正在按“先给方案”的要求分析，未改该执行器或测试。
