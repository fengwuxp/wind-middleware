# 发送与消费 RocketMQ 消息

订单服务发布一条“订单已创建”事件后，其他服务可以异步处理通知或后续任务。生产者负责发送，Broker 保存并分发消息，消费者调用业务处理。客户端得到发送成功状态，只说明发送阶段得到确认，不能据此认定消费业务已经完成。

`wind-rocketmq-spring-boot-starter` 在 RocketMQ Spring 集成上适配 Wind 的配置、发送 Trace Hook 和消费限流。应用提供消息协议、订阅关系、资源连接和业务幂等。本页使用 Wind `4.1.0-SNAPSHOT`、JDK 25、Spring Boot 4.1，当前管理的 RocketMQ Spring 版本为 `2.3.6`。

## 先确定消息与订阅关系

Topic 表示一类消息，消息 Tag 在同一 Topic 内做分类，consumer group 表示同一种消费职责。采用集群消费时，同组实例共同处理订阅；不同职责需要分别处理同一消息时使用不同组。同组应保持一致的 Topic、Tag 等订阅条件。

建议使用以下工程命名约定；这些是应用约定，Wind 不会自动为名称补齐或校验长度。

| 对象 | 约定 | 示例 |
| --- | --- | --- |
| Topic | `{应用名}-{业务场景名}` | `orders-orderCreated` |
| 消费组 | `GID_{应用名}-{业务场景名}` | `GID_orders-orderCreated` |
| 开发调试组 | 在消费组后加 `-{tagName}` | `GID_orders-orderCreated-alice` |

业务场景名为 2—20 个字符，字母开头、仅数字与字母，多个词使用驼峰；调试组的 `tagName` 为 2—16 个字符，同样字母开头、数字字母及驼峰。调试后缀用于区分开发人员的订阅，不用于线上组。它与消息 Tag 是两个概念，线上消息仍可按业务需要使用 Tag。生产者 group 是另一项客户端配置，不要求与消费组相同。

共享集群时按环境隔离 Topic 与 Group。服务支持 namespace 时，可采用其命名空间能力并让两端保持一致；否则使用 `{topic}_{env}`、`{group}_{env}` 后缀。环境值由部署明确指定，例如 `dev`、`sit`、`prod`，不要直接把 `prod,regionA` 这样的多 profile 字符串当环境标识。

## 接通一次发送与消费

准备实际可达的 NameServer 与 Broker，预先建立所需 Topic、消费组或服务商要求的资源权限。NameServer 可访问不代表 Broker 地址一定可达。以下两段代码分别放入发送方与消费方应用已扫描的 `com.example.messaging` 包；也可以先在一个测试应用里验证双端。

### 依赖与配置位置

应用先导入 Wind BOM，再在启动模块引入：

```xml
<dependency>
    <groupId>com.wind.middleware</groupId>
    <artifactId>wind-rocketmq-spring-boot-starter</artifactId>
</dependency>
```

Wind 构件包含对部分上游同名类的适配，打包时还会合并 RocketMQ Spring 类。使用匹配的构件版本，不再额外覆盖一套不同版本的上游 Starter；仅把若干源码类复制进应用也不等价于这个接入。[模块依赖与打包](../../wind-rocketmq/pom.xml)

在启动模块的 `src/main/resources/application.properties` 中设置：

```properties
spring.application.name=orders
app.mq.environment=dev
app.mq.topic=orders-orderCreated_${app.mq.environment}
app.mq.consumer-group=GID_orders-orderCreated_${app.mq.environment}
spring.rocketmq.name-server=${ROCKETMQ_NAMESERVERS}
spring.rocketmq.producer.group=GID_orders-publisher_${app.mq.environment}
```

`ROCKETMQ_NAMESERVERS` 由部署环境提供，例如 `mq.example.internal:9876`；多个地址用分号分隔。只消费的应用可以省略 producer.group；发送方需要它和 name-server 才会创建默认生产者及可发送的 `RocketMQTemplate`。

这里 `${...}` 是 Spring 属性占位符，不是 SpEL。示例中的 `@Value` 与监听注解会解析它；直接把含占位符的 Java 常量交给 `syncSend` 不会自动解析，应先通过 Environment 等入口取得最终名称。

使用 Wind Nacos 加载时，上述连接和应用属性也可放到已选定的远程文件。RocketMQ 专属配置 Group 为 `ROCKETMQ`，Data ID 为 `{名称}-rocketmq.properties`；名称优先取 `wind.rocketmq.name`，否则取公共前缀，最终才回退应用名。选择文件的属性要在加载前可用。Nacos 命名空间与 RocketMQ namespace 是不同系统的配置。[Nacos 命名与加载顺序](nacos-config.md#中间件与应用配置的命名和共享)

### 发送一条可追踪的业务事件

创建 `src/main/java/com/example/messaging/OrderEventPublisher.java`：

```java
package com.example.messaging;

import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.apache.rocketmq.spring.support.RocketMQHeaders;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;

@Component
public class OrderEventPublisher {
    private final RocketMQTemplate template;
    private final String topic;

    public OrderEventPublisher(RocketMQTemplate template, @Value("${app.mq.topic}") String topic) {
        this.template = template;
        this.topic = topic;
    }

    public String sendCreated(String eventId) {
        var message = MessageBuilder.withPayload(eventId)
                .setHeader(RocketMQHeaders.KEYS, eventId)
                .build();
        var result = template.syncSend(topic, message);
        if (result.getSendStatus() != SendStatus.SEND_OK) {
            throw new IllegalStateException("发送状态需要核实：" + result.getSendStatus());
        }
        return result.getMsgId();
    }
}
```

在业务入口注入 `OrderEventPublisher`，调用 `sendCreated("event-order-17")`。本例把稳定的事件标识作为消息正文及消息 Key，返回 RocketMQ 的消息 ID；消息 Key 方便查询关联，不会自动为业务去重。真实事件可以改为包含事件 ID、业务对象标识和必要数据的 DTO。

`syncSend` 等待发送结果，仍需检查 `SendStatus`。异常、超时或非 `SEND_OK` 状态不保证消息一定没有到达 Broker，不能无条件生成新事件重复发送。异步发送需要处理回调；单向发送没有本例这样的发送确认。

### 消费订阅必须是应用 Bean

创建 `src/main/java/com/example/messaging/OrderEventListener.java`：

```java
package com.example.messaging;

import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
@RocketMQMessageListener(
        topic = "${app.mq.topic}",
        consumerGroup = "${app.mq.consumer-group}",
        nameServer = "${spring.rocketmq.name-server}",
        accessKey = "${spring.rocketmq.consumer.access-key:}",
        secretKey = "${spring.rocketmq.consumer.secret-key:}",
        maxReconsumeTimes = 10)
public class OrderEventListener implements RocketMQListener<String> {
    private static final Logger LOG = LoggerFactory.getLogger(OrderEventListener.class);

    @Override
    public void onMessage(String eventId) {
        LOG.info("收到订单事件 eventId = {}", eventId);
    }
}
```

`@Component` 让监听器成为 Bean，`@RocketMQMessageListener` 决定订阅；只有注解但没有进入应用扫描的类不会消费。示例使用 String 正文，只记录收到的事件 ID，便于验收接线，不执行订单业务。真实处理需要在方法正常返回前完成所承诺的业务结果；处理失败应抛出异常，不要只记日志后正常返回。

本例未指定消息 Tag，监听默认使用 `*`。需要筛选时，发送目标使用 `topic:tag`，监听器的 `selectorExpression` 设为对应 Tag。改为 `RocketMQListener<OrderCreatedEvent>` 时，两端应约定 JSON 字段、类型和兼容方式，并核对运行中的消息转换器；当前 RocketMQ Spring 转换链与 HTTP 客户端的 `WindJacksonModules` 配置分别装配，不能假设 HTTP 的 Mapper 自动应用到消息。

## 配置前缀、身份与启动条件

Wind 的配置模型绑定前缀是 **`spring.rocketmq`**。当前上游监听注解的默认占位符仍有 `rocketmq.*`，本例显式映射 name-server 和消费凭据，以免不同来源选择了不同环境。

| 需要配置的对象 | 当前读取方式 |
| --- | --- |
| 默认生产者地址、组、AK/SK | `spring.rocketmq.name-server`、`spring.rocketmq.producer.group/access-key/secret-key` |
| 注解推送消费者地址 | 注解 `nameServer` 的解析值优先，空值才回退 Wind 配置；默认注解仍读旧 `rocketmq.name-server` |
| 注解推送消费者 AK/SK | 直接由注解 `accessKey/secretKey` 解析；默认是旧 `rocketmq.consumer.*`，本例映射为 `spring.rocketmq.consumer.*` |
| 消费 namespace | 注解 namespace 优先，空值回退 `spring.rocketmq.consumer.namespace`；生产者另配 `spring.rocketmq.producer.namespace` |
| 消费 accessChannel、TLS | 按监听注解设置；accessChannel 的默认占位符是旧 `rocketmq.access-channel`，tlsEnable 默认 false |
| 禁用一项监听 | `spring.rocketmq.consumer.listeners.<group>.<topic>=false`，不带 `enabled` 叶子；省略时启用 |

例如禁用本例开发订阅的实际键为 `spring.rocketmq.consumer.listeners.GID_orders-orderCreated_dev.orders-orderCreated_dev=false`。这些配置在初始化时用于选择和装配，不能仅凭远程属性刷新就认定已运行的生产者或消费者会重建。

默认生产者由 Spring 创建，`RocketMQTemplate` 初始化时启动它，销毁时关闭。消费者在 Bean 后处理阶段注册容器；容器是 `SmartLifecycle`，会参与上下文刷新时的启动，`ApplicationStartedEvent` 处理还会尝试启动尚未运行的容器。不能假定它一定等到所有业务启动动作完成后才监听消息，消费所需依赖应在可接收前就绪。

地址、Topic 或鉴权错误可能导致容器启动失败；默认生产者缺少必要属性时则可能根本没有创建。当前自动配置中的 `checkProperties` 日志仍检查旧 `rocketmq.name-server`，单条“未配置”的日志不足以判断 `spring.rocketmq` 绑定失败，应核对实际 Bean 与最终参数。[自动配置](../../wind-rocketmq/src/main/java/org/apache/rocketmq/spring/autoconfigure/RocketMQAutoConfiguration.java) · [监听容器注册](../../wind-rocketmq/src/main/java/org/apache/rocketmq/spring/support/RocketMQMessageListenerContainerRegistrar.java)

## 失败、重试与业务完成

发送重试与消费重投是两段独立过程。默认生产者发送超时为 3000 ms，同步和异步失败重试次数各为 2；重试可能造成重复消息。具体调用可以传入发送超时，值应与应用调用预算匹配。

默认监听使用并发、集群消费。当前容器捕获消费异常后，并发模式返回 `RECONSUME_LATER`，顺序模式返回 `SUSPEND_CURRENT_QUEUE_A_MOMENT`。先完成的记录也可能随批次重投；应用以稳定业务事件标识保护数据库状态或外部操作，不能只看消息 ID 或内存已处理集合。

本例显式设置 `maxReconsumeTimes=10`。注解默认值是 -1，其含义随消费模式不同，不等价于所有模式都无限重试；重投间隔、超限处置还取决于实际 SDK、Broker 和服务商。集群消费的重试行为不能套到广播模式，广播不提供相同的失败重投；广播与顺序消费的组合也会被当前注册器拒绝。[RocketMQ 消费模式说明](https://rocketmq.apache.org/docs/4.x/consumer/02push/)

业务已提交但确认失败、发送结果不明或进程退出，都可能导致重复。若要求数据库变更与消息发送可靠衔接，需要应用持久化发送意图并明确恢复办法；单次 `syncSend` 不构成这项保证。等待重试、死信处理和人工重放也应根据实际业务状态核对，不能把异常吞掉来停止重试。

## Trace 与消息身份分别使用

Wind 对 Spring 管理的 `DefaultMQProducer` 注册发送 Hook。发送前若消息尚无 `traceId` 属性，且当前已有 Trace，上下文 ID 才被写入消息；它不会仅因为发送一条消息就自动创建 Trace。手工创建、未交给 Spring 的生产者也不能据此认定已注册 Hook。

当前消费容器虽然读取消息的 `traceId`，但只据此决定是否进入一个 Trace 调用作用域，没有把收到的 ID 绑定为相同 Trace。因此不能宣称默认实现已自动连接生产与消费日志。需要实际关联时，先检查消息属性和消费日志中的值；事件 ID/消息 Key 继续用于业务关联，Trace 不充当幂等键。[发送 Hook](../../wind-rocketmq/src/main/java/com/wind/rocketmq/SendMessageTraceHook.java) · [消费入口](../../wind-rocketmq/src/main/java/org/apache/rocketmq/spring/support/DefaultRocketMQListenerContainer.java)

生产者和监听注解中的 `enableMsgTrace` 则控制 RocketMQ 自身的消息轨迹，默认 false，与 Wind 的 traceId 传播不同。[应用请求追踪](request-tracing.md)

## 可选：用 Sentinel 限制消费速率

启用消费流控需要同时具备：运行中的监听容器、`spring.rocketmq.enabled-flow-control=true`，以及已经注册到 Sentinel 的匹配规则。仅在 Nacos 发布 JSON 不会自动创建规则数据源。使用 Nacos 的应用还需引入并接通配置中心，实现可注入的 `ConfigRepository` Bean；`wind-rocketmq` 对配置中心核心的依赖是 optional。

消费资源名称按实际解析的消费组、Topic 和本条消息 Tag 生成：

```text
rocketmq.consumer@{consumerGroup}:{topic}[:{messageTag}]
```

Group/Topic 是容器采用的名字；使用 namespace 或服务端资源映射后，核对最终运行值，不直接猜 Broker 上的物理名。Tag 非空时资源名会多一段，未带 Tag 的规则不会自动成为所有 Tag 的聚合规则。

以本例无 Tag 的开发订阅为例，在 Nacos 的 `SENTINEL / orders-rocketmq.json` 发布：

```json
[
  {
    "resource": "rocketmq.consumer@GID_orders-orderCreated_dev:orders-orderCreated_dev",
    "clusterMode": false,
    "controlBehavior": 2,
    "count": 1,
    "grade": 1,
    "limitApp": "default",
    "maxQueueingTimeMs": 2000,
    "regex": false,
    "strategy": 0,
    "warmUpPeriodSec": 10
  }
]
```

这是 QPS 为 1、匀速排队控制、最大排队 2000 ms 的示例。`clusterMode=false` 是本机规则，不是所有消费实例合计 1 QPS；`strategy=0` 表示直接控制，`limitApp=default` 不按来源区分。当前选择 `controlBehavior=2`，`warmUpPeriodSec` 不表示同时开启预热模式；`regex=false` 也不将资源名变成通配规则。

在配置中启用检查，并确保 Wind 能读到应用名：

```properties
spring.rocketmq.enabled-flow-control=true
```

已有 Wind 启动初始化会提供应用属性；独立消费程序可通过 JVM 参数 `-Dspring.application.name=orders` 让资源构建取得上下文名称。再在已扫描的应用配置包创建 `OrderConsumerFlowConfiguration.java`：

```java
package com.example.messaging;

import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.wind.common.enums.ConfigFileType;
import com.wind.configcenter.core.ConfigRepository;
import com.wind.sentinel.ConfigCenterSentinelDataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class OrderConsumerFlowConfiguration {
    @Bean(destroyMethod = "close")
    ConfigCenterSentinelDataSource<FlowRule> orderConsumerFlowRules(ConfigRepository repository) {
        var descriptor = ConfigRepository.ConfigDescriptor.immutable(
                "orders-rocketmq", "SENTINEL", ConfigFileType.JSON);
        return new ConfigCenterSentinelDataSource<>(repository, descriptor, FlowRule.class);
    }
}
```

该数据源读取并订阅文件、注册 FlowRule，关闭时取消订阅。应用与其他中间件也使用 FlowRule 时，应在同一个数据源中传入多个描述符合并规则，避免独立注册同类规则时互相替换。[配置中心规则加载](nacos-config.md#sentinel-规则的存放和加载)

流控未通过时业务监听方法不执行，异常进入消费失败处理，由当前消费模式决定重新消费或暂停。它不会向生产者返回 HTTP 429，也不代替消息积压、重试和业务幂等管理。

## 如何确认接入结果

先从应用所在网络确认 NameServer 和 Broker 可达，账号有权收发消息。故障验证使用独立的测试 Topic 和调试消费组，避免其他实例分担消息或收到重投。同步修改发送目标、监听订阅和 Sentinel 资源名。使用 Tag 时一并核对实际后缀。若通过 Nacos 管理规则，选择隔离的测试配置，保留其他资源的规则。先发送带唯一事件 ID 的消息，检查发送状态、消息 Key 与目标组的消费记录。

以下步骤适用于上面的并发、集群消费示例。每次换用新的事件 ID，同一次重投沿用原 ID。

1. **处理失败**。让测试监听器在产生副作用前抛错，确认本次消费失败。恢复处理后，核对重投记录与最终业务结果。另测持续失败时的重试上限和超限处置。
2. **流控阻断**。示例规则允许排队 2 秒，发送单条消息很可能正常通过。若要验证阻断，临时把测试资源的 QPS 规则改为直接拒绝（`controlBehavior=0`、`count=0`）。确认规则已生效，再发送消息。应能观察到资源阻断和消费失败，业务监听方法没有执行。在重试耗尽前恢复原规则，核对同一事件重投后成功消费。
3. **停机或超时**。检查停机时在途处理是否完成、重启后是否再次处理。发送超时后先按事件 ID 核对实际业务状态，再按应用策略决定是否重发。

联调时，对照同一事件 ID 的发送回执、消费记录和业务落库结果，确认消息重投后只产生一次预期的业务变更。示例监听器只记录事件 ID，验证落库时需换成应用实际的消费逻辑。

[返回 Wiki](../README.md)
