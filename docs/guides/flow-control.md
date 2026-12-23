# 流量控制与规则更新

Sentinel 围绕“资源”统计流量并判断是否允许继续执行。资源可以是一个 HTTP 接口、一组业务操作或一个消息消费入口。Wind 提供资源描述、规则数据源及 HTTP／消息消费接线；应用需要确定保护范围、规则来源和被阻断后的处理方式。

一条规则生效需要三个部分一致：代码确实进入对应资源，规则中的资源名与它相同，规则已经加载到当前进程。配置发布成功只完成其中一步。

## 选择接入入口

在应用中显式引入模块，版本由 Wind 父 POM／BOM 管理：

```xml
<dependency>
    <groupId>com.wind.middleware</groupId>
    <artifactId>wind-sentinel</artifactId>
</dependency>
```

| 场景 | 接入步骤 |
| --- | --- |
| HTTP 接口 | 按[服务端指南](web-server.md#根据接口资源限流)注册 MVC 拦截器，定义资源并确认阻断响应 |
| RocketMQ 消费 | 按[消息指南](rocketmq.md)启用消费流控，使用消费组、topic 和 tag 对应的资源名 |
| 从 Nacos 读取规则 | 按[规则加载说明](nacos-config.md#sentinel-规则的存放和加载)提供配置仓库、JSON 文件和数据源 Bean |
| 已有数据库或其他规则存储 | 提供读取规则 JSON 的函数，使用下文的轮询数据源 |

`wind-server` 对 Sentinel 的依赖是 optional；只引入服务端模块不会替应用完成限流装配。配置中心接口也不等于可用的配置服务，需要应用实际装配 `ConfigRepository`。本页以当前项目的 Sentinel 1.8.9 为依据。

## 资源名称、来源与指标标签分别表达什么

规则以 `resource` 匹配资源名称。稳定的名称有利于统计，例如把一组订单接口归为 `orders-api`；若按接口区分，可用 HTTP 方法加 MVC 匹配路径，如 `GET /api/orders/{id}`。不要直接把订单 ID 等不断变化的值拼进资源名。

| 资源属性 | 用途 |
| --- | --- |
| `name` | 与规则中的 `resource` 精确对应 |
| `contextName` | Sentinel 入口上下文名称，用于调用链统计；不是另一份规则文件名 |
| `origin` | Sentinel 的请求来源，用于按来源控制；不会自动验证调用方身份 |
| `entryType` | `IN`／`OUT` 流量方向，影响系统入口规则等判断 |
| `resourceType` | 区分 HTTP、消息等资源类别 |
| `args` | 按位置传入业务参数，热点参数规则据此匹配 |
| `metricsTags` | 额外的 Micrometer 统计标签，不代替资源名、热点参数或身份认证 |

HTTP builder 的 `urlPattern(...)` 实际把传入字符串作为资源名称，不执行 URL 匹配；拦截范围由 MVC 注册的路径与 `resourceProvider` 决定。它使用 `IN`，资源类型为 0，`origin` 取 `appName(...)`，上下文名称取当前应用名。`resourceProvider` 返回 null 或空名称时，该请求会直接放行。

按路由生成名称时，从 `HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE` 取得 MVC 已匹配的路径，再组合方法与稳定应用前缀；规则中必须使用完整结果。原配置中的业务流量统计拦截器、登录用户工具和规则描述符服务属于应用代码，并非 Sentinel 必需依赖。指标标签也应选择有限、非敏感的维度，避免将每个用户名或请求 ID 作为标签。

RocketMQ builder 的名称为 `rocketmq.consumer@消费组:topic[:tag]`，空 tag 不追加最后一段；它使用 `OUT`、资源类型 61，`origin` 是 topic。这与 HTTP builder 的来源含义不同，不能直接把按 HTTP 应用名配置的来源规则套给消息消费。[资源构建器](../../wind-sentinel/src/main/java/com/wind/sentinel/SentinelResourceBuilder.java)

## 同一类规则由一个数据源汇总

配置中心方式优先复用应用已有的配置发布和订阅流程。一个 `ConfigCenterSentinelDataSource` 可以接收多个描述符，依次读取 JSON 数组并拼接；任一文件变更时重新读取全部文件，再提交合并结果。

这里的合并不是按资源名覆盖，也没有“后文件优先”或“自动选择最严格阈值”的约定。同名规则的最终处理还取决于 Sentinel 的规则类型。多份文件的读取也不是事务快照，需要共同变更的规则应安排发布顺序或放在同一文件。

**同一个进程、同一种规则类型，应由一个数据源统一提供。** 分别创建两个 FlowRule 数据源不会把它们自动合并，后注册的数据源会接管该类型的规则监听。应用规则与 RocketMQ 规则需要共同存在时，把两份描述符交给同一个 FlowRule 数据源；不同类型如 FlowRule 与 DegradeRule 则分别注册。

配置中心数据源的更新结果如下：

| 情况 | 当前行为 |
| --- | --- |
| 某份文件为 `[]` | 这份文件贡献零条规则；全部为空数组时可清空当前规则 |
| 同一个有效数据源后续读取或解析失败 | 本次合并不提交，保留该源上次成功加载的值；其他文件本次的新值也不会单独提交 |
| 新建或替换数据源时首次加载失败 | 注册监听先于读取，不能保证原来的全局规则仍保留；需要确认实际规则和业务结果 |
| 关闭数据源 | 取消配置订阅，不自动清空规则，也不恢复以前的数据源 |

空字符串、空白、JSON `null` 和 `[]` 不是同一含义。表达“没有规则”应使用合法空数组，读取失败则由调用方保留失败结果，不要转换成空数组后误清规则。[配置中心数据源](../../wind-sentinel/src/main/java/com/wind/sentinel/ConfigCenterSentinelDataSource.java)

## 从数据库等存储定时读取规则

规则已经保存在业务数据库时，可以向 `StorageSentinelRefreshDataSource` 提供 `Supplier<String>`。这个函数每次返回当前规则的 JSON 数组，具体查库、序列化和访问控制由应用完成；数据源本身没有内置规则表或数据库连接。

构造时立即尝试加载，随后默认每 **5 分钟**刷新一次。第三个构造参数可指定大于零的毫秒间隔。下面假设应用已经声明名为 `flowRuleJsonLoader` 的 `Supplier<String>` Bean，用于读取完整 FlowRule 列表：

```java
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.wind.sentinel.StorageSentinelRefreshDataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.function.Supplier;

@Configuration(proxyBeanMethods = false)
class StoredFlowRuleConfiguration {
    @Bean(destroyMethod = "close")
    StorageSentinelRefreshDataSource<FlowRule> storedFlowRules(
            @Qualifier("flowRuleJsonLoader") Supplier<String> loader) {
        return new StorageSentinelRefreshDataSource<>(loader, FlowRule.class, 60_000L);
    }
}
```

这个例子每 60 秒刷新；使用 `StorageSentinelRefreshDataSource.flow(loader)` 则采用默认五分钟。它是 Nacos FlowRule 数据源的另一种来源选择，不要与同类型的配置中心数据源并排注册后期待自动联合生效。

| 工厂方法 | 规则类型 | 使用条件 |
| --- | --- | --- |
| `flow` | `FlowRule` | 对应资源上的流量控制；集群控制不是单机规则默认具备的能力 |
| `degrade` | `DegradeRule` | 熔断策略需要正确的耗时／异常统计；读取规则不代表业务异常已被正确计入 |
| `param` | `ParamFlowRule` | 必须在进入资源时传入与 `paramIdx` 对应的参数；普通 HTTP／MQ builder 不自动提取请求参数 |
| `system` | `SystemRule` | 作用于系统入口流量；HTTP 的 IN 与消息消费的 OUT 不可混同 |
| `authority` | `AuthorityRule` | 按 Sentinel origin 控制来源，不能代替应用登录与授权 |

第一次加载失败会记录日志，不等于 Bean 创建失败。后续轮询读取／解析异常不会提交新值；但返回 JSON `null` 在轮询阶段可能清空规则，不能用它表达临时存储故障。关闭 Bean 停止轮询，同样不会自动清空已加载的规则。[存储数据源](../../wind-sentinel/src/main/java/com/wind/sentinel/StorageSentinelRefreshDataSource.java)

## 明确阻断与异常处理

HTTP 拦截器在进入资源时判断规则，被阻断后调用 `SentinelBlockExceptionHandler` 并停止后续处理。默认写出 HTTP 429 和 Wind `ApiResp`，消息使用国际化处理。自定义处理器接收 request、response 和 BlockException，负责写出明确响应；它不是业务异常的降级实现，也不会自动返回业务备用结果。

RocketMQ 的阻断按消息消费失败处理，可能触发重新消费，需要结合消息幂等与重试策略；不会返回 HTTP 429。具体消费结果见[消息消费与流控](rocketmq.md)。

当前 MVC 实现在 `Entry.exit()` 之后才记录传入的异常，已经由 MVC 处理掉的异常也不一定传到 `afterCompletion`。因此不能据注册了 DegradeRule 就承诺异常比例／异常数熔断已覆盖所有业务失败；需要异常策略时应验证实际统计链。Servlet 异步处理也不能按普通同步请求直接推定 Entry 和上下文已经正确跨线程传播。

## 通过指标确认流控结果

Wind 的 `SentinelMetricsCollector` 实现 Sentinel `MetricExtension`，把通过、阻断、完成和耗时回调交给 Micrometer。资源进入点、指标收集开关、MeterRegistry 与暴露端点需要分别就绪，配置规则不会自动建立完整的采集链。

HTTP 拦截器类加载时会注册收集器，**统计开关默认关闭**。需要观察时，在应用初始化阶段调用：

```java
import com.wind.sentinel.metrics.SentinelMetricsCollector;

SentinelMetricsCollector.setEnableMetricsCollect(true);
```

该开关在当前类加载器内共享，不是某一个资源独有的配置。使用 HTTP 拦截器时不要再为同一用途重复注册收集器；自定义入口需自行安排 MetricExtension 注册。扩展回调对所有 Sentinel 资源生效，名称中的 `http.api` 前缀本身不会过滤非 HTTP 资源；重复注册还可能重复计数。Micrometer 使用全局注册表，应用还需将实际 Registry 接入并按[监控指南](../operations/observability.md)暴露需要的端点。

当前 HTTP 拦截器使用 `new SentinelMetricsCollector("http.api")`，下表列出对应的实际 Prometheus 名称。旧示例使用未带 `http_api_` 前缀的 `sentinel_flow_*`，不要用旧名称直接判断没有采集；其他构造前缀也会改变指标名称。

| 指标 | 对应的 Sentinel 事件 |
| --- | --- |
| `http_api_sentinel_flow_pass_requests_total` | 通过流控判断的数量，不代表业务已成功 |
| `http_api_sentinel_flow_block_requests_total` | 被规则阻断的数量，带阻断异常类别和来源等标签 |
| `http_api_sentinel_flow_success_requests_total` | 非阻断 Entry 的完成次数；有异常时也可能增加，不等价于业务成功数 |
| `http_api_sentinel_flow_requests_latency_seconds` | Timer 的 `_count`、`_sum` 及 `_max` 等输出 |
| `http_api_sentinel_flow_current_threads` | 原设计用于观察资源关联的处理线程数，当前实现有下述限制 |
| `http_api_sentinel_flow_exception_requests_total` | 当前实现提供的异常计数，使用 `exceptionType` 标签；依赖入口实际记录异常 |

阻断标签中的 `appName` 来自规则的 `limitApp`，并不总是应用自身名称；`origin`、资源名和自定义标签也应分别理解。收集器只识别回调参数中的 `Tags`，不会将普通业务参数自动当成标签。当前入口使用无参 `entry.exit()`，入口的额外标签不保证传到完成指标；异常计数也只记录资源和异常类别，不能假定每个指标都有相同标签集合。

当前实现有两项已确认的限制：Sentinel 耗时回调以毫秒传值，收集器却按微秒记录，输出会缩小 1000 倍；线程 Gauge 把增减操作放在采样函数中，读取指标本身会改变计数。**当前这两个指标不能直接用于真实延迟或并发告警。** 通过数与阻断数也要结合资源、标签和实际请求结果核对。[指标实现](../../wind-sentinel/src/main/java/com/wind/sentinel/metrics/SentinelMetricsCollector.java)

旧快照展示线程数 2、通过 10、完成 10、阻断 6，以及 Timer 的 count=10、sum=0.006209 秒、max=0.000621 秒。它各行的资源名前缀并不一致，且受到上述实现问题影响；这些数值仅用于辨认输出结构，不是性能基线。

## 用一次允许与一次阻断检查接线

HTTP 接口可在测试环境按 [Nacos 指南](nacos-config.md#sentinel-规则的存放和加载)验证一次放行、一次阻断和恢复。RocketMQ 使用[独立测试订阅](rocketmq.md#如何确认接入结果)，观察监听方法是否执行、消费失败和恢复后的重投。轮询来源还要等待实际刷新，确认运行实例已经取得该规则。

排查时依次看：请求是否经过入口、资源名是否完全一致、规则类型与数据源是否正确、同类型是否被另一个来源接管、读取是否失败，以及指标是否真正启用。关闭数据源不等于撤销规则，测试结束后恢复已知规则并验证恢复后的访问结果。

[HTTP 接入](web-server.md#根据接口资源限流) · [Nacos 规则](nacos-config.md#sentinel-规则的存放和加载) · [RocketMQ 消费](rocketmq.md) · [返回 Wiki](../README.md)
