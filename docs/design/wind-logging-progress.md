# Wind Logging 实施记录

当前阶段：2026-12-02 已完成 encoder依赖归属、文件属性覆盖与归档冲突修复，并对齐HTTP userAgent到Kafka JSON链路，最新定向回归209项通过。本轮未修改Kafka提交/丢弃/关闭策略，也未连接ELK。下文旧阶段的历史能力与验证不能覆盖当前保证；日志测试位于 tests，logback-classic 保持 provided，不提供内置 standalone 配置。

2026-12-04 更新：已删除旧 `logback-kafka-appender` 模块及构建、依赖管理声明，当前日志模块为 `wind-logging`。下文旧阶段的构建命令、源码保护和对照结果仅为历史记录。

## 目标与授权边界

- 新建单个 wind-logging，原公开类名、扩展、配置和资源继续可用，按包分职责，业务使用 SLF4J。
- 当前决定：删除旧 logback-kafka-appender 模块，应用使用 wind-logging；升级时排除传递引入的旧 JAR，不建立坐标转接制品。
- WindMDCAdapter 放 wind-logging，依赖标准 MDCAdapter 与既有 WritableContextVariables；Spring 接入装配放 wind-server，不新增启动 API、后端 SPI 或第二套 MDC 存储。
- 原有 Wiki/README 等工作区修改保留，不混入本轮修复。

## 本轮实现

1. 新模块和父 POM/BOM 坐标登记。原13生产类型保留public/protected API；原10XML内容不变，额外提供2个纯Logback的standalone资源。
2. Kafka 配置补取后再校验；私有 ProducerLifecycle 统一懒创建、发布、停止及重启代次。工厂、关闭与用户策略在状态锁外执行，晚到的旧代次 Producer 不泄漏或污染新代次。
3. MaskingMessageConverter 保留未命中参数的原formattedMessage，修正Throwable占位参数、实际容器成员、Map规则及注解发现。独立审查发现的父类规则/嵌套Map提前转原文问题已通过RED复现并修复。
4. MiddlewareTagTurboFilter 分开纯分类计算与兼容MDC写入，重叠前缀选择最长值，保留KMS旧前缀及静态mapping API。明确分类不自动创建路由，也未宣称消除原等级探测MDC副作用。
5. object-mask 实现不再引用Spring/Wind工具；必要字段访问/深复制留在包内支持类，保持原Kryo往返复制语义，使用已确认的独立异常。为使旧日志保持原样仍能运行，原wind-core/common传递依赖暂保留；新日志对这两入口显式排除。
6. 新模块README说明原Spring配置迁移、非Spring配置、组件职责和未完成边界。

## 阶段审查与证据

本轮临时证据目录：`/private/tmp/wind-logging-migration-g2o3ze_k`。未安装依赖、未提交Git、未推送、未连接真实Kafka broker。

| 检查 | 结果 |
| --- | --- |
| 原日志基线 | 31测试通过：29新增兼容场景、2原测试；新测试随后只保留在新模块 |
| 原object-mask基线 | 22测试通过 |
| object-mask异常契约RED | 9测试中4个预期失败、5个正常行为通过，随后GREEN |
| Kafka生命周期/配置RED | 7测试中3个预期失败；补充重复start/并发首发后9测试GREEN |
| Converter职责RED | 首批11测试8失败；独立审查追加2个真实回归RED；最终17测试GREEN |
| 中间件分类RED | 5测试中最长前缀1项失败，修复后全部通过 |
| 独立资源RED | 缺少standalone配置，补资源后通过 |
| 最终三模块package | wind-logging 63 + object-mask 31 + 原日志2，共96测试，失败/错误/跳过均0 |
| 二进制消费者 | 旧实现编译的29个测试直接在新JAR运行，全部通过；Runner断言KafkaAppender CodeSource来自新JAR |
| API对照 | 原13类型public/protected javap结果保持一致 |
| 资源对照 | 新JAR内原10XML逐字节相同 |
| 无Spring进程 | 生产依赖闭包不含Spring及wind-core/common/tracer/server；额外显式提供原用法所需encoder及其依赖；独立main真实验证console/file/middleware/对象脱敏，成功 |
| 旧模块保护 | 原pom.xml与src完整摘要与初始基线相同 |
| 静态约规 | wind-logging、object-mask守卫均0错误/0警告；改动空白检查通过 |

关键日志：`full-baseline.log`、`mask-baseline.log`、`mask-red.log`、`mask-green.log`、`kafka-lifecycle-red.log`、`converter-red.log`、`converter-review-red.log`、`middleware-red.log`、`standalone-red.log`、`verified-package.log`、`binary-compatibility-final.log`、`standalone-runtime-final.log`。

构建使用已安装 JDK 25.0.5.1，未修改系统默认 JDK。最终Maven参数为：

```sh
mvn -o -pl object-mask,logback-kafka-appender,wind-logging \
  -PSurefire-Tests-Default -Dmaven.test.skip=false -DskipTests=false \
  -Dtest.ignore.failure=false package
```

XML正常输出测试先保持context存活并排空Appenders，再关闭context。原LoggerContext.stop先清转换器、再排空异步输出，可能与首次Sifting初始化竞争；本轮未修复这个原生命周期问题，不能用测试完成屏障掩盖它。

## 后续边界

- WindMDC在wind-server的实际异步挂接与tracer变量同步/恢复尚未实现。
- Kafka限时关闭和完整在途排空尚未提供；任意自定义异步策略/fallback跨队列反馈不在同线程重入保护的保证范围。自日志deferred队列已移除，内置callback至多一次失败通知已完成。
- 原脱敏失败回退、部分ObjectMasker对传入可变容器的副作用、调用时参数快照尚未解决；不宣称全敏感数据覆盖。
- TurboFilter等级探测仍会修改middlewareType；消除该副作用需要事件级挂接验证，并保留原Sifting/Encoder能力。
- 未进行真实Kafka broker、网络故障、生产吞吐及全部外部应用验收。模拟Producer与本地测试不能替代这些证据。

团队分工：Kafka实现者负责发送契约和生命周期；消息转换/依赖实现者负责脱敏与依赖收敛；资源实现者负责XML、分类与独立配置。成员交叉复核非本人实现，root统一执行测试、制品对照及最终范围检查。


## Kafka 专项审查与修复（2026-11-27）

本次范围仅新模块 Kafka 包、相关测试和说明；原日志模块源码/POM与初始摘要一致。定性为日志事件到Kafka的适配和资源管理，保留原公开接口、策略与配置，不建立新的Sender/Sink框架。

| 审查结论 | 处理与证据 |
| --- | --- |
| P1：Producer创建期间再次打日志，NOP重入保护可能让工厂等待自身完成 | 复用Logback原生ThreadLocal guard；同步用户工厂日志保留本地、跳过当前Kafka输出；超时RED转GREEN |
| P1：Kafka诊断延迟后重新进入同一Producer，仍可能反馈/积压，停止后还会重放 | 删除deferred队列，按org.apache.kafka精确名/点号子包隔离当前出口；相似业务前缀继续发送，本地输出不变 |
| P2：同步失败回调抛异常被再次通知 | 每次send独立AtomicBoolean；handler前标记，已通知后异常传播但不再通知，自定义策略不被替换 |
| P2：首次guard实现每次start创建新实例，旧调用栈跨重启可穿透 | 独立CR发现，新增1条RED后改为Appender final成员并跨重启复用 |
| 注释过度承诺 | 11个Kafka类型补充中文职责/线程/失败说明；keying不再宣称顺序或均衡保证，6个keying文件可执行逻辑保持不变 |

原子引用与Producer内部同步继续分别负责安全发布/摘除和内部状态保护；启停组合操作保留lifecycleLock。工厂、关闭、用户发送/fallback均不放在资源状态锁内。新增编码暂停跨stop/start、发送策略暂停与关闭交错验证，不承诺已取得Producer的发送一定成功。

最新验证：

- `/private/tmp/wind-kafka-review-red.log`：首批10测试，7个预期失败、0错误。
- `/private/tmp/wind-kafka-guard-restart-red.log`：独立CR新增场景1个预期失败。
- `/private/tmp/wind-kafka-review-package.log`：新日志76、对象脱敏31、原日志2，共109测试，失败/错误/跳过均0，package成功。
- `/private/tmp/wind-kafka-review-binary.log`：旧实现编译的29个兼容场景在新JAR上成功；原13类型没有移除public/protected签名，仅新增覆写基类已有的buildReentryGuard方法。
- `/private/tmp/wind-kafka-review-standalone.log`：无Spring独立进程输出验证成功；原10XML仍与基线逐字节相同。
- Wind规约守卫0错误/0警告；独立源码CR发现项已回归关闭。未运行Sonar/OCR云端扫描，不把本地规约检查称作这些工具通过。

有意的输出变化：Kafka自身日志不再写入当前Kafka目标，也不发往其fallback；应用原console/file路由仍生效。仅配置Kafka一个目标的应用需另配本地诊断输出。原参数默认、原消息schema、原泛型事件和外部扩展不变。未连接真实broker，未修改旧模块、object-mask生产逻辑、wind-server或WindMDC，未提交Git。

## Kafka 能力边界补充与修复（2026-11-28）

本轮按已确认方案只处理缓存键封装和发送失败诊断。一个成员实施 HostName/ContextName 的返回副本，root 实施诊断，另两位成员分别独立复核语义与最终源码；没有新增公共接口、配置项、线程池或模块。

“Kafka 失败不能依赖用户配置 fallback 才有诊断”需要限定对象：配置错误、Producer 创建/关闭和传到 Logback 基类的异常原本已有诊断。真正遗漏的是发送策略捕获的同步异常和异步失败回调；fallback 只接收原事件，不自动保留 Kafka 失败原因。现在原事件先按既有路径分发，再对非空失败原因限频尝试写入 Status；其普通监听器异常不改变原 fallback 结果或覆盖 fallback 异常。只记录异常类型与 Appender 来源，不携带原事件、Producer 配置、异常原文或 Throwable。原生默认限频当前为每 Appender 每 30 分钟最多两次，同一实例重启不清零。

该能力是进程内故障诊断，不是自动告警、完整失败计数、持久补投或恢复通知。自定义策略未通知失败、null 原因、监听器自身失败等范围在 README 和设计 4.8 中明确；不新增监控框架来扩大承诺。

验证结果：

- 缓存键：两个外部修改返回数组的场景修复前失败；同一 Context 缺属性的测试夹具已修正，未扩展跨 Context 重绑契约。最终 10 条通过，保护原 hash、null 和 Host 生命周期。
- 发送诊断 RED：`/private/tmp/wind-kafka-diagnostics-red.log`，21 条中 6 个预期失败、0 错误；与 keying 一起 GREEN 共 31 条，日志为 `/private/tmp/wind-kafka-diagnostics-green.log`。
- 三模块 package：`/private/tmp/wind-kafka-capability-package.log`，wind-logging 87、object-mask 31、旧日志 2，共 120 条，失败/错误/跳过均 0。使用原 JDK 25 和离线 Maven，显式开启测试并禁止忽略失败。
- 旧字节码消费者：`/private/tmp/wind-kafka-capability-binary.log`，原实现编译的 29 条场景直接在本轮新 JAR 上通过。原 13 类型没有移除 public/protected 签名；相较原制品仅保留上一轮新增的基类方法覆写。原 10 XML 内容逐字节一致。
- 旧模块 pom.xml 与 src 的完整摘要仍为 `2b9dcb0548119e349aca3ef96504f83dd546c6a889be9d59f114c5ea16aa9c2f`。本轮未改 object-mask 实现或 wind-server。
- 两路独立源码 CR 无阻塞发现；Wind 规约守卫 0 错误/0 警告，重构设计守卫和改动空白检查通过。未执行 IDEA 自动格式化或 Sonar/OCR 扫描。

未连接真实 Kafka broker，未验证网络故障与生产吞吐；无 Spring 依赖闭包的制品证据沿用前轮，本轮未改变依赖。未提交或推送 Git。

## 消费者审查修复与配置边界收敛（2026-11-28）

用户接受审查结论后要求区分 ThreadLocal 与 ScopedValue，并明确暂不提供 standalone 配置入口。已删除新模块此前新增的两个 standalone XML 及对应产品示例；未创建共享 Kafka 片段。生产制品只有原10个XML，内容与旧模块逐字节一致。非 Spring 组件仍可独立运行，正式测试使用仅在测试资源中的调用方自备 user-logback.xml，该文件不进入生产 JAR。

本轮实现与独立 CR：

1. **脱敏失败隔离**：新增普通容器成员的 toString 失败由 SLF4J 局部格式化处理，不撤销其它参数脱敏；使用三参 arrayFormat 保留 Throwable 成员文本，不误当内部 cause。
2. **继承字段规则**：按字段优先使用显式子类/父类规则，再回退自动注解。Builder 内部保存自动规则来源，避免子类只注册其它字段时把继承注解升级成显式覆盖；重复构建、公开构造、addRules 与规则 Map 替换均有保护。public record 组件与构造签名不变。
3. **源对象与打印成本**：内置 Map 字段 masker 仅操作字段副本，不改变其业务原地修改契约；递归复合值的深度计数成对恢复，超限不消耗兄弟节点预算。任意自定义 masker 的副作用及完整深快照仍不承诺。
4. **异步失败事件**：KafkaAppender 原地 prepare 支持延迟处理的事件，直接/原生 Async/Disruptor 三种路径的 fallback 保留原 MDC、线程名和事件身份。手造 LoggingEvent 需要 LoggerContext 或显式 MDC 快照。
5. **失败目标生命周期**：LoggerContext 原生 listener 在复位/关闭阶段停止仍挂接的 fallback，不 detach；普通 Kafka stop 不关闭共享目标，reset 后复用实例可重新登记。非 LoggerContext 的 fallback 仍由调用方关闭。正常 Producer close 回调先于仅挂子目标的关闭，不承诺完整在途排空。
6. **两种 Trace 模式**：默认 ScopedValue 仍要求显式绑定，Trace 绑定由 JDK 恢复；ThreadLocal 保留隐式上下文与门面 null 写入 no-op。两者当前对象的 writeView/链式/批量更新同步 MDC，正常/异常退出恢复外部字段和父投影。桥只记录当前投影 owner 引用，不另存业务变量。
7. **异步上下文快照**：getContextVariables 为只读浅快照，snapshot 保持原 trace/span/parentSpan；ContextPropagationTaskDecorator 在提交时捕获，执行时仍保持原有父子 span 关系。WindTracer.wrap 语义不变，不新增模式切换 API，不宣称任意线程池或 StructuredTaskScope 自动传播 MDC。普通文本投影异常使用固定占位，不改变业务对象、正常返回或原异常。

Maker 分别负责 Kafka、脱敏、Tracer；非 Maker 交叉 CR 发现的 Throwable 抽取、继承注解来源和 MDC 文本转换异常已补 RED 并关闭。主代理统一执行 Maven、消费者模拟、制品和范围核对。

### 最新验证

证据目录：`/private/tmp/wind-logging-fixes-pqg0v5_4`。

| 验证 | 结果 |
| --- | --- |
| 正式回归与 package | wind-tracer 41、object-mask 47、wind-logging 99、旧日志2，共189项；失败/错误/跳过均0 |
| 原场景 RED | Printer 5项、Converter 1项、Kafka 5项、Tracer 18项缺口已复现；Tracer异步断言部分以ExecutionException呈现 |
| 交叉 CR RED | Throwable成员1项、规则优先级2项及来源/公开修改3项、MDC文本转换6项均先失败再修复；另有原行为保护测试 |
| nobe 原 XML | 最终制品运行 dev/sit/pre/prod 与Kafka禁用，共5个隔离进程通过；合成配置/DTO，只替换Producer边界 |
| nobe 注册形状 | 连续next、同类型重复组、同组首条规则、ASTERISK与自定义lambda正常，合成源DTO不变 |
| Tracer实际日志 | 最终Tracer JAR运行公开API；动态tenant/user进入MDC，嵌套后父trace与变量保留 |
| 无Spring进程 | 当前制品、调用方测试XML实际输出与脱敏通过；classpath不含Spring及wind-core/common/tracer/server |
| 资源/接口 | 原13日志类型public/protected API无移除；JAR只含原10XML且字节一致，无standalone或测试配置 |
| 旧模块保护 | pom.xml与src摘要仍为2b9dcb0548119e349aca3ef96504f83dd546c6a889be9d59f114c5ea16aa9c2f |
| 静态检查 | logging、object-mask规约0错误/0警告；tracer 0错误、2条原有非空断言警告；改动空白检查通过 |

正式回归分两次完成：`final-package.log` 验证最终Tracer及第一版规则修复；字段来源收尾后以 `final-mask-logging-package.log` 重跑受影响的 mask/logging/旧日志，未重复无改动的Tracer。主消费者结果在 `final-consumer-results.json`，上下文在 `trace-context.log`，无Spring进程在 `non-spring-final.log`，规则组合在 `nobe-rules-final.log`。

原临时旧字节码夹具实际为28/29：唯一失败是时间戳用例手造LoggingEvent时没有Context/MDC，新延迟字段准备因此失败。这不是公开签名缺失；当前正式用例补齐空MDC后通过，真实SLF4J消费者事件亦通过。旧字节码没有偷偷重编译或改为全绿，结果保留在 `original-binary-fixture.log`。不将该原始快照描述为本轮全部通过。

未运行完整nobe、真实Kafka/Nacos、生产吞吐或网络故障测试；未新增WindMDC、自动上下文传播或Spring启动接管。原始脱敏失败回退、任意用户masker副作用、Context原生停止时首次Sifting初始化竞争及完整日志排空仍保留已披露边界。没有修改旧模块或nobe，没有提交或推送Git。

## 测试集中到 tests 模块（2026-11-30）

按用户要求，将 com.wind.logging.logback 下12个测试类和5个XML从 wind-logging 移到 tests/src/test；原模块中的同名 MaskingMessageConverterTests 与 logback.xml 已确认内容完全相同，合并保留一份。所有迁移文件逐字节摘要一致，没有重写测试行为。最新授权仅改变旧模块的测试归属，旧模块 POM、生产源码和生产资源均无修改。

tests 的依赖由旧日志坐标改为 wind-logging，并添加 logstash encoder 测试依赖；已有 Spring Boot 测试栈与 wind-common 继续提供所需能力。wind-logging 移除三个不再使用的 test scope 依赖，保留本轮开始时的生产依赖选择。测试 classpath 已确认包含新模块、没有旧日志实现；原资源唯一性用例也通过。

使用本机 JDK25、离线 Maven，显式开启测试并禁止忽略失败，执行所选五模块 clean test：tests 共100项（99项日志、1项原JDBC），object-mask 47项、wind-tracer 41项，总计188项，失败/错误/跳过均0。日志两模块不再保留本地测试。tests 中的 logback.xml 作为该测试模块统一默认日志配置，原JDBC用例已在同次执行中验证。

独立迁移 CR 无阻塞发现，tests 规约守卫0错误/0警告，改动空白检查通过。移动前备份和17文件摘要在 `/private/tmp/wind-logging-test-move-n6e2nk23`，测试日志在 `/private/tmp/wind-logging-test-move-test.log`。未提交Git。

同时重新核对当前依赖：logback-classic 当前为provided，object-mask未被排除的wind-core/common继续传入spring-core/context。此前实现代码去Spring调用的成果仍在，但当前默认依赖树不等于零Spring；本次测试搬迁未顺带修改该生产依赖选择。依赖树证据在 `/private/tmp/wind-logging-test-move-dependencies.log`。

## 默认运行依赖与组件目标验证（2026-11-30）

按用户要求继续推进。本轮保持单模块、现有接口/配置和测试集中方式，仅在新 logging 的 object-mask 依赖边排除 wind-core/common；object-mask 的旧消费者兼容链不改，classic 继续 provided，不新增 Spring starter 或 standalone 入口。

### MiddlewareTagTurboFilter

目标为按 logger 前缀生成 middlewareType，供原 MDC/JSON/Sifting 读取；XML 决定实际路由。新增实际组合测试复用原配置、Disruptor、Sifting 和 Kafka Encoder，强制输出端等待后交替提交7条业务、Redisson、OSS和自定义分类日志，再执行禁用等级探测并清空MDC。释放后每条JSON的分类、trace、tenant以及各文件的唯一输出均正确；仅新增mapping的日志仍进应用文件，不自动产生中间件文件。此目标已达成，生产Filter无需修改。

保留的限制：isEnabled等级探测仍写当前线程middlewareType；自定义mapping只分类不建路由；自行延迟读取事件的Appender须遵守事件准备契约，不能由TurboFilter替其保证快照。

### MaskingMessageConverter

目标为将命中注册/注解规则的消息参数脱敏，并保持未命中消息、正常SLF4J占位、Throwable语义和源对象。新增真实SLF4J→PatternLayout→OutputStream测试复现3个缺口：DTO直接/List输出正确，但包装为Map(dto)、List(Map(dto))、Map(Object[]{dto})时原文泄漏。已修复Map值的递归识别和局部打印视图，保留自身规则优先、循环引用、普通成员安全文本及无命中缓存结果；不遍历Map键或任意Bean寻找新规则。

交叉CR又确认具体Map类型键规则被识别却未实际执行：Printer只查Map.class。经1条RED后补齐具体运行类型的String键规则优先、未命中回退Map.class；字段级maskRule保持原优先，不增加Map父类遍历或新API。

结论限于使用本转换器的消息pattern与已明确的对象/容器规则。任意字符串、MDC、异常堆栈、Map键、调用瞬间参数深快照、任意自定义masker副作用以及所有失败路径不泄露仍不属于已交付保证。不能把“有Converter”当作整个日志系统的通用脱敏保障。

### 验证与范围

- 首批7项专项验证中3个Map包装RED，正常对象/List、分类组合、用户配置均通过；具体Map类型规则再复现1条RED。
- 最终 package：object-mask 47、tests 110，共157项通过，失败/错误/跳过均0。tests中包含109项日志与1项原JDBC测试；全部日志测试仍在tests模块。
- 按当前reactor POM解析新logging的runtime闭包，无Spring、wind-core/common/tracer/server或JUnit/Mockito。独立进程只增加应用显式提供的Logback后端及测试探针，替换为本次构建的同坐标JAR，未手工删掉Spring条目；实际控制台/文件、分类、对象及内置Map字段脱敏和源值保护通过。
- 保留旧日志生产源码/POM/资源；未改WindTracer、wind-server或nobe，未连接broker/Nacos，未提交Git。

证据目录：`/private/tmp/wind-logging-capability-5vp53zxt`；包括final-package.log、runtime-classpath.txt、consumer-runtime-classpath.txt、non-spring-runtime-final.log和concrete-map-red.log。主代理执行测试，独立成员复核组件职责、依赖和Map规则执行边界。

## MDC 设计逐项收口（2026-11-30）

- 已核对当前源码：WindTracer 无作用域读取会抛异常；Trace 身份在独立属性中；业务变量读视图仍是只读 live view；TraceMdcBridge 仍为原始 clear/put/clear。此前同步、恢复与快照修改均未恢复。
- 第 1 项用户决定：保留当前无作用域读取异常，由日志侧先判断当前 Trace 是否存在，再读取变量；没有 Trace 时保留原生 MDC 输出。
- 第 2 项用户决定：适配器直接读写源中的同一份业务变量，put 覆盖同名值，remove 删除，clear 清空普通变量，setContextMap 替换普通变量；Trace 身份属性不受影响。原生 org.slf4j.MDC 仍使用原存储。
- 第 3 项用户决定：deque 存在同一源的保留内部项中，普通 MDC 方法与栈方法保持独立；接受源 Map 可见该项，接入时须配合旧桥退出避免日志泄露。
- 第 4 项用户决定：普通字段由共享变量覆盖原生同名值，追踪字段取真实 Trace 身份，middlewareType 保留分类过滤器结果，其余原生字段保留；合并只生成日志快照，不回写源。
- 第 5 项用户纠偏：内部旧桥不需要保留为可切换实现。撤回旧桥启停接口建议，默认 ScopedValue 旧投影与新日志读取一起替换验证；保留旧日志模块不等于要求新 Tracer 维护新旧双路径。已弃用 ThreadLocal 实现不扩改。
- 用户重申核心是共享 WritableContextVariables：适配器不维护另一份长期上下文，普通变量及栈均在同一源中，日志快照不是第二事实源。
- 适配器仅持有 WritableContextVariables 的稳定引用，不自建作用域，不缓存请求对象。标准变量适配与日志输出合并分别承担自身职责，源的读取契约不因日志改变。
- 前四项已确认，第五项按内部替换收敛；尚未实现。原生 MDC 不再靠旧桥副本获得 Trace 身份的可观察变化已写明，需要以真实日志验收替代旧副本假设。最新设计见 [5.2 新增能力的接入边界](wind-logging.md#52-新增能力的接入边界)。
- 本轮仅更新设计与状态说明，未修改生产或测试代码，未执行新增实现的测试。

## MDC 实现与验证（2026-12-01）

用户授权按收口方案实施。本轮提供者是 wind-logging 的 WindMDCAdapter；它只持有 WritableContextVariables，标准 Map 与 deque 读写共享同一源。身份属性和作用域仍由 Tracer 管理，日志接入只生成事件快照。没有新增模式配置、旧桥启停接口、Provider 或第二套上下文存储。

实际改动：

- wind-logging 新增 mdc/WindMDCAdapter，直接声明所消费的 wind-core 依赖；普通字段快照与内部不可变栈分开，源异常保留。
- DefaultScopeValueTracer 去掉四条 run/call 路径的旧桥包装，保留现有绑定、父子上下文、读写异常及任务装饰器行为；已弃用 ThreadLocal 仍使用其原路径。
- wind-server 新增自动发现的 WindLoggingApplicationListener，以及内部 WindTraceLogbackMdcAdapter。只在 Logback 的 getPropertyMap 中合并字段，标准 MDC 方法委托原生实例；Boot 初始化后安装，reset/重复启动不重复包装。
- wind-server 对 wind-logging 声明 optional 依赖，应用升级时须同步替换旧日志坐标。只有新 Tracer 而没有新日志接入时，不再自动向原生 MDC 复制 Trace；不将这一组合描述为兼容输出。
- 日志测试集中在 tests；原 Tracer 测试改为验证身份与原生 MDC 分离，而真实日志契约由集成测试承接。旧日志模块生产源码/POM、object-mask、wind-core/common 均无本轮修改。

验证使用 Temurin 25.0.5.1 与 Maven 3.6.3，离线运行并显式开启测试，按当次更新的 Surefire XML 统计：

| 验证 | 实际结果 |
| --- | --- |
| 当前基线 | Tracer/TaskDecorator、TraceFilter、原 XML、分类与 Kafka 延迟事件共 28 项通过 |
| Tracer 行为 RED | 16 项中 3 项失败，明确复现旧桥覆盖/清空原生 MDC；去桥后全部通过 |
| 新适配器与日志接入 | 适配器缺失类的编译 RED；未接入日志时 10 项中 8 失败/1 错误；实现后全部新增场景通过 |
| 最终定向回归 | **125 tests / 0 failures / 0 errors / 0 skipped**；覆盖适配器15、Tracer/TaskDecorator16、HTTP入口2、日志接入12、真实Boot启动1、原生/Scoped Sifting2、原XML9、分类5与Kafka相关63 |
| 真实 Boot 启动 | 最小 SpringApplication.run 两次自动发现日志监听器，验证 `%X`/JSON、启停与重复包装；仅隔离两项外部 bootstrap/Nacos 入口及无关初始化器，未验证完整业务应用 |
| 异步与原 XML | 原生 AsyncAppender、Disruptor 在 scope 退出后消费仍保留事件快照；原 profile 的 Sifting 文件与 Kafka JSON 验证7条交替日志 |
| 非 Spring 适配器进程 | 仅 core/classes、logging/classes、slf4j-api，验证同源 Map/deque，无 Spring、Tracer 或 Logback 类加载；不等于整个 logging 运行依赖闭包无 Spring |
| 范围与静态检查 | git diff --check 通过；本轮新增适配/装配/日志测试规约守卫0错误0警告；Tracer扫描另有2条未改代码的历史非空断言警告 |

最终回归命令（JAVA_HOME 指向上述 JDK）：

```sh
mvn -o -pl tests -am -PSurefire-Tests-Default \
  -Dmaven.test.skip=false -DskipTests=false -Dtest.ignore.failure=false \
  -Dsurefire.failIfNoSpecifiedTests=false \
  '-Dtest=WindMDCAdapterTests,WindTraceLoggingTests,WindLoggingApplicationTests,WindThreadTracerTests,ContextPropagationTaskDecoratorTests,TraceFilterTests,*Kafka*Tests,*Keying*Tests,*AsynchronousDelivery*Tests,Middleware*Tests,LoggingXmlCompatibilityTests' test
```

主证据目录 `/private/tmp/wind-mdc-2gzeb2qr`：final-mdc-regression-results.json、final-mdc-regression.log、standalone-adapter.log、tracer-red-results.json、logging-red-results.json 及 changed-files.txt。实现者与独立 Checker 分开，CR 核对共享源、标准契约/事件快照分工、真实异步边界和自动装配，最终未发现范围内阻塞。

扩展回归曾运行154项，4项脱敏失败。为排除本轮回归，在 `/private/tmp/wind-mdc-isolation-31b1wvh4/workspace` 复制当前源码并仅撤销本轮全部 MDC 改动，重新编译运行脱敏31项，仍是相同4项失败、0错误、0跳过：Map字段打印修改源值、仅字段注解未触发、仅类 names 注解未触发、具体Map类型规则未优先。副本object-mask源码与HEAD一致，原Converter及测试文件摘要一致，实际classpath均来自副本。result.md、comparison.json、manifest.json、maven.log记录可复核细节。没有修改脱敏实现或降低断言，因此不能声称整个日志测试集全绿。

未验证真实Kafka broker、完整nobe/Nacos启动、任意自定义异步组件，以及StructuredTaskScope对共享可变源的并发写隔离。任务装饰器未改，不新增提交时冻结承诺。代码按邻近样式保守编辑；项目未找到共享IDEA Code Style配置，未执行IDEA自动格式验证。未提交、推送或发布。

## 生产准入 CR 修复与架构复核（2026-12-01）

本轮修复用户授权的3项发现，未扩改 object-mask、原日志模块、Kafka 实现或 Tracer 作用域管理：

1. 值的 toString 内打日志导致重入直至 StackOverflowError：输出层复用 Logback ReentryGuard，重入只合并原生字段与身份，不再次转换共享对象；finally 释放标记。
2. 单字段格式化失败造成直接/Async丢日志、Disruptor丢原上下文：输出策略对 RuntimeException 使用 `[MDC_VALUE_UNAVAILABLE]`，保留正文、其他字段与身份；原线程完成事件快照。复用 SimpleTimeBasedGuard 限频 Status，诊断不含敏感数据；诊断监听器自身异常也被隔离。
3. 遍历源 live Map 时格式化修改条目导致 ConcurrentModificationException：通用适配器先浅复制条目，再执行格式化，固定本次快照的键和值引用。

架构复核：WritableContextVariables 是唯一数据源；Tracer 维护作用域与身份；WindMDCAdapter 负责标准协议、源访问和可选值文本转换；Server 维护 Logback 专属事件合并、重入降级、输出容错与诊断。formatter 使用标准 Function 构造重载，由实际输出消费，默认值和源异常契约未放宽；没有新增自有接口、Provider、配置参数或双写存储。独立 Checker 审查实际实现与测试后未发现新增阻塞项。

新增5项适配器测试与8项真实输出故障场景，覆盖源修改、格式化策略、源错误与值错误区分，直接/Async/Disruptor、重入、跨线程隔离、Error传播后恢复，以及StatusListener自日志再抛异常。修前反例证据在 `/private/tmp/wind-mdc-production-cr-iod93n3u`；构造器扩展的编译RED及修后记录在 `/private/tmp/wind-mdc-fixes-0qea0szk`。

最终 **138 tests / 0 failures / 0 errors / 0 skipped**，以 final-fixes-results.json 的当次 Surefire XML 为准。复用上一节命令，在 -Dtest 中加入 WindTraceLoggingFailureTests；JDK及Maven版本不变。此前4项脱敏既存失败仍单列，不把这138项定向通过描述为全模块全绿。

风格统一只处理MDC相关现有改动：调用当前项目IDEA Reformat与Optimize Imports，限定8个适配器、装配和测试文件；其中故障测试补充后再次核对。统一Javadoc参数对齐、导入及长字符串排版，并移除冗余SuppressWarnings、明确新测试资源非空断言。未格式化未改动的历史代码。Wind约规结构守卫和git diff --check通过；新增生产适配器及故障测试通过IDE文件检查。未改变全局IDE配置或新增formatter依赖。

本轮3项CR发现已由实现和回归关闭。完整应用迁移、真实Kafka及整体无Spring依赖闭包仍不在已验证保证内；4项既存脱敏失败仍未修复。未提交、推送或发布。

## 脱敏契约与性能场景 Loop（2026-12-01）

本轮先由契约分析者核对源码/Javadoc/原测试/历史，再由实现者执行最小修改，独立Checker审查实际差异与验证方法，root执行回归并统合结果。范围是4项未闭合脱敏用例及日志上下文的性能/适用场景，不扩展模式切换、缓存或结构化并发写模型。反馈为原失败用例、追加特征测试和隔离探针；以契约决定、必要修复、独立复核及相关回归通过为停止条件。两轮内完成，无无进展重复。

用户明确接受：修复两项原注解入口；打印内置Map脱敏器时保护源，保留业务masker原地契约；不新增具体Map逐键覆盖并回退的规则。实现范围为Registry.requireMask、Printer.printWithMaskRule内置Map分支、Converter两处Map判定及相关测试。未改MaskRule、MaskRuleGroup、MapObjectMasker、JsonStringMasker或异常/反射/深复制工具。

| 原失败 | 契约判断与处理 | 验证 |
| --- | --- | --- |
| 仅字段注解不触发 | 原Sensitive支持字段，解析器独立扫描；修正类/字段必须同时存在的入口条件 | Registry对应RED后GREEN，原Converter用例保留 |
| 仅类names不触发 | 原Sensitive类names已有明确说明及解析；独立命中，空marker仍不命中 | Registry对应RED后GREEN，原Converter用例保留 |
| 打印Map字段修改源 | 内置masker原地修改是其契约；打印调用边界复用WindDeepCopyUtils复制输入 | 新嵌套Map/List源值及引用保护RED后GREEN，原MapObjectMasker测试仍通过 |
| 具体Map类型优先及逐键回退 | 原Printer只有Map.class或字段组，没有这种组合承诺 | 用户选择不新增；新测试改为保护原Map.class行为，并补具体类注册不得误入Printer的区分用例 |

annotation-red为5项中2失败，map-printer-red为13项中1失败，map-contract-red为9项中1失败。定向脱敏60项通过后，合并MDC/Tracer/入口/分类/Kafka/原XML回归 **198 tests / 0 failures / 0 errors / 0 skipped**。4项已按契约闭合，不是删除断言掩盖原能力；其中第4项明确调整了此前擅加的要求，不能称为新增规则组合已实现。

证据目录 `/private/tmp/wind-mask-context-loop-ap9js81i`：各RED日志与results.json、mask-contract-green-results.json、final-verified-results.json、mask-before.json。基于当前JDK25离线构建，显式启用测试并仅统计当次更新Surefire。命令在MDC回归选择中增加 MaskRuleRegistryTests,ObjectMaskPrinterTests,ObjectDataMaskerTests,MapObjectMaskerTests,StringRangMaskerTests,MaskingMessageConverter*Tests,NonSpringLoggingTests。

独立CR未发现生产越界或新缺陷，要求强化具体Map注册测试辨别力并修正文档，均已处理。风格仅作用于改动片段；新Registry测试、新模块Converter及日志测试经当前IDEA指定文件格式化返回ok，原Printer/Registry未作历史代码全文件重排。规约守卫与git diff --check通过。

性能按用户选择做相对评估，无生产预算：三次独立JVM、666主样本+294控制样本，测真实getPropertyMap而非完整日志链。0/5/20业务字段分别约127/382/884ns每次读取，平台线程分配712/1600/3936B；原生缓存约5–6ns、0B。主要代价是逐次复制和合并，不据此直接判定生产吞吐达标。原始数据、条件和复现命令在 `/private/tmp/wind-mdc-benchmark-20261201`，当前MDC源码摘要与测量输入一致。

场景探针9/9通过，root重新编译执行复核：平台/虚拟线程独立scope、异常恢复、显式任务传播、ThreadLocal-backed测试源、结构化默认继承与显式child等。已确认的重要限制：TaskDecorator是执行时复制父变量，不是提交快照；普通虚拟线程不自动继承；StructuredTaskScope默认共享同一可变上下文和span，显式child仅浅复制变量。preview仅用于临时JDK25探针，未修改项目POM。证据目录 `/private/tmp/wind-mdc-thread-scenarios-gsf962t7`。

完整结果及适用矩阵见 [性能与场景评审](wind-logging-performance.md)。本轮未实施性能优化；完整NoBe/Nacos、真实Kafka、并发性能负载和尾延迟仍未验证，无Spring容器运行不等于依赖闭包无Spring。未提交、推送或发布。

## Encoder 依赖归属与 Appender 配置审查（2026-12-02）

按用户要求，wind-logging 直接声明 logstash-logback-encoder，使用默认 compile 范围与既有8.1版本管理。该依赖为模块内置XML提供JSON编码与Disruptor异步输出，应用无需仅为加载这些XML额外声明。依赖树新增encoder及其Jackson2的core/databind 2.21.4（沿用父工程管理），没有移除或升级原解析版本。tests模块因测试源码直接使用encoder API，保留显式test依赖；NoBe的直接声明本轮未改。

在 `/private/tmp/wind-encoder-dependency-9uvopfmb/consumer` 从HEAD加本次POM补丁生成隔离副本，并仅在副本删除tests的encoder直接依赖，验证通过新logging传递依赖仍可编译和加载配置。离线package成功，**27 tests / 0 failures / 0 errors / 0 skipped**，覆盖原XML9、分类2、MDC12、真实Boot启动1、Kafka延迟事件3。证据为consumer-results.json、consumer-package.log及前后dependency:tree输出。

Appender本轮仅审查建议，生产XML未修改：

- 优先修复APP/APP_ERROR共享归档pattern的问题。实测设置标准logging.logback.rollingpolicy.file-name-pattern会使两者路径相同，Logback冲突检测跳过APP_ERROR，Boot日志初始化失败；应分别定义归档模式。
- 保留现默认值但允许外部覆盖。实测外部history=2/cap=3MB/maxFile=1MB仍被wind.xml覆盖为30/20GB/10MB；文件pattern同样被覆盖。20GB是每个滚动策略的上限，不是整个目录的上限。配置证据在 `/private/tmp/wind-appender-review-8dnxc1ht`。
- 明确异步拒绝策略。默认Disruptor满ring立即拒绝，原生Async即使discardingThreshold=0，neverBlock=true也允许满队列丢弃全部级别；“不丢失”注释不成立。优先修说明并补满载行为验证，是否阻塞业务线程属于策略选择。
- 将Kafka提交等待与全链关闭预算一起设计。当前未设max.block.ms，依赖默认60秒可能阻塞消费线程；外层默认60秒grace不涵盖无参Producer.close等待，delivery.timeout.ms=120000也不是应用退出上限。仅改XML超时不能建立有界关闭承诺，需先确认退出预算及超时处置。

本轮未更改Appender/Encoder实现、XML默认值或外部应用，未提交或发布。

## 文件配置修复与 userAgent 代码验证（2026-12-02）

用户授权优先修复归档路径冲突和外部属性被覆盖，Kafka XML继续做优化分析；userAgent线上无法提供原始消息，用户要求先完成代码对齐验证，再自行发测试环境验收。

生产变更限于新模块两个XML：APP沿用标准归档模式；APP_ERROR使用独立APP_ERROR_ROLLINGPOLICY_FILE_NAME_PATTERN，由Wind扩展logging.logback.rollingpolicy.error-file-name-pattern设置。wind.xml的滚动数值和console/file pattern以外部值优先，缺省30天/20GB/10MB及原格式保持。logging.file.name只覆盖APP主文件，只有file.path时仍使用应用名，错误活动文件仍保留原路径。旧模块、middleware/profile/Kafka XML不修改。

新增LoggingPropertyOverrideTests共7项。RED为7项中6失败，随后修正springProperty默认值同名循环引用与测试全局LoggerContext名称污染；最终7项通过。真实输出验证包括自定义console/file格式、1KB触发归档、3KB总量清理、标准归档不冲突、独立错误归档及主活动文件名覆盖。测试使用原生关闭等待压缩/清理任务，不靠固定sleep；独立CR未发现范围内阻塞。

新增HttpUserAgentLoggingTests共4项，真实TraceFilter、日志监听器、事件prepare与生产kafka-appender.xml的JSON pattern：请求头大小写、退出scope后编码、缺请求头、显式父上下文异步和裸异步对照。没有伪造事件MDC，也不发送真实Kafka。当前链路User-Agent请求头→共享变量userAgent→JSON userAgent一致，带头请求输出正常，缺头时Trace和requestUrl仍有而userAgent为空。字段始终存在，不自动生成ECS user_agent.name。

源码历史3be0849f修复过写入User-Agent而读取userAgent的键错配，旧运行包可产生用户所述现象。本地NoBe已打包的新构件包含修复不等于线上已部署；有Trace/URL但UA空优先查实际请求头及运行包，其次比较Kafka JSON与ELK _source以判断下游变换。用户已选择自行发测试，未据本地验证断言线上根因确定或ELK问题已修复。

最终离线package：**209 tests / 0 failures / 0 errors / 0 skipped**。证据 `/private/tmp/wind-appender-fixes-63iqnv78/final-user-agent-regression-results.json` 与同名log；header场景临时探针、RED/GREEN报告也在该目录。新测试经IDE指定文件格式化，约规守卫及git diff --check通过。失败轮遗留的字面量文件tests/${APP_LOG_FILENAME}已归档到证据目录并清理。

Kafka XML仍有以下建议，未在本轮实现：

- 现有spring.kafka.log.properties.max-request-size是单项映射，不代表properties.*通用透传；SASL/SSL等参数当前需自定义Appender的原生producerConfig。后续优先明确或扩充这一接入边界，避免配置看似存在但未到Producer。
- 固定enable.idempotence=true与可配置acks/retries应有组合验证：acks须all、retries须大于0；delivery.timeout还须覆盖linger+request.timeout。保留懒创建，是否提前拒绝无效配置另行选择。
- 容量可配置可以保留8192默认，但appendTimeout、max.block.ms和全链关闭预算不是同一问题；不通过扩大队列掩盖下游故障。原生Async的不丢失注释与neverBlock=true有冲突，后续应修说明/满载验收，不自动改阻塞策略。
- virtualThreadId当前是Wind任务标签来源的MDC字段，不是所有JDK虚拟线程自动生成的真实ID；不为填字段默认启用昂贵callerData或更改JSON schema。

测试环境验收：给会产生日志的HTTP接口发送固定User-Agent（如Wind-UA-Probe/1.0）和唯一Wind-Trace-Id，先查Kafka JSON，再查ELK _source；同时验证新滚动属性和错误归档路径。源码改动尚未提交/推送/部署。


## 只读上下文与 MDC 本地状态（2026-12-02）

按用户当前决定，保留其 WindTraceContext 构造中的身份副本写入及 WindConstants 的 `__traceId__ / __spanId__ / __parentSpanId__` 值。删除 TraceMdcBridge 及两个 Tracer 的原生 MDC 投影；未引入身份作用域、桥接开关或旧名称兼容。此前共享可写 MDC 与中途的身份桥候选均由本节的新契约替代。

WindMDCAdapter 接收 ReadonlyContextVariables，普通 MDC 写操作只落到独立 ThreadLocal，移除本地覆盖后重新读到源值，三个内部身份键只读源。栈直接复用 SLF4J ThreadLocalMapOfStacks，DEQUES_VARIABLE_NAME 与共享栈表的写时复制已删除。本地状态由调用者清理，不随 Tracer scope 自动回收，也不自动跨线程传播。

Server 保留原生 MDC Provider，事件读取时先选定源字段、本地覆盖与真实身份，再格式化；独立 CR 发现并以 RED 复现的“隐藏源对象仍执行 toString”已修复。重入与选中值的 Error 传播保持原契约。新模块 Console/File/Kafka 模板与测试引用使用新的身份键，Kafka JSON 外层字段仍表达 A-TraceId/spanId/parentSpanId；旧模块生产资源不改。RocketMQ 发送/消费源码继续使用同一常量，不添加旧 wire 名映射。

验证：只读 Adapter RED 为20项中12失败、3错误；新键及日志合并 RED 为15项中5失败；隐藏源格式化用例单项 RED。最终 JDK25 离线 package **210 tests / 0 failures / 0 errors / 0 skipped**，覆盖源只读、本地清理、ThreadLocal 隔离、Trace 构造副本、HTTP/异步JSON、文件路由、Kafka生命周期和脱敏。证据 `/private/tmp/wind-readonly-mdc-xlheepqp/final-verified-results.json` 及同名日志。已核打包JAR无TraceMdcBridge class、两个生产XML只有新pattern。独立CR已闭合；IDE检查与约规守卫无本轮错误，Tracer两条既存Nonnull冗余断言提示未扩改。

用户改动的 WindConstants 和 WindTraceContext 文件内容与本轮接手时逐字节一致；暂存区未修改。上述验证不包含完整NoBe部署、真实Kafka broker或ELK链路，先前性能报告已标为旧实现基线，未将旧性能数字用于新实现。

补充编译核对：RocketMQ 初次增量 compile 未重编译已内联的旧常量；仅 clean 该模块后以 reactor 重新 compile 通过，javap 确认发送/消费 class 均使用 __traceId__，无旧 traceId 常量。证据 rocketmq-recompiled.log 与两份 javap.txt 同在上述目录。消费应用引用这些常量时也应 clean 重编译；未据此声称真实 MQ 消费链路已验证。


## MDC 委托兼容审查与中间件识别（2026-12-03）

按用户要求将 WindTraceLogbackMdcAdapter 的字段及构造参数 nativeAdapter 重命名为 delegate，其余生产逻辑未改。独立 CR 对照本地 Logback 1.5.34 的 Provider/LoggerContext/LoggingEvent/LogbackMDCAdapter 源码，未发现阻塞缺陷。标准 MDC 方法仍使用同一 delegate，getPropertyMap 仅增强事件读取；普通 MDC API 不会自动读出 Tracer source，这与日志事件通过 %X 合并源字段是两个读取边界。key 非 null、value 允许 null，与原生 Logback 相同。

隔离执行探针对原生 Logback 与包装适配器比较14组可观察结果，覆盖null键/值、Map复制/替换、键集不可变、同名栈、空栈和clear，分别在有/无Trace下通过，并验证原Provider引用和source不变。事件合并、身份、异常重入、线程隔离、异步快照与真实Boot接入回归同时通过。未据此承诺自定义Provider、未准备事件的任意异步组件或线上部署已验证。

MiddlewareTagTurboFilter 保留原5条映射，增加Nacos、RocketMQ、Kafka、Sentinel的11条包/固定logger前缀。新增14个真实logger名称用例，并扩展原生/Scoped两种异步集成模式验证分类、生产JSON和文件路由。映射只改变middlewareType，不改XML输出路由，不自动接管中间件独立日志系统；org.apache.kafka在Kafka目标的自日志抑制仍保持。

分类RED为21项中16失败；修后定向package **79 tests / 0 failures / 0 errors / 0 skipped**。证据 `/private/tmp/wind-mdc-cr-middleware-s03l60ms/verified-results.json`、`verified.log`、`parity.log`。IDE检查、格式与约规守卫通过。暂存区及用户在旧模块XML中的改动均保持原样，未提交、未部署。


## 交付CR修复与类型分组（2026-12-03）

F1复用原打印限额跳过超限容器的成员预处理；F2隔离Producer创建失败诊断监听器的RuntimeException以保留fallback，Error和重试契约不改。README及设计已校准实际传递Logback/Spring的依赖说明，未扩改依赖。用户追加把PACKAGE_MAPPING改为类型→前缀集合，注册改为mapping(type, prefixes...)并整组替换，不保留旧方向；prefix冲突失败不修改原组。用户新增__middlewareType__常量后，按确认授权同步新模块Sifting和Kafka模板及测试，旧模块保留用户编辑。

新增回归13项验证两缺陷，另2项验证整组替换/冲突。最终日志定向package为250项全通过，独立复核无阻塞。补跑原review探针，超限普通对象toString由128次降为0，Producer创建失败+异常监听器时fallback由0增为1；异步fallback自日志反馈仍是既有未修边界。证据：/private/tmp/wind-logging-delivery-fixes-g6h65cjf。

随后用户报告ExecutorServiceUtilsTests.testVirtual失败，已单独复现并按要求仅给方案：去桥后原生MDC.get不读Tracer；装配事件适配器后event可读virtualThreadId但原生get仍null。250项日志选择未包含该common用例，不能称整个仓库全绿；虚拟线程组合对父Trace捕获时机的旧问题也仍未修。没有改执行器、虚拟线程测试或JVM启动参数。
