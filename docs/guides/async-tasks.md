# 异步任务与执行限制

批量处理任务或调用下游服务时，需要分别控制执行资源、积压数量和请求频率。线程池决定任务由哪些线程执行、在哪里排队；并发装饰器限制同时进入受保护代码的任务数；速率装饰器决定何时可以消耗一次执行额度。三个限制解决不同问题。

例如，允许同时处理 10 项任务，不等于每秒只能开始 10 项；每秒补充 100 个令牌，也不保证正在执行的任务不超过 100 项。应用按线程、数据库连接、下游配额等实际资源选择限制，并决定超限后丢弃、返回失败还是重新调度。

本文的任务装饰器位于 `com.wind.middleware:wind-common`，使用 Wind `4.1.0-SNAPSHOT`、JDK 25。Dynamic TP 是独立的可选线程池管理能力，其配置发现与版本条件放在后半篇。

## 从提交任务到进入受保护代码

`TaskDecorator` 接收一个 Runnable，返回包装后的 Runnable。创建包装时不会执行业务，也不会启动新线程。任务在执行线程中调用 `run()`，才获取并发许可或速率令牌。

```text
提交线程：装饰 Runnable → 提交给线程池
                                ↓
线程池：接受并排队，或按拒绝策略拒绝提交
                                ↓
执行线程：等待并发许可 → 等待速率令牌 → 执行任务 → 释放并发许可
```

上图后半段是内置组合装饰器的顺序。只使用其中一种装饰器时，就只执行相应检查；许可或令牌未取得时不会执行业务。任务在队列里的等待时间，不计入装饰器的 `maxWait`。如果直接调用装饰器的 `execute(task)`，整段处理就在当前线程同步完成。

| 控制项 | 限制什么 | 未满足时 |
| --- | --- | --- |
| 线程池线程数、队列容量 | 执行线程与待执行任务的积压 | 按线程池拒绝策略处理，可能在提交时直接抛错 |
| `ConcurrencyLimiterTaskDecorator` | 同时进入包装代码段的任务数 | 等待至 maxWait 后抛 `BaseException`；零等待立即判断 |
| `RateLimiterTaskDecorator` | 任务开始执行前可消耗的令牌数 | 默认告警并跳过任务；可配置为抛限流异常 |

等待发生在执行装饰任务的线程，等待中的任务会占用该线程；并发与速率控制不会替代有界队列。不同线程池也可以把访问同一资源的任务交给同一个装饰器，统一限制这段代码。

## 在线程池中验证并发限制

应用已导入 Wind BOM，在使用装饰器的模块加入：

```xml
<dependency>
    <groupId>com.wind.middleware</groupId>
    <artifactId>wind-common</artifactId>
</dependency>
```

下面完整主类可保存为 `src/test/java/com/example/tasks/ConcurrentTaskExample.java`。它向五线程、有界队列的执行器提交五个任务，最多三项同时进入受保护段。`work` 中的打印用于观察实际执行，接入时替换成应用已有的调用。

```java
package com.example.tasks;

import com.wind.common.executor.ConcurrencyLimiterTaskDecorator;

import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public class ConcurrentTaskExample {
    public static void main(String[] args) throws Exception {
        var limit = ConcurrencyLimiterTaskDecorator.withConcurrency(
                "partner-api", Duration.ofMillis(500), 3);
        try (var executor = new ThreadPoolExecutor(5, 5, 0, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(16), new ThreadPoolExecutor.AbortPolicy())) {
            var results = new ArrayList<Future<?>>();
            for (int i = 1; i <= 5; i++) {
                int taskId = i;
                Runnable work = () -> System.out.println("执行任务 " + taskId);
                results.add(executor.submit(limit.decorate(work)));
            }
            for (var result : results) {
                try {
                    result.get();
                } catch (ExecutionException exception) {
                    System.err.println("任务失败：" + exception.getCause().getMessage());
                }
            }
        }
    }
}
```

短任务通常都会打印“执行任务”，顺序由线程调度决定。如果获取许可超过 500 ms，任务不会进入 `work`，对应 Future 以异常结束。本例在末尾逐个取得完成结果并关闭执行器；应用需要返回业务结果时，应按自己的调用契约处理这些失败，不能只打印后忽略。

同一资源的装饰器在装配时创建并长期复用。上限约束的是已取得许可、尚未退出受保护段的任务数；某次运行没有拒绝，不代表限制没有生效。峰值并发和获取失败的行为应在接入测试中分别验证。

调用形态为 `executor.submit(limit.decorate(task))`：装饰器位于 FutureTask 内，执行异常可以从返回 Future 的 `get()` 中取得。线程池拒绝提交仍在 `submit` 时发生。`execute` 不返回 Future，需要应用通过执行器的异常处理或自己的完成记录观察结果；提交成功只表示任务被接受。

在 Spring 中可通过 `ThreadPoolTaskExecutor.setTaskDecorator` 接入，但该方法会替换原装饰器。若使用 `submit`，Spring 可能装饰内部的 FutureTask；装饰器在调用 FutureTask 之前抛错或跳过时，业务 Future 可能一直未完成。需要明确完成结果的任务，优先按本例把已装饰的 Runnable 提交给执行器，并验证实际拒绝路径。上下文传播另见[请求追踪](request-tracing.md#将请求上下文传给线程池)，本例不依赖其传播实现。

## 速率额度、补充方式与超限结果

`RateLimiterTaskDecorator` 每次执行消耗一个令牌，不限制任务持续时间。容量决定最多可积累多少额度，补充数量和周期决定恢复速度；默认本地桶创建时带有初始额度，短时间内可能连续启动多项任务。

| 入口示例 | 当前行为 |
| --- | --- |
| `token("apiCall", 5, 2, Duration.ofMillis(200))` | 容量 5，每秒补充 2 个令牌，GREEDY 策略逐步补充；最多等待 200 ms |
| `leaky("dbWrite", 3)` | 容量 3，每秒按 INTERVALLY 策略一次补充 3 个令牌，最多等待 500 ms |
| `leaky("dbWrite", 5, 2, wait)` | 容量与补充数分别指定，仍是整周期补充 |
| `token(name, capacity, rate)` | 省略 maxWait 时为 500 ms |

方法名中的 `leaky` 沿用当前 API，但实现是周期补充令牌，不是保证任务严格等间隔执行的漏桶队列。它同样可以在桶内积累额度并突发执行；不能只根据名称把它用于要求严格匀速的调用方。

以下片段使用 `RateLimiterTaskDecorator` 和 `Duration`。在应用装配阶段创建并保存 `rate`，任务方法复用它调用 `execute`，在当前线程尝试执行：

```java
// 装配阶段创建并保存。
var rate = RateLimiterTaskDecorator.token("apiCall", 5, 2, Duration.ofMillis(200));
// 任务方法复用同一个实例。
rate.execute(() -> System.out.println("已取得额度，执行调用"));
```

默认超限只写 WARN，原始 Runnable 不执行，外层却可能正常返回。因此不能把方法返回或 Future 正常完成当作业务已经执行。若应用要求将拒绝作为失败处理，在应用初始化时统一调用下面的方法；它是进程内静态开关，影响所有速率装饰器，不能每个请求临时切换。

```java
RateLimiterTaskDecorator.setThrowExceptionWithLimit(true);
```

开启后，超限抛出错误码为 `429` 的 `BaseException`，对应枚举 `DefaultExceptionCode.TO_MANY_REQUESTS`。它是任务异常，不会自行变成 HTTP 响应。若不同业务需要不同的拒绝处理，可直接使用 `WindExecutionLimiter.tryAcquire(...)` 的布尔结果，在自己的调用入口决定是否执行和怎样返回。

`Bucket4jTaskExecutionLimiterFactory` 可以按自定义周期创建限流器，例如 `tokenBucket(name, capacity, refillTokens, period)`；还提供周期对齐策略。时间对齐只改变补充时刻，不让多个 JVM 自动共享一个桶。[速率装饰器](../../wind-common/src/main/java/com/wind/common/executor/RateLimiterTaskDecorator.java) · [桶工厂](../../wind-common/src/main/java/com/wind/common/executor/Bucket4jTaskExecutionLimiterFactory.java)

## 同时限制并发和速率

内置 `concurrentWithToken` 与 `concurrentWithLeaky` 把并发限制放在外层。下面片段中，最多两项任务同时持有并发许可；令牌桶容量与每秒补充数都为 3。`executor` 是应用已有的执行器，`task` 是要保护的 Runnable。

```java
var combined = ConcurrencyLimiterTaskDecorator.concurrentWithToken(
        "serviceTask", Duration.ofMillis(500), 2, 3);
var future = executor.submit(combined.decorate(task));
future.get();
```

先获得并发许可的任务可能继续等待令牌，这段等待也占用并发额度。并发检查与速率检查分别使用 500 ms，合起来不是 500 ms 的总截止时间；业务本身的超时仍需单独设置。业务正常结束、抛错或内层速率拒绝时，外层 finally 都释放已取得的并发许可。

顺序应由要保护的资源决定。若希望先检查频率再占用并发额度，可显式组合 `rate.decorate(concurrent.decorate(task))`；这会先消耗令牌，即使随后并发检查失败，令牌也不会归还。不要把某个顺序当作所有任务的统一最优选项。

等待并发许可被中断时，组件恢复中断标记并按拒绝抛错；等待桶令牌被中断时，也恢复标记并抛出带原异常的 `BaseException`。调用方不要将中断当作成功，也不要忽略 Future 中的失败。

### 资源共享与生命周期

默认实现只在本进程共享。并发缓存按 `resourceKey` 查找 Semaphore：同键命中时沿用最先创建的许可数，后续用不同 `maxConcurrent` 创建对象不会自动修改它。速率缓存的键还包含桶规则，因此相同名称、不同规则可能取得不同桶，不能当作动态修改同一配额。

装饰器在创建时取得并持有 Semaphore 或 Bucket。默认并发缓存最多 256 项、五分钟未访问后过期；速率缓存最多 256 项、45 分钟未访问后过期。旧装饰器仍可持有原对象，过期或淘汰后新建同名装饰器可能使用另一份额度。应用应以受保护资源为单位在装配时持有长生命周期实例，不为每次调用反复创建。

`setSemaphoreFactory` 和 `setBucketFactory` 是扩展入口；更换工厂影响后续创建的对象，不替换已经持有的对象。接入 Redis 等共享存储时，由实际工厂与实现保证跨节点一致性、故障和恢复行为，默认工厂没有这些保证。[并发装饰器](../../wind-common/src/main/java/com/wind/common/executor/ConcurrencyLimiterTaskDecorator.java)

## 可选：用 Dynamic TP 管理线程池

Dynamic TP 关注运行中的线程池参数、监控、告警及第三方线程池适配，和前面的任务额度控制分别装配。它支持不同配置中心与 SPI，但 Wind 这里的配置发现面向现有 Nacos 读取链。调整线程池大小不会自动调整前面装饰器持有的并发额度或速率规则。

当前父 POM 在 dependencyManagement 中管理 `org.dromara.dynamictp` 的以下三个构件，版本为 `1.2.2-x`：

- `dynamic-tp-spring-cloud-starter-nacos`
- `dynamic-tp-spring-boot-starter-adapter-webserver`
- `dynamic-tp-spring-boot-starter-adapter-rocketmq`

管理版本不会把构件加入应用运行类路径，也不会自动登记线程池。上游运行环境目前列出 JDK 8—21、Spring 4/5/6、Boot 2/3；本分支的 JDK 25、Boot 4.1 不在该列表内。本页没有证明该组合不兼容，也没有本分支下的启用与热更新验证，不能据此直接认定可接入。[父 POM](../../pom.xml) · [上游运行环境](https://dynamictp.cn/guide/use/env.html)

在已验证兼容的应用环境中，接入需要完成以下步骤：

1. 显式加入对应配置中心 starter，按实际使用的服务器或消息组件选择适配器。
2. 在配置中心定义命名线程池，提供真实配置中心连接参数，在应用配置中启用 `@EnableDynamicTp`。
3. 业务通过注入对应池，或从 `DtpRegistry` 取得池并提交任务。仅声明配置但仍向原执行器提交，不会改变业务执行路径。
4. 发布参数变化后，检查实际执行器的参数、队列、执行和拒绝结果，再确认监控告警。配置发布成功或 Environment 有新值不能代替这个验证。

已有 JUC 或 Spring 线程池可由上游 `@DynamicTp` 方式管理，并使用 `autoCreate:false` 避免另建同名池；同一池不要重复定义 Bean。队列容量的动态调整要求 `VariableLinkedBlockingQueue` 或其子类，普通队列不能由配置自动变成可变容量。Agent 增强模式另有环境要求，不作为本页默认路径。[上游接入步骤](https://dynamictp.cn/guide/use/quick-start.html)

### Wind 发现哪些配置文件

Wind 在应用环境加载阶段选择中间件配置。classpath 存在 `org.dromara.dynamictp.core.aware.DtpAware` 时，会探测出 `DYNAMIC_TP`；也可以通过提前可用的 `wind.app.middleware.types` 声明该类型。但具体文件仍由下表的类检测决定，显式声明类型不会绕过这些条件。

所有文件使用 Nacos Group **`DYNAMIC_TP`**、YAML 格式，描述符设为允许刷新。文件名前缀依次取 `wind.app.infrastructure.config.name`、兼容旧键 `wind.server.middleware.share.name`、`spring.application.name`；文件名整体转为小写。下面 `{前缀}` 指该最终公共前缀，不一定是应用名。

| Data ID | 用途 | 当前发现条件 |
| --- | --- | --- |
| `{前缀}-dynamictp-tomcat.yaml` | Tomcat 线程池 | 存在 WebServer DTP 适配器基类，且存在 `org.apache.catalina.Container` |
| `{前缀}-dynamictp-undertow.yaml` | Undertow 线程池 | 存在上述适配器基类、未命中 Tomcat，且存在 `io.undertow.Undertow` |
| `{前缀}-dynamictp-jetty.yaml` | Jetty 线程池 | 当前代码检查 `org.eclipse.jetty.server`，这是包名而非类型，不能依靠正常 Jetty 依赖触发该分支 |
| `{前缀}-dynamictp-rocketmq.yaml` | RocketMQ 线程池 | 存在 `RocketMqDtpAdapter`，并存在 `org.apache.rocketmq.client.MQAdmin` |
| `{前缀}-dynamictp-rabbitmq.yaml` | RabbitMQ 线程池 | 未进入 RocketMQ 适配器分支，存在 `RabbitMqDtpAdapter` 和 `com.rabbitmq.client.Connection` |
| `{前缀}-dynamictp-common.yaml` | 告警、指标等公共设置 | 同时存在 DTP 的 `DtpCloudNacosAutoConfiguration` 和 Wind 的 `NacosConfigRepository` |
| `{前缀}-dynamictp-executor.yaml` | 应用线程池 | 与 common 使用相同发现条件 |

WebServer 分支最多选一个，MQ 分支最多选一个；读取顺序为 WebServer、MQ、common、executor。检测结果在类初始化时固定。上述适配器类型及精确包名可在[配置发现实现](../../wind-server/src/main/java/com/wind/server/configcenter/WindDynamicTpConfigDescriptorDetector.java)核对。

例如应用名为 `orders`，配置 `wind.app.infrastructure.config.name=shared` 且满足 Nacos 检测条件时，会选择 `DYNAMIC_TP / shared-dynamictp-common.yaml` 和 `shared-dynamictp-executor.yaml`。这些名称决定 Wind 去哪里读取文件，不自动创建文件、线程池或告警渠道。

Wind 的加载器把 YAML 解析为属性源并登记刷新信息；Dynamic TP 还需要自己的注册与刷新消费者。上游 Nacos Cloud 示例采用 Spring Cloud Alibaba 的 `extension-configs` 和刷新配置，不能直接推定 Wind 自有 ConfigRepository 选择的文件已经连到同一条动态更新链。接入验证应同时确认首次配置进入实际池、后续发布能改变同一池，而非只确认远程文件读到了。[Wind 配置加载](nacos-config.md) · [上游 Nacos Cloud 方式](https://dynamictp.cn/guide/configcenter/nacos-cloud.html)

[返回 Wiki](../README.md)
