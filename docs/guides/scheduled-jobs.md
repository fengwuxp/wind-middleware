# 注册与执行分片定时任务

定时任务需要确定何时触发、由哪些实例处理、每个分片处理什么数据，以及失败后如何继续。ElasticJob 负责调度与分片协调，Wind 提供作业配置接口、Spring 启停注册器和分片参数访问器。应用负责业务数据的分配、事务、幂等与处理结果，不能用一次调度完成代替业务成功。

> **选型提示**：新建服务或希望免除 ZooKeeper 运维依赖的 Spring Boot 4 应用，推荐优先采用无注册中心分布式调度组件 [Wind Job · 璇玑](https://github.com/fengwuxp/wind-job)（`com.wind.job`）。本页用于维护已接入 `wind-elasticjob` 与 ZooKeeper 的存量服务。[代际选型路标](../reference/wind-projects.md#代际演进与选型路标)

本文对应 Wind `4.1.0-SNAPSHOT`、ElasticJob `3.0.4` 和 JDK 25。示例先注册一个只打印分片信息的作业，确认接线后，再把任务体替换为已有业务处理。ZooKeeper 是 ElasticJob 的协调注册中心；Nacos 可以提供连接和应用配置，两者不是同一个角色。

## 一次调度经过哪些环节

1. 应用创建并初始化 `CoordinatorRegistryCenter`，连接指定 ZooKeeper 地址与 namespace。
2. Spring 应用启动后，`WindElasticJobRegistrar` 查找 `WindElasticSimpleJob` 和 `WindElasticDataFlowJob` Bean，根据作业信息创建 `ScheduleJobBootstrap` 并调用 `schedule()`。
3. ElasticJob 按 cron 触发作业，把分片分配给运行实例。任务通过 `ShardingContext` 取得本次分片号、总分片数及参数。
4. 业务在本分片范围内读取和处理数据，保存自己的完成事实。错误交给作业的异常处理链，后续重试及重复处理仍需业务约束。
5. Spring 上下文关闭时，Wind 注册器关闭自己保存的 bootstrap，并请求关闭 Wind `SINGLE` 执行器工厂中的线程池。

注册器没有自行成为 Spring Bean 的自动配置入口，仅引入依赖或实现接口不会启用它。下面显式注册中心、注册器和作业；不要再同时用其他启动器注册同一作业。[注册器实现](../../wind-elasticjob/src/main/java/com/wind/elasticjob/WindElasticJobRegistrar.java)

## 接通一个简单作业

### 依赖与注册中心配置

已有 Spring Boot 应用通过 Wind BOM 管理版本，在启动模块加入：

```xml
<dependency>
    <groupId>com.wind.middleware</groupId>
    <artifactId>wind-elasticjob</artifactId>
</dependency>
```

该模块已通过 `elasticjob-lite-core` 引入 ZooKeeper Curator 注册中心实现。下面使用显式 Bean 接线，不再加入 `elasticjob-lite-spring-boot-starter`。旧 JDBC 自动配置类名的兼容占位已移除；ElasticJob 3.0.4 starter 仍引用旧版 Spring Boot JDBC 类型，不能直接用于当前 Boot 4 环境。已有项目可移除该 starter，按下文显式装配注册中心和 `WindElasticJobRegistrar`；若还依赖 starter 的 tracing、dump 或 YAML 作业配置，需要分别迁移并验证。

在启动模块的 `application.properties` 或已加载的外部配置中设置以下六项。地址替换为应用可访问的 ZooKeeper；本例不创建 ZooKeeper 服务。

```properties
elasticjob.reg-center.server-lists=127.0.0.1:2181
elasticjob.reg-center.namespace=example-jobs-dev
elasticjob.reg-center.connection-timeout-milliseconds=60000
elasticjob.reg-center.session-timeout-milliseconds=60000
elasticjob.reg-center.max-sleep-time-milliseconds=10000
elasticjob.reg-center.base-sleep-time-milliseconds=10000
```

| 属性 | 作用 |
| --- | --- |
| `server-lists` | ZooKeeper 连接地址，多节点用逗号分隔 |
| `namespace` | 注册中心中的作业隔离范围；同一逻辑作业的实例使用相同 namespace 和作业名，独立应用或环境不要误用同一身份 |
| `connection-timeout-milliseconds` | 连接超时，单位毫秒 |
| `session-timeout-milliseconds` | 会话超时，单位毫秒；会话丢失会影响节点及分片协调 |
| `base-sleep-time-milliseconds` | 连接重试退避的基础间隔，单位毫秒 |
| `max-sleep-time-milliseconds` | 重试退避的最大间隔，单位毫秒；属性名是 `max-sleep`，不是 `maxs-sleep` |

这些是注册中心连接参数，不是业务超时或任务重试次数。下面的 Bean 明确读取这些属性；没有对应绑定或 Bean 的项目，仅添加属性不会完成连接。

### 定义任务与 Spring Bean

创建 `src/main/java/com/example/jobs/PartitionPreviewJob.java`：

```java
package com.example.jobs;

import com.wind.elasticjob.job.WindElasticShardingContextAccessor;
import com.wind.elasticjob.job.WindElasticSimpleJob;
import org.apache.shardingsphere.elasticjob.api.ShardingContext;
import org.slf4j.LoggerFactory;

public class PartitionPreviewJob implements WindElasticSimpleJob {
    @Override
    public String getName() {
        return "partition-preview";
    }

    @Override
    public String getCron() {
        return "0/30 * * * * ?";
    }

    @Override
    public Integer getShardingTotalCount() {
        return 3;
    }

    @Override
    public String getShardingItemParameters() {
        return "0=east,1=west,2=central";
    }

    @Override
    public void execute(ShardingContext context) {
        var shard = WindElasticShardingContextAccessor.of(context);
        LoggerFactory.getLogger(PartitionPreviewJob.class).info(
                "作业 {}，分片 {}/{}，参数 {}", shard.getJobName(),
                shard.getShardingItem(), shard.getShardingTotalCount(), shard.getShardingParameter());
    }
}
```

在同包创建 `JobConfiguration.java`，并确保该配置类位于启动应用的扫描范围：

```java
package com.example.jobs;

import com.wind.elasticjob.WindElasticJobRegistrar;
import org.apache.shardingsphere.elasticjob.reg.base.CoordinatorRegistryCenter;
import org.apache.shardingsphere.elasticjob.reg.zookeeper.ZookeeperConfiguration;
import org.apache.shardingsphere.elasticjob.reg.zookeeper.ZookeeperRegistryCenter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class JobConfiguration {
    @Bean(initMethod = "init", destroyMethod = "close")
    ZookeeperRegistryCenter jobRegistryCenter(
            @Value("${elasticjob.reg-center.server-lists}") String servers,
            @Value("${elasticjob.reg-center.namespace}") String namespace,
            @Value("${elasticjob.reg-center.connection-timeout-milliseconds}") int connectionTimeout,
            @Value("${elasticjob.reg-center.session-timeout-milliseconds}") int sessionTimeout,
            @Value("${elasticjob.reg-center.max-sleep-time-milliseconds}") int maxSleep,
            @Value("${elasticjob.reg-center.base-sleep-time-milliseconds}") int baseSleep) {
        var configuration = new ZookeeperConfiguration(servers, namespace);
        configuration.setConnectionTimeoutMilliseconds(connectionTimeout);
        configuration.setSessionTimeoutMilliseconds(sessionTimeout);
        configuration.setMaxSleepTimeMilliseconds(maxSleep);
        configuration.setBaseSleepTimeMilliseconds(baseSleep);
        return new ZookeeperRegistryCenter(configuration);
    }

    @Bean
    WindElasticJobRegistrar windElasticJobRegistrar(CoordinatorRegistryCenter registryCenter) {
        return new WindElasticJobRegistrar(registryCenter);
    }

    @Bean
    PartitionPreviewJob partitionPreviewJob() {
        return new PartitionPreviewJob();
    }
}
```

启动后，注册器在 `ApplicationStartedEvent` 中登记作业。本例 cron 在每分钟第 0、30 秒触发，未显式设置调度时区时沿用运行环境的默认时区。单实例正常执行时可观察到分片 0、1、2 及各自参数；多实例时，同一轮分片分配到哪些实例由注册中心协调，不保证每台都执行全部分片。日志顺序也不固定。

应用已有注册中心 Bean 时复用它，不再创建第二个。同名作业应只登记一次；当前 `registerJob(job)` 没有防重复登记检查，不要既依赖启动扫描又手动注册同一 Bean。

## 作业类型与配置边界

| 接口 | 应用必须提供什么 |
| --- | --- |
| `WindElasticJob` | 公共配置接口，至少提供稳定作业名和 cron；它本身不是可执行作业类型 |
| `WindElasticSimpleJob` | 继承公共配置和上游 `SimpleJob`，实现 `execute(ShardingContext)` |
| `WindElasticDataFlowJob<T>` | 继承公共配置和上游 `DataflowJob<T>`，实现 `fetchData(ShardingContext)` 与 `processData(ShardingContext, List<T>)` |

当前接口没有把回调参数替换成另一个 Wind 上下文类型。需要 JSON 辅助读取时，在上述回调内调用 `WindElasticShardingContextAccessor.of(context)`。

Dataflow 在本注册器默认配置下，每次执行只取一批；返回非空列表才调用一次 `processData`，null 或空列表不处理。上游的流式处理需要另行设置 `streaming.process`，当前 Wind 配置接口没有这个入口。不能只实现 Dataflow 就认为会循环消费到没有数据。无论采用一批还是循环模式，成功处理后都要让后续读取能识别已完成记录，防止重复取得同一批。

| Wind 配置方法 | 当前默认与实际行为 |
| --- | --- |
| `getShardingTotalCount()` | `1`；分片编号从 0 到总数减 1 |
| `getShardingItemParameters()` | 空字符串；可用 `0=east,1=west` 指定每片参数 |
| `getIgnoreEnvs()` | 空列表；注册器将它与 `ServiceInfoUtils` 读取到的整个 profile 字符串精确比较，匹配才跳过注册 |
| `isOverwrite()` | `true`；启动时以本地构造的作业配置覆盖注册中心配置，修改远端 cron 后重启可能被覆盖 |
| `isFailover()` | `true`；启用上游故障转移，不代表业务动作不会重复 |
| `isMisFire()` | `true`；允许处理错过的触发，不等于业务异常自动重试 |
| `getJobExecutorServiceHandlerType()` | `CPU`；选择执行线程池策略，见下文 |
| `isTraceJob()` | 默认 `true`，但当前注册器未将 Trace 包装对象传给实际 bootstrap，不能据此保证任务体自动建立 Trace |

注册器固定选择 `ROUND_ROBIN` 分片策略。虽然仓库有其他策略枚举，它没有暴露选择入口；作业公共参数、时区、错误处理器、监听器和自定义 props 也没有对应的 Wind 配置方法。需要这些设置时，应用可选用上游 `JobConfiguration`、`ScheduleJobBootstrap` 显式注册该作业，并负责启动和关闭，避免再让 Wind 注册器重复扫描它。

当前注册链没有登记 `ElasticJobLogTraceListener`。需要追踪时，应在应用已确认的任务入口绑定上下文，并验证真实执行日志；不能以旧监听器名称或 `isTraceJob()` 返回 true 作为已接通的证据。[作业接口](../../wind-elasticjob/src/main/java/com/wind/elasticjob/job/WindElasticJob.java) · [注册配置](../../wind-elasticjob/src/main/java/com/wind/elasticjob/WindElasticJobRegistrar.java)

## 让每个分片只处理自己的数据

分片是工作分配信息，不会自动改写业务查询。应用可按稳定业务 ID 取模、按明确区域或其他可验证规则划分数据；同一轮各分片的范围应覆盖目标集合，并避免无意重叠。扩缩分片数会改变取模结果，不能假设历史位置仍然有效。

`ShardingContext` 给出作业名、任务 ID、总分片数、当前分片号、作业公共参数 `jobParameter` 和本片参数 `shardingParameter`。任务 ID 用于定位一次调度执行；业务幂等键应来自要处理的业务对象或业务周期，不能只靠每次变化的任务 ID。

访问器保留原始字符串，也提供以下解析入口：

| 数据形态 | 公共参数 | 当前分片参数 |
| --- | --- | --- |
| 原文 | `getJobParameter()` | `getShardingParameter()` |
| JSON 对象转 DTO | `asJobParameter(Class[, defaultValue])` | `asJobShardingParameter(Class[, defaultValue])` |
| JSON 数组 | `asJobParameters(Class)` | `asJobShardingParameters(Class)` |
| JSON 对象 Map | `getJobParameters()` | `getJobShardingParameters()` |
| 按 Map 键取值 | `getJobParameterVariable(name)` | `getJobShardingParameterVariable(name)` |

空白参数在 DTO 入口返回指定默认值，未指定时为 null；集合和 Map 入口返回空集合。非空白内容使用 Fastjson 解析，格式错误会抛异常，`"null"` 这样的 JSON 值也不是“未填写”；默认值不会替代解析失败或所有解析出的 null。按 Map 取变量的泛型是调用方类型约定，不自动把任意值转换成该类型。

分片映射串还有独立边界：ElasticJob 3.0.4 按逗号分项、按等号拆分 `getShardingItemParameters()`。访问器能解析 JSON，不代表映射串能安全嵌入任意带逗号或等号的 JSON。简单参数可像本例用 `east`；复杂配置可用该标识查询应用已加载的配置。不要将原始字符串 `east` 直接交给 JSON 对象解析入口。

下面的完整主类可保存为 `src/test/java/com/example/jobs/JobParameterExample.java`。它手工构造上下文以验证参数访问，不启动调度器或连接 ZooKeeper。

```java
package com.example.jobs;

import com.wind.elasticjob.job.WindElasticShardingContextAccessor;
import org.apache.shardingsphere.elasticjob.api.ShardingContext;

public class JobParameterExample {
    public record Options(int batchSize) { }

    public static void main(String[] args) {
        var context = new ShardingContext("parameter-preview", "local-check", 3,
                "{\"batchSize\":20}", 1, "{\"region\":\"west\"}");
        var accessor = WindElasticShardingContextAccessor.of(context);
        Options options = accessor.asJobParameter(Options.class, new Options(10));
        String region = accessor.getJobShardingParameterVariable("region");
        System.out.println("shard=" + accessor.getShardingItem() + "/" + accessor.getShardingTotalCount()
                + ", batchSize=" + options.batchSize() + ", region=" + region);
    }
}
```

输出为 `shard=1/3, batchSize=20, region=west`。实际调度的公共参数需要先进入作业配置；本例手工提供 JSON，不代表前面的 Wind 注册器已经配置了它。分片编号和数据读取条件也必须由业务代码实际连接。[上下文访问器](../../wind-elasticjob/src/main/java/com/wind/elasticjob/job/WindElasticShardingContextAccessor.java)

## 执行线程、异常与重试

| 执行策略 | 当前实现 |
| --- | --- |
| `CPU` | 上游按可用处理器数的两倍创建执行池 |
| `SINGLE_THREAD` | 上游单线程执行池 |
| `SINGLE` | Wind 按 jobName 缓存独立单线程池，默认队列容量 256；由 SPI 登记到上游 |

这些策略控制本实例的分片执行，不是集群级“业务只执行一次”的保证。上游单分片执行路径也可能直接调用作业，而不经过配置线程池。Wind `SINGLE` 队列满或池关闭后的拒绝处理只记录错误，不抛拒绝异常；被丢弃的分片可能无法完成上游等待。不能把这条策略作为可靠排队或自动补偿方案。

上游默认错误处理为 `LOG`：记录异常，但不将调度完成清理解释为业务成功。Wind 中的 `ElasticJobErrorHandlerType` 枚举不会自动改变它；当前模块也没有提供 `WIND_LOG` 的实现。业务失败应保留异常及必要的处理状态，不能吞异常后只打印“成功”。

`misfire` 可在上次执行跨过后续触发时刻时，于结束后补触发；它不是按业务日期逐轮补齐全部历史任务。`failover` 将故障节点未完成的分片转移到其他节点补执行。两者都不能保证外部调用仅发生一次，也不保证业务异常按期望次数重试。数据库更新需保护唯一身份及状态转换，外部调用超时后需核实是否已受理，再决定重试。批处理应保存足够的进度或完成事实，使重启、重新分片和重复触发都能继续处理。[错过触发](https://shardingsphere.apache.org/elasticjob/current/en/features/misfire/) · [故障转移](https://shardingsphere.apache.org/elasticjob/current/en/features/failover/)

关闭时 `shutdown()` 是停止调度或请求线程池关闭，不是每项业务都已提交的回执。应用需要为执行中的任务安排停机时间，并在下次运行时确认未完成部分。

## 外部配置与接入验证

使用 Wind Nacos 配置加载链时，classpath 中的 ElasticJob API 会被识别为 `ELASTIC_JOB`。默认读取 `ELASTIC_JOB` 分组下的 `{公共前缀}-elastic_job.properties`；公共前缀取 `wind.app.infrastructure.config.name`，未设置时取 `spring.application.name`，也可用 `wind.elastic-job.name` 指定该中间件的文件名前缀。前面的六个注册中心属性可以放在此处，加载规则见[配置中心指南](nacos-config.md)。

读到属性不代表运行中的作业或注册中心连接已重建。本例 Bean 在创建时读取配置，cron 由作业方法提供；后续修改 Nacos 文件不会自行重新登记这个作业。注册中心配置管理、应用重启覆盖及业务实际执行要分别确认。

本地可以先检查注册器收到的配置和作业对象，验证参数解析及 Dataflow 默认只处理一批数据的行为。要确认调度和故障接管，在测试环境连接 ZooKeeper，用两个实例运行同一个作业，依次核对以下结果。

1. 注册中心能连接到预期 namespace，作业名称没有与其他应用冲突。
2. 作业 Bean 被注册器发现，cron 生效；同一轮各分片实际处理的数据范围符合设计。
3. 参数为空、格式错误及业务失败时，日志和业务状态能区分未执行、部分完成与完成。
4. 在一轮执行中让一个测试实例退出，观察剩余实例的分片分配。启用 `failover` 时，核对未完成分片是否被接管。按业务记录检查重复触发和重新分片后有无重复处理或遗漏。
5. 上下文关闭能停止调度，重启后能解释并继续处理未完成工作。

[返回 Wiki](../README.md)
