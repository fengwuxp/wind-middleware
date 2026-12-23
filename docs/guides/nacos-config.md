# 从配置中心加载配置启动应用

Wind 的配置中心能力负责描述配置、从配置服务读取内容，以及把配置交给使用方。`wind-config-center-core` 定义配置仓库接口，Nacos 模块实现远程读写和订阅，`wind-server` 按基础设施提供方、应用名和中间件类型组织配置，并将解析后的属性加入 Spring 环境。业务代码继续使用 `Environment`、`@Value` 或 `@ConfigurationProperties`。

应用配置包含业务开关、功能参数等经常调整的内容，按应用独立维护。数据库、缓存、消息队列等连接配置通常变化较少，也可能由多个应用共用，因此按中间件类型单独存放。部署时通过 Nacos 命名空间选择环境，同一环境中的应用再按分组和名称读取需要的配置。

[首次接入](#将服务接入-nacos) · [全局配置](#全局配置) · [提供方与分组](#infrastructure-provider) · [文件命名与共享](#中间件与应用配置的命名和共享) · [覆盖顺序](#同名属性的覆盖顺序) · [扩展文件](#配置参数与扩展文件)

[数据库连接池](#配置-hikaricp-连接池) · [Redis 客户端](#配置-redis-客户端) · [刷新](#配置变化如何传到使用方) · [Sentinel 规则](#sentinel-规则的存放和加载) · [配置解密与凭据](#配置加解密与凭据托管) · [加载日志](#从日志核对加载选择)

## 一份配置如何被使用

读取一份配置需要知道它的名称、分组和格式。`ConfigRepository.ConfigDescriptor` 保存这些信息，并由它们拼出 Data ID。例如名称 `inventory-mysql`、分组 `MYSQL`、格式 `PROPERTIES`，定位到 `MYSQL / inventory-mysql.properties`。配置描述还可以指定 `label` 和是否允许刷新。

配置仓库 `ConfigRepository` 接收描述符，提供文本读写、解析和订阅接口。Nacos 实现使用已经建立的客户端连接访问选定的命名空间。`getTextConfig` 返回配置正文，`getConfigs` 将正文解析成 Spring 的 `PropertySource`。一个属性源保存一组键值，多个属性源可以在 Spring `Environment` 中按优先级组合。

`wind-server` 负责把启动时读到的属性源加入 `Environment`。需要原始 JSON、YAML 或自有配置结构的组件，也可以直接调用配置仓库。例如 Sentinel 读取 JSON 规则，国际化消息提供者按语言读取译文。

数据库连接池、Redis 客户端或对象存储客户端由对应组件根据这些属性创建。把 JDBC URL 放进 Nacos 后，应用仍需引入数据库依赖并完成数据源装配。同样，选择 `OSS` 配置只决定加载哪份文件，对象存储客户端及其认证方式由集成组件负责。

## 启动加载流程

1. 应用从本地启动配置和 JVM 参数取得应用名、profile、Nacos 地址及命名空间等信息。
2. Nacos starter 在环境准备阶段创建 Nacos `ConfigService` 和 Wind `ConfigRepository`，供后续配置加载使用。
3. bootstrap 阶段读取 `GLOBAL / wind-global.properties`，提供各应用共用的 Spring 配置。日志组件所需的 Kafka 地址和 topic 在 JVM 启动参数中提供。
4. 应用环境阶段先读取基础设施提供方配置，再按中间件类型读取配置，随后读取 `APP`、`APP_SHARE` 和显式扩展配置，组合为远程属性源并加入 Spring 环境。
5. Spring 创建业务 Bean 和中间件组件，这些组件按各自的绑定方式取得属性。后续变更由配置订阅和使用方的刷新逻辑处理。

哪些配置要加载，必须在第 4 步开始之前确定。因此应用名、提供方及其分组、共享名称、要加载的中间件类型和扩展列表放在 `bootstrap.properties`、启动参数或全局配置中。它们决定读取范围，文件里的业务参数随后才进入应用环境。提供方文件加载时还没有加入当前 Environment，因此其中的属性也不会改变本轮已经选定的中间件和扩展加载列表。[启动加载器](../../wind-server/src/main/java/com/wind/server/configcenter/WindAbstractPropertySourceInitializer.java)

## 全局配置

同一命名空间下所有 Wind 服务都需要的设置，可以放到 `GLOBAL / wind-global.properties`。Wind 在 bootstrap 阶段读取它，适合管理端口、健康检查和关闭过程等环境级设置。

下面示例适用于当前 Spring Boot 4.1。它把健康端点放在 8899 端口，开启存活与就绪探针，并设置优雅关闭等待时间。

```properties
# 管理端口只暴露 health 端点
management.server.port=8899
management.endpoints.web.exposure.include=health
management.endpoint.health.probes.enabled=true
management.endpoint.health.show-details=never

# 服务关闭时等待在途请求
server.shutdown=graceful
spring.lifecycle.timeout-per-shutdown-phase=30s

# 关闭浏览器默认错误页
spring.web.error.whitelabel.enabled=false
```

Kafka 日志的地址和 topic 需要在日志初始化时可用，请通过 `-Dspring.kafka.log.bootstrap-servers=...` 和 `-Dspring.kafka.log.topic=...` 随 JVM 启动提供，具体写法见 [Kafka 日志接入](kafka-logging.md#设置-kafka-地址和-topic)。使用上面的健康配置时，可从管理端口访问 `/actuator/health/liveness` 和 `/actuator/health/readiness`。

旧文档使用的 `server.error.whitelabel.enabled` 在 Spring Boot 4 中已迁移为 `spring.web.error.whitelabel.enabled`。管理端口、暴露端点和显示详情的值按实际部署需求维护，应用服务端口继续由 `server.port` 决定。

<a id="infrastructure-provider"></a>

## 基础设施提供方配置

基础设施提供方表示一组配置所属的平台，例如阿里云、AWS，或企业自建基础设施。提供方配置可以容纳同一平台下多个产品共用的属性，中间件配置则按 MySQL、Redis、OSS 等具体能力组织。两者都把属性交给应用环境，实际身份、账号、地域和资源实例由使用这些属性的组件解释。

`WindInfrastructureProvider` 提供标准标识，包括 `ALIBABA_CLOUD`、`TENCENT_CLOUD`、`HUAWEI_CLOUD`、`AWS`、`GOOGLE_CLOUD`、`AZURE` 等。`DEFAULT` 用于企业自建平台或未按云服务商区分的基础设施，也可包括部署在云主机上的自建服务。需要读取它时显式配置 `DEFAULT`，其他提供方没有匹配或加载失败时不会自动切换到它。[提供方标识](../../wind-core/src/main/java/com/wind/common/enums/WindInfrastructureProvider.java)

### 选择提供方和分组

在 `bootstrap.properties` 或其他提前可用的启动配置中设置以下两项。

```properties
wind.infrastructure.provider.name=ALIBABA_CLOUD
wind.infrastructure.provider.group=GLOBAL,APP
```

`name` 指定要加载的提供方，`group` 指定每个提供方都要读取的 Nacos 分组。当前选择规则如下。

| `wind.infrastructure.provider.name` 的设置 | 加载行为 |
| --- | --- |
| 显式填写提供方列表 | 按列表读取，取代自动探测结果 |
| 未设置、空值或全空白 | 使用启动时的探测结果。目前可识别阿里云，未命中时不加载提供方配置 |

当前阿里云探测以 classpath 中存在 `com.aliyuncs.IAcsClient`，或进程环境变量 `ALIBABA_CLOUD_ROLE_ARN` 为非空白为条件。此处直接读取进程环境变量，在 `application.properties` 或 JVM 系统属性中填写同名值不会触发这项环境标识检测。选择配置时只需这一项角色标识，完整认证材料及实际访问权限由客户端接入决定。该路径使用 `WindInfrastructureProvider` 枚举结果。非空白的显式列表按字符串读取，不做枚举白名单校验。[提供方探测](../../wind-server/src/main/java/com/wind/server/configcenter/WindInfrastructureDetector.java)

分组未设置、为空或全空白时，读取 `GLOBAL` 分组，文件名加 `wind-` 前缀。显式设置分组后，只读取列出的分组，其中显式 `GLOBAL` 的文件名不带这个前缀。提供方名称转为小写，并保留原有下划线，因此 `ALIBABA_CLOUD` 对应 `alibaba_cloud`。

| 分组设置 | Data ID 规则 | 应用 `winddemo`、提供方 `ALIBABA_CLOUD` 的例子 |
| --- | --- | --- |
| 未设置分组 | `GLOBAL / wind-{提供方小写}.properties` | `GLOBAL / wind-alibaba_cloud.properties` |
| `GLOBAL` | `{提供方小写}.properties` | `GLOBAL / alibaba_cloud.properties` |
| `APP` | `{公共前缀}-{提供方小写}.properties`，公共前缀默认取应用名 | `APP / winddemo-alibaba_cloud.properties` |
| 自定义分组，例如 `ALIBABA_CLOUD` | `{提供方小写}.properties` | `ALIBABA_CLOUD / alibaba_cloud.properties` |

只有精确的大写 `APP` 使用应用关联的基础设施配置名称作为文件名前缀。这个公共前缀取 `wind.app.infrastructure.config.name`，未设置时取 `spring.application.name`。例如属性为 `shared` 时，APP 分支读取 `shared-alibaba_cloud.properties`。其余显式分组保留配置中的分组名，文件名使用提供方小写名称。公共前缀只在属性未设置时回退，填写空串或空白会直接参与文件名拼接，需要默认值时省略该属性。

默认分组分支与显式 `group=GLOBAL` 采用不同文件名，切换时需要同步调整 Data ID。提供方配置所在的 `GLOBAL` 是分组名，这些文件仍在应用环境阶段读取。bootstrap 阶段读取的全局文件是单独的 `wind-global.properties`。

希望集中管理阿里云公共属性时，可显式设置 `wind.infrastructure.provider.group=ALIBABA_CLOUD`。它是自定义分组名，需要同时选择提供方 `ALIBABA_CLOUD`（或由探测得到）；只在 Nacos 中创建分组不会让应用自动读取它。

### 阿里云公共配置与应用覆盖

一个应用需要阿里云公共配置，同时维护自己的差异时，可以使用前面的 `GLOBAL,APP` 组合。以下应用名为 `winddemo`，未设置 `wind.app.infrastructure.config.name`，用示例业务属性展示读取结果。

在 `GLOBAL / alibaba_cloud.properties` 中发布公共值。

```properties
demo.cloud.region=cn-hangzhou
demo.cloud.connect-timeout=3s
```

在 `APP / winddemo-alibaba_cloud.properties` 中发布应用自己的值。

```properties
demo.cloud.connect-timeout=5s
```

启动后，`Environment` 中的 `demo.cloud.region` 为 `cn-hangzhou`，`demo.cloud.connect-timeout` 为 `5s`。两份文件具有不同的 Data ID，应用文件覆盖公共文件中的同名属性，公共文件独有的属性继续可用。后面读取的中间件、APP 业务配置、APP_SHARE 和扩展配置还可以提供进一步覆盖。

这里的 `demo.*` 用于观察配置取值。阿里云共享身份、产品独立身份和各客户端的实际属性由 Integration 维护，接入时使用其绑定前缀。先阅读[阿里云认证与产品选择](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/alibabacloud/index.md)，再按产品接入。

### 多提供方与多分组的读取顺序

例如应用同时使用自建基础设施和阿里云，在启动配置中设置下面的列表。

```properties
wind.infrastructure.provider.name=DEFAULT,ALIBABA_CLOUD
wind.infrastructure.provider.group=GLOBAL,APP
```

以应用名 `winddemo` 且未设置 `wind.app.infrastructure.config.name` 为例，加载器先遍历提供方，再遍历该提供方的所有分组，读取顺序为下面四份文件。

1. `GLOBAL / default.properties`
2. `APP / winddemo-default.properties`
3. `GLOBAL / alibaba_cloud.properties`
4. `APP / winddemo-alibaba_cloud.properties`

这是两个列表的全部组合。多个提供方使用相同的分组列表。若每个提供方需要不同的文件名或分组组合，可以用扩展配置逐项指定。对于同名属性，后读取的来源优先，因此例子中的阿里云公共配置也可能覆盖前面自建基础设施的应用配置。不同提供方的属性宜使用各自的业务或客户端前缀。

列表按英文逗号拆分，对原始字符串去重，保留首次出现的顺序。`GLOBAL,APP,GLOBAL` 会按 `GLOBAL,APP` 读取。拆分不会去掉每项两端的空白，配置时应避免空项及逗号旁的空格。去重发生在提供方名称转小写之前，`ALIBABA_CLOUD,alibaba_cloud` 可能重复读取同一文件，统一使用标准标识的大写写法即可。[列表拆分](../../wind-core/src/main/java/com/wind/common/util/StringJoinSplitUtils.java)

### 不同分组使用相同 Data ID 时

同一提供方选择 `GLOBAL,TRADE` 时，两组都读取 `alibaba_cloud.properties`。当前 Nacos 解析出的 Spring 属性源名称只包含 Data ID，组合属性源按该名称去重，后一份可能替换前一份整份属性源，前一份独有的键也会丢失。需要公共值与应用值逐键覆盖时，使用 `GLOBAL,APP` 生成不同 Data ID。其他组合需要逐键保留时，通过扩展配置指定不同文件名。[属性源解析](../../wind-config-center/nacos/src/main/java/com/wind/nacos/NacosConfigRepository.java)

## 中间件与应用配置的命名和共享

Nacos 用命名空间隔离环境，用 Group 区分用途，用 Data ID 标识一份配置。下面的名称都区分大小写，Data ID 要包含扩展名。

| 配置用途 | Group | Data ID 规则 | 示例 |
| --- | --- | --- | --- |
| 同一环境下各应用共用的启动配置 | `GLOBAL` | 固定为 `wind-global.properties` | `wind-global.properties` |
| Wind 框架配置 | `WIND` | `{名称}-wind.properties` | `winddemo-wind.properties` |
| 单个应用的业务配置 | `APP` | `{应用名}.properties` | `winddemo.properties` |
| MySQL 连接配置 | `MYSQL` | `{名称}-mysql.properties` | `inventory-mysql.properties` |
| Redis 连接配置 | `REDIS` | `{名称}-redis.properties` | `shared-redis.properties` |
| 对象存储配置 | `OSS` | `{名称}-oss.properties` | `shared-oss.properties` |
| RocketMQ 连接配置 | `ROCKETMQ` | `{名称}-rocketmq.properties` | `shared-rocketmq.properties` |
| ElasticJob 注册中心连接配置 | `ELASTIC_JOB` | `{名称}-elastic_job.properties` | `shared-elastic_job.properties` |
| 多个应用共用的业务配置 | `APP_SHARE` | `{共享配置名}.properties` | `product-rules.properties` |

应用名取自 `spring.application.name`。中间件配置默认使用公共前缀，读取 `wind.app.infrastructure.config.name`，未设置时取应用名。`wind.mysql.name` 等单个中间件的专用名称优先于公共前缀。普通 `APP / {应用名}.properties` 始终使用应用名。

例如应用名是 `winddemo`，要与其他应用共享基础设施配置，同时单独选择 MySQL 配置，可以在 `bootstrap.properties` 中设置下面的值。

```properties
spring.application.name=winddemo
wind.app.infrastructure.config.name=shared
wind.infrastructure.provider.name=ALIBABA_CLOUD
wind.infrastructure.provider.group=APP
wind.app.middleware.types=MYSQL
wind.mysql.name=inventory
```

此时提供方配置读取 `APP / shared-alibaba_cloud.properties`，Wind 配置读取 `WIND / shared-wind.properties`，MySQL 读取 `MYSQL / inventory-mysql.properties`，应用自己的业务配置继续读取 `APP / winddemo.properties`。旧键 `wind.server.middleware.share.name` 已停止读取，需迁移到 `wind.app.infrastructure.config.name`；保持相同的值即可继续使用原来的公共配置文件。

普通应用配置使用 Properties 格式。Sentinel 规则使用 JSON。项目使用 Redisson 时，Redis 分支读取 `REDIS / {名称}-redisson.yaml`，并将文本交给 Redisson 配置属性。选择 `DYNAMIC_TP` 后，Wind 根据 classpath 生成 YAML 配置描述并读取属性；Dynamic TP 的线程池注册和运行时刷新还需对应组件参与，接入条件见[异步任务与执行限制](async-tasks.md)。

读取中间件连接配置后，应用还需要完成对应客户端或作业的装配。[RocketMQ 指南](rocketmq.md)说明生产者、消费监听器与限流规则；[分片定时任务指南](scheduled-jobs.md)说明 ZooKeeper 注册中心与作业注册。Nacos 在这里提供配置，不负责消息投递或作业协调。

### 共享业务配置

例如 `winddemo` 和 `orders` 都需要短信发送规则，在 `APP_SHARE` 分组发布 `sms.properties`。

```properties
sms.retry-count=3
sms.timeout=5s
```

两个应用分别在各自的 `bootstrap.properties` 中添加下面的设置，应用名仍保留各自的值。

```properties
wind.app.config.shared-configs[0]=sms
```

多份共享配置按列表顺序读取。需要不同环境使用不同规则时，在对应命名空间下维护同名文件。

### 共享中间件配置

例如两个服务共用 MySQL，在各自的 `bootstrap.properties` 中设置 `wind.app.middleware.types=MYSQL` 和 `wind.mysql.name=inventory`，再在 `MYSQL / inventory-mysql.properties` 中维护实际的数据源属性。两个应用各自的业务参数继续分别放在 `APP / winddemo.properties`、`APP / orders.properties`。

同一份配置里只有一组数据源属性时，读取它的两个应用会得到相同值。需要不同连接信息时，为服务设置不同的 `wind.mysql.name`。

### 配置 HikariCP 连接池

应用实际使用 HikariCP、并由 Spring Boot 绑定数据源配置时，可以在上述 `MYSQL / inventory-mysql.properties` 中加入以下属性；不使用 Nacos 的服务也可将相同属性放在本地 `application.properties`。连接池参数与 JDBC 地址、账号等连接信息共同使用，不能只配这些参数就建立数据源。自行创建或使用多个 DataSource 的应用，还需确认各个 Bean 实际绑定的配置前缀。

```properties
spring.datasource.hikari.connection-timeout=30000
spring.datasource.hikari.idle-timeout=600000
spring.datasource.hikari.max-lifetime=1800000
spring.datasource.hikari.maximum-pool-size=10
spring.datasource.hikari.minimum-idle=10
spring.datasource.hikari.pool-name=ps${spring.application.name}
```

前三项数值的单位为毫秒。这组示例保留常见初始值，不能据此认定所有应用都应使用十个连接。

| 属性 | 示例值及实际作用 |
| --- | --- |
| `connection-timeout` | 30000：从池中取得可用连接的等待上限，为 30 秒；不是 SQL 执行超时 |
| `idle-timeout` | 600000：允许空闲连接被回收的时间条件，为 10 分钟；仅在 `minimum-idle` 小于 `maximum-pool-size` 时用于缩减池，不是到点立即释放全部空闲连接 |
| `max-lifetime` | 1800000：连接的最长存活时间，为 30 分钟；正在使用的连接不会因此被强行中断，要等归还后回收 |
| `maximum-pool-size` | 10：这个池允许的总连接数，包含正在使用和空闲的连接 |
| `minimum-idle` | 10：尽量维持的最小空闲连接数；未显式指定时，HikariCP 使用与最大池大小相同的值 |
| `pool-name` | `ps${spring.application.name}`：用应用名区分日志和指标中的连接池；应用名为 `orders` 时得到 `psorders`，它不创建跨应用共享池或数据库隔离 |

当前依赖中的 HikariCP 7.0.2 默认借连接等待时间、空闲时间、最长寿命和最大池大小分别为上述 30 秒、10 分钟、30 分钟和 10。示例又将最小空闲数设为 10，等于最大池大小，因此**不能期待闲置十分钟后池会缩小**。当前 Spring Boot 的宽松绑定也识别原来的 `connectionTimeOut`、`idleTimeout` 等写法，本节统一使用连字符命名。

连接数按每个实例、每个数据源分别计算。例如三个实例各一个上限为 10 的池，对同一数据库的连接上限预算就达到 30；滚动发布临时增加的实例和其他服务也要计入。共享一份 Nacos 配置不等于共享一个池。应结合数据库连接预算、实际 SQL 耗时及等待情况决定大小，增加连接数不保证吞吐量提高。

`max-lifetime` 应结合数据库或网络设施施加的连接寿命上限设置，并留出余量；空闲断开限制还要单独考虑，不能用一个参数代替所有网络与数据库超时。调小 `connection-timeout` 只是更早报告等待失败，不会解决连接被长事务占用的问题。[HikariCP 参数说明](https://github.com/brettwooldridge/HikariCP/blob/HikariCP-7.0.2/README.md#frequently-used)

本节按启动配置说明。修改 Nacos 配置后，还应核对正在运行的数据源参数、实际池名称及连接使用／等待情况；属性已发布或进入 Environment，不代表已创建的连接池自动重新绑定。如何更新或重建池取决于应用已有机制，见[配置变化的传递](#配置变化如何传到使用方)。

连接池参数与查询框架参数分别配置。使用 MyBatis-Flex 并已完成其 Starter 装配的应用，还可在数据库配置中设置：

```properties
mybatis-flex.configuration.default-fetch-size=1000
mybatis-flex.configuration.local-cache-scope=statement
```

`default-fetch-size` 向 JDBC 驱动提供读取结果集的批量提示，不限制查询总行数，也不代替分页；实际行为由驱动决定。`local-cache-scope=statement` 将 MyBatis 本地缓存限制在单次语句执行范围，避免在同一会话的后续查询中复用本地结果。这两个值是可选示例，并非 Wind 默认配置，查询模型与持久层接入见 [Integration 的 MyBatis-Flex 指南](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/mybatis-flex.md)。

### 配置 Redis 客户端

使用 Redisson 时，启动模块添加以下依赖。当前 Wind 父 POM 管理 Redisson `4.0.0`，其 Starter 已带入 `redisson-spring-data-40`；无需再添加旧的 `redisson-spring-data-35`。已有应用应核对自己的依赖树与 Spring Data Redis 版本，避免同时引入不同适配版本。

```xml
<dependency>
    <groupId>org.redisson</groupId>
    <artifactId>redisson-spring-boot-starter</artifactId>
    <version>4.0.0</version>
</dependency>
```

继承当前 Wind 父 POM 时可省略上述版本；只导入 Wind BOM 的应用仍需自行管理第三方版本。在提前加载的启动配置中选择 Redis 文件：

```properties
wind.app.middleware.types=REDIS
wind.redis.name=shared
```

当 classpath 中存在 `RedissonClient` 时，加载器读取 `REDIS / shared-redisson.yaml`，将完整 YAML 放入 `spring.redis.redisson.config`。Starter 解析这段文本，并在应用没有自行提供 `RedissonClient` Bean 时创建客户端。单节点配置示例如下，地址、数据库编号和认证信息按实际环境填写；启动前提供 `REDIS_USERNAME`、`REDIS_PASSWORD` 环境变量，未启用认证时省略对应字段。

```yaml
singleServerConfig:
  username: "${REDIS_USERNAME}"
  password: "${REDIS_PASSWORD}"
  address: "redis://redis.example.internal:6379"
  database: 10
threads: 0
nettyThreads: 0
codec: !<org.redisson.codec.Kryo5Codec> {}
transportMode: "NIO"
```

`threads` 和 `nettyThreads` 的 `0` 表示按可用处理器数计算线程数，不是禁用线程。`Kryo5Codec` 决定对象的编解码方式，`NIO` 是网络传输模式；修改编码器前需确认现有数据和其他读写方使用相容格式。此配置选中逻辑数据库 10，不会创建独立 Redis 实例。[Redisson 配置说明](https://github.com/redisson/redisson/blob/redisson-4.0.0/docs/configuration.md)

启动时先从 DEBUG 日志确认加载的 Data ID 和 Group，再确认容器中的 `RedissonClient` 及实际连接结果；可在应用已有诊断入口调用 `redissonClient.getBucket("wind:connection-check").isExists()`，返回布尔值即可确认这次只读命令执行成功，键不必存在。连接或鉴权异常时核对地址、端口、认证信息和数据库编号。当前 Redisson 分支不为这段 YAML 建立 Wind 配置订阅，发布新配置后应通过应用已有的客户端重建机制生效，不能仅凭配置中心发布成功就认定连接已切换。

### 同名属性的覆盖顺序

Wind 依次读取基础设施提供方配置、中间件配置、`APP`、`APP_SHARE`、`imports`，每次将新配置放到该组合属性源的最前面。在属性源名称不同的情况下，后读取的值覆盖前面同名属性，并保留前面独有的属性。`APP_SHARE` 会覆盖 `APP`，扩展配置又会覆盖前面读到的值。同 Data ID 跨分组的整份属性源替换见前文。bootstrap 的 `wind-global.properties` 单独加载，全局、JVM 参数和本地配置还按各自属性源的位置参与取值。[配置加载实现](../../wind-server/src/main/java/com/wind/server/configcenter/WindPropertySourceLoader.java)

## 将服务接入 Nacos

下面用应用名 `winddemo` 接入已经能够正常启动的 Spring Boot 服务。准备好 Nacos 地址、命名空间 ID 和具有读取权限的账号。Wind 版本由 `wind-dependencies` 管理。[引入 Wind 依赖](../getting-started/existing-project.md)

在应用启动模块的 POM 中加入两个依赖。已有 `wind-server` 的项目补 Nacos starter 即可。首次引入 `wind-server` 时，应用还需提供事务管理器。[启动条件](../faq.md#transaction-manager)

```xml
<dependency>
    <groupId>com.wind.middleware</groupId>
    <artifactId>wind-server</artifactId>
</dependency>
<dependency>
    <groupId>com.wind.middleware</groupId>
    <artifactId>wind-nacos-spring-cloud-config-starter</artifactId>
</dependency>
```

当前 Nacos starter 的 groupId 为 `com.wind.middleware`。旧版 Quick Start 中的 `com.wind.configcenter` 坐标需要按所用版本调整。

启动器还会通过 Java `ServiceLoader` 查找 `WindCredentialsProvider`，即使本次配置全是普通属性，也需要运行时存在这个实现。项目已有凭据模块时，引入它及其 SPI 注册文件。需要自行接入时，按后文添加实现和 SPI 文件。[注册凭据提供者](#credentials-provider)

### 本地只保留启动所需的信息

在启动模块的 `src/main/resources/bootstrap.properties` 中设置应用名及要读取的中间件配置。下面表示 `winddemo` 使用 MySQL，并与其他服务共用 `inventory-mysql.properties`。

```properties
spring.application.name=winddemo
wind.app.middleware.types=MYSQL
wind.mysql.name=inventory
```

这些属性决定去哪里查配置，应在启动配置、JVM 参数或全局配置中提供。需要加载的文件名应在读取应用配置之前确定。

### 选择环境和命名空间

`spring.profiles.active` 选择 Spring profile，`spring.cloud.nacos.config.namespace` 选择 Nacos 命名空间。可以给开发、测试和生产环境分别创建命名空间，例如 `example-dev`、`example-sit`、`example-prod`。参数值填写控制台显示的命名空间 **ID**，它可能与显示名称不同。

Nacos 客户端在 `bootstrap.properties` 加载前创建，地址和命名空间应通过 JVM 启动参数提前提供。仅在该文件中配置 namespace 不会改变客户端已经选定的命名空间；需要按环境拼接 ID 时，在启动脚本中完成。应用名、中间件类型等后续加载范围仍可按前文放在 `bootstrap.properties`。[启动器实现](../../wind-config-center/nacos/src/main/java/com/wind/nacos/WindNacosBootstrapRegistryInitializer.java)

下例使用应用名 `winddemo`、可执行包 `wind-demo.jar`，配置文件按应用名查找。启动前将 `NACOS_NAMESPACE_ID` 设置为实际 ID，地址按部署位置修改。示例沿用模板的本地日志设置。需要发送 Kafka 日志时，按[日志启动参数](kafka-logging.md#设置-kafka-地址和-topic)替换禁用开关。

```sh
java -Dspring.profiles.active=dev \
     -Dspring.logging.logback.kafka-appender.enabled=false \
     -Dspring.cloud.nacos.config.server-addr=127.0.0.1:8848 \
     -Dspring.cloud.nacos.config.namespace="$NACOS_NAMESPACE_ID" \
     -jar wind-demo.jar
```

从 IDE 启动时，将所需的 `-D` 参数填入 VM options，命名空间直接写实际 ID。JDK、启动模块、主类及三类参数输入的设置见[本地启动与调试](../getting-started/local-development.md)。开启 Nacos 鉴权时，还需提供 `spring.cloud.nacos.config.username` 和 `spring.cloud.nacos.config.password`。当前版本对大写环境变量的绑定有限制，可使用完整点号名称的 JVM 系统属性。[鉴权参数写法](../faq.md#nacos-credentials)

启用 `dev` profile 后，应用配置的 Data ID 仍为 `winddemo.properties`，环境由所连接的命名空间区分。

### 容器部署时映射客户端 gRPC 端口

Nacos Java 客户端还需要连接服务端的 gRPC 端口。当前依赖的 Nacos Client 3.1.0 按 `server-addr` 中的端口加偏移量计算目标端口，默认偏移量是 `1000`。使用容器或端口转发时，应同时提供客户端能够访问的 HTTP 端口和 gRPC 端口。

例如服务端容器使用默认端口，可以配置下面这组映射。

| 用途 | 客户端访问的外部端口 | 容器内端口 |
| --- | --- | --- |
| HTTP | `18848` | `8848` |
| 客户端 gRPC | `19848` | `9848` |

应用连接 `nacos.example.internal:18848` 时，会在同一主机上连接 `19848`，这组映射保留了默认的 `1000` 偏移。主机名应替换成应用实际可达的地址。

如果外部 gRPC 端口改为 `29848`，仍映射容器内的 `9848`，外部端口差值变为 `29848 - 18848 = 11000`。在应用的 JVM 参数中设置相应偏移量。

```text
-Dspring.cloud.nacos.config.server-addr=nacos.example.internal:18848
-Dnacos.server.grpc.port.offset=11000
```

`nacos.server.grpc.port.offset` 通过 JVM 系统属性读取，在 IDE 中填入 VM options，在 `java -jar` 命令中放到 `-jar` 之前。HTTP 能访问但客户端持续连接失败时，检查按这个公式算出的外部 gRPC 端口是否已映射、放通，并能从应用所在网络访问。[Nacos 客户端依赖](../../wind-config-center/nacos/pom.xml)

### 读取第一项业务配置

在目标命名空间创建 `APP / winddemo.properties`，配置格式选择 Properties，写入并发布下面的内容。

```properties
demo.page-size=20
```

启动应用，在现有 Spring Bean 中注入 `Environment`，调用 `environment.getProperty("demo.page-size", Integer.class)` 应得到 `20`，也可以用 `@Value("${demo.page-size}")` 注入业务字段。日志 `get config content dataId = winddemo.properties` 表示 Wind 尝试读取了对应文件。属性为空时，依次核对应用名、命名空间 ID、Group、Data ID 以及是否已发布配置。

### 从日志核对加载选择

启动日志中的 `基础设施配置 application = ...` 会列出应用名、提供方和分组。`中间件配置 application = ...` 会列出应用名、计算出的公共配置名称和中间件类型。先核对这些信息，可以判断显式配置、自动探测和公共前缀是否符合预期。

需要定位到具体文件时，将 `com.wind.server.configcenter.WindPropertySourceLoader` 的日志级别设为 DEBUG，查看 `加载配置 id = ..., group = ..., refreshable = ...`。默认分组和显式 `GLOBAL` 在选择日志中都可能显示为 `GLOBAL`，具体 Data ID 会分别带或不带 `wind-` 前缀，应以实际加载日志为准。Redisson 分支也会记录对应的 Data ID 和 Group。

## 配置参数与扩展文件

下表列出 Wind 决定配置名称和加载范围时使用的参数。`{应用名}` 指 `spring.application.name`。`{公共前缀}` 取 `wind.app.infrastructure.config.name`，未设置时取应用名。

| 参数 | 默认值或取值规则 | 用途与示例 |
| --- | --- | --- |
| `wind.infrastructure.provider.name` | 未设置、空值或全空白时自动探测 | 显式填写如 `DEFAULT,ALIBABA_CLOUD`，会取代探测结果，按首次出现顺序去重 |
| `wind.infrastructure.provider.group` | 未设置时读 `GLOBAL / wind-{提供方小写}.properties` | 显式如 `GLOBAL,APP`。显式 `GLOBAL` 使用 `{提供方小写}.properties`，`APP` 使用公共前缀，其他显式组也使用提供方小写名称 |
| `wind.app.middleware.types` | 自动包含 `WIND`，其余按 classpath 探测 | 应用使用的中间件类型，用于选择需要加载的配置，例如 `MYSQL,OSS`。使用大写枚举，逗号之间不加空格 |
| `wind.app.infrastructure.config.name` | 未设置时使用 `{应用名}` | 应用关联的基础设施配置名称，同时用于中间件默认前缀和提供方配置的 `APP` 分支，例如 `shared` |
| `wind.mysql.name` | `{公共前缀}` | `inventory` 对应 `MYSQL / inventory-mysql.properties` |
| `wind.redis.name` | 同上 | `shared` 对应 `REDIS / shared-redis.properties`，使用 Redisson 时为 `shared-redisson.yaml` |
| `wind.rocketmq.name` | 同上 | `shared` 对应 `ROCKETMQ / shared-rocketmq.properties` |
| `wind.elastic-job.name` | 同上 | `shared` 对应 `ELASTIC_JOB / shared-elastic_job.properties` |
| `wind.oss.name` | 同上 | `shared` 对应 `OSS / shared-oss.properties` |
| `wind.app.config.shared-configs` | 空列表 | 应用引用的共享配置名称，从 `APP_SHARE` 分组读取，可写成 `[0]=product-rules`、`[1]=sms` |
| `wind.app.config.config-file-type` | `PROPERTIES` | 声明默认文件格式。枚举包含 `PROPERTIES`、`YAML`、`JSON`、`TEXT`、`HTML`，当前实现限制见下文 |
| `wind.app.config.imports` | 空列表 | 应用导入的配置，支持指定名称、分组、标签、格式和刷新方式 |

应用配置引用统一使用 `wind.app.config` 前缀。`shared-configs` 和 `imports` 未配置时均为空列表，也可以在 YAML 中显式设置为 `[]`。共享配置与导入配置的加载顺序保持不变。

旧配置需要按下表改名；这些旧键已不再读取。仅更改键名并保留相应值，不需要同步改动已有配置文件名。

| 旧键 | 当前键 |
| --- | --- |
| `wind.server.use.middleware` | `wind.app.middleware.types` |
| `wind.server.middleware.share.name` | `wind.app.infrastructure.config.name` |
| `wind.server.config-center.app-share-configs` | `wind.app.config.shared-configs` |
| `wind.server.config-center.extension-configs` | `wind.app.config.imports` |
| `wind.server.config-center.config-file-type` | `wind.app.config.config-file-type` |

Java 配置对象统一使用 `get/setSharedConfigs` 和 `get/setImports`，旧访问方法已移除。

### 导入配置和文件格式

要读取 `APP_EXTRA / delivery-policy.yaml`，在启动配置中明确填写四项。`name` 不带扩展名，`file-type` 决定扩展名和解析格式。

```properties
wind.app.config.imports[0].name=delivery-policy
wind.app.config.imports[0].group=APP_EXTRA
wind.app.config.imports[0].file-type=YAML
wind.app.config.imports[0].refreshable=true
```

需要文件名带环境或其他标签时，可以再设置 `label`。例如 `label=dev` 会生成 `delivery-policy-dev.yaml`。`refreshable` 默认是 `false`，需要参与配置刷新时显式开启。

标准提供方、APP、普通中间件和不带扩展名的共享配置按 Properties 读取。仅设置 `config-file-type=YAML` 不会改变这些文件的格式。自行导入 YAML 或 JSON 时，在 `imports` 中明确设置 `file-type`。当前 `HTML` 枚举对应的扩展名为 `json`，选择格式时要核对实际内容和扩展名。[配置描述和文件类型](../../wind-server/src/main/java/com/wind/server/configcenter/SimpleConfigDescriptor.java) · [类型定义](../../wind-core/src/main/java/com/wind/common/enums/ConfigFileType.java)

有专用加载方式的组件沿用各自格式。[Redisson](#配置-redis-客户端) 读取完整 YAML 文本，[Dynamic TP](async-tasks.md#dynamic-tp) 按适配器选择 YAML 文件，[Sentinel 规则](#sentinel-规则的存放和加载)使用 JSON。

### 中间件依赖探测

`WindInfrastructureDetector` 同时提供中间件依赖和基础设施提供方的识别。中间件一侧默认包含 `WIND`，存在 MySQL Driver 时加入 `MYSQL`，存在 Redis Cursor 时加入 `REDIS`，还会识别 ElasticJob、OSS、RocketMQ 和 Dynamic TP。

`wind.app.middleware.types` 声明应用使用的中间件类型，框架将其与 classpath 检测结果合并，已经探测出的类型仍会保留。支持的枚举为 `WIND`、`MYSQL`、`REDIS`、`ROCKETMQ`、`SENTINEL`、`ELASTIC_JOB`、`OSS`、`DYNAMIC_TP`，显式值必须与枚举名称一致。

`wind.app.middleware.types` 未设置、为空字符串或空白时，仍保留自动探测结果。旧键 `wind.server.use.middleware` 和 `wind.server.middleware.share.name` 已停止读取，已有配置应分别迁移到 `wind.app.middleware.types` 和 `wind.app.infrastructure.config.name`。

每次探测都会按当前 classpath 重新生成一份只读有序快照，顺序为 `WIND`、`MYSQL`、`REDIS`、`ELASTIC_JOB`、`OSS`、`ROCKETMQ`、`DYNAMIC_TP`，缺少相应依赖的项会跳过。显式中间件列表按首次出现的顺序去重后追加。同一个类型同时出现在探测部分和追加部分时，会再次读取对应配置。

非空白的提供方显式列表会取代提供方探测结果，中间件显式列表则追加到中间件探测结果。依赖公共属性覆盖次序时，结合这个加载顺序选择提供方、APP、APP_SHARE 或扩展配置。[探测实现](../../wind-server/src/main/java/com/wind/server/configcenter/WindInfrastructureDetector.java)

## 配置变化如何传到使用方

初次读取返回的是当时的配置内容。需要跟随变更的组件可以调用 `ConfigRepository.onChange`，订阅指定描述符。文本监听器接收正文，属性监听器接收解析后的属性源。返回的 `ConfigSubscription` 表示这次订阅，组件结束使用时调用 `unsubscribe()` 释放监听。

Nacos 仅为允许刷新的描述符注册监听。按普通属性源加载的提供方、应用和中间件配置会登记到 Nacos 属性源仓库，供 Spring Cloud 刷新。`@RefreshScope` 等绑定和生命周期设置决定 Bean 何时取得新值。应用自行持有的对象、缓存和客户端需要相应的更新或重建逻辑。

[Redisson 的 YAML](#配置-redis-客户端) 通过文本接口读取，Wind 没有为它建立订阅。[Dynamic TP](async-tasks.md#wind-发现哪些配置文件) 可以登记刷新信息，实际调整线程池还需要对应的刷新组件。

直接使用配置仓库的组件可以定义自己的更新方式。Sentinel 数据源在规则变化后重新合并规则。国际化提供者替换对应语言的属性源。它们各自管理生效逻辑和缓存，配置发布成功后应在实际使用位置确认新值。

Nacos 的 `onChange` 回调收到推送正文，属性监听器会将它解析为属性源。回调路径与首次读取的表达式求值路径有所区别。配置包含 `DEC` 或 `CRE` 时，需要取得求值后的内容，可以在回调中按原描述符重新读取。[配置仓库接口](../../wind-config-center/core/src/main/java/com/wind/configcenter/core/ConfigRepository.java) · [Nacos 读取与订阅](../../wind-config-center/nacos/src/main/java/com/wind/nacos/NacosConfigRepository.java)

## Sentinel 规则的存放和加载

Sentinel 规则统一放在 `SENTINEL` 分组，使用 JSON 数组。

| 规则作用范围 | Data ID 规则 | 示例 |
| --- | --- | --- |
| 应用级规则 | `{应用名}-sentinel.json` | `winddemo-sentinel.json` |
| 按中间件组织的规则 | `{应用名}-{中间件名称}.json` | `winddemo-rocketmq.json` |

这些名称用于组织规则配置。应用引入 `com.wind.middleware:wind-sentinel` 后，由 `ConfigCenterSentinelDataSource` 读取指定文件并注册到 Sentinel。普通 APP 属性加载与 Sentinel 规则加载分别处理。

例如，发布下面的 `SENTINEL / winddemo-sentinel.json`，将资源 `orders-api` 的 QPS 阈值设为 20。它对应[服务端限流示例](web-server.md#根据接口资源限流)中 `/api/orders/**` 使用的资源名。

```json
[
  {
    "resource": "orders-api",
    "grade": 1,
    "count": 20
  }
]
```

在应用配置类中注册规则数据源。

```java
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.wind.common.enums.ConfigFileType;
import com.wind.configcenter.core.ConfigRepository;
import com.wind.sentinel.ConfigCenterSentinelDataSource;
import org.springframework.context.annotation.Bean;

@Bean(destroyMethod = "close")
ConfigCenterSentinelDataSource<FlowRule> orderFlowRules(ConfigRepository repository) {
    var descriptor = ConfigRepository.ConfigDescriptor.immutable(
            "winddemo-sentinel", "SENTINEL", ConfigFileType.JSON);
    return new ConfigCenterSentinelDataSource<>(repository, descriptor, FlowRule.class);
}
```

验证前，按[服务端限流示例](web-server.md#根据接口资源限流)注册 `SentinelWebInterceptor`，把 `/api/orders/**` 映射到 `orders-api`。数据源负责加载规则，拦截器负责让请求进入对应资源。

在独立测试命名空间中，先确认该路径下的只读接口能正常返回。临时将 `count` 改为 `0`，等规则生效后再请求同一接口。使用默认阻断处理器时应返回 HTTP 429，业务方法没有执行。使用自定义处理器时核对其约定响应。最后恢复原规则（本例为 `20`），确认低频请求恢复正常。

需要同时读取应用和中间件规则时，分别创建两个描述符，交给**同一个**接受 `List<ConfigDescriptor>` 的数据源。Wind 按描述符顺序拼接规则列表，不按资源名覆盖；任一文件变更时重新读取全部文件。不要为同一规则类型各建一个数据源，后注册的来源会接管监听，不能自动合并。

合法 `[]` 可以清空该文件贡献的规则；同一有效源后续读取或解析失败则保留上次成功值。新建数据源会先注册监听再读取，首次失败不能保证保留此前规则。关闭 Bean 只取消订阅，不清空或恢复规则。其他存储来源及完整边界见[流量控制与规则更新](flow-control.md#同一类规则由一个数据源汇总)。[规则数据源](../../wind-sentinel/src/main/java/com/wind/sentinel/ConfigCenterSentinelDataSource.java)

## 配置加解密与凭据托管

Wind 在读取配置文本时解析 `@{...}` 表达式。`DEC` 用于解密，`CRE` 用于向应用提供的凭据实现取值。配置初次读取与通过 `ConfigRepository.getTextConfig` 重新读取都会执行求值。

### 使用 DEC 解密配置

配置中的写法如下，替换 `<密文>` 为实际加密结果。

```properties
spring.datasource.password=@{DEC('<密文>')}
```

加密时使用 Wind 的 `AesTextEncryptor`，密码参数取与运行环境相同的 `WIND_CONFIG_SECRET_KEY`，盐使用 `WindConstants.WIND`。下面的代码放在本地加密工具或测试方法中，`plainText` 为待加密内容。

```java
import com.wind.common.WindConstants;
import com.wind.security.crypto.symmetric.AesTextEncryptor;

String key = System.getenv("WIND_CONFIG_SECRET_KEY");
String ciphertext = new AesTextEncryptor(key, WindConstants.WIND).encrypt(plainText);
```

运行应用时，通过环境变量或 JVM 系统属性提供同一个 `WIND_CONFIG_SECRET_KEY`；同名值以 JVM 系统属性优先。新键为空白或未设置时，当前实现仍兼容已弃用的 `WIND_SAE_KEY`，迁移时保留原密钥值。该密钥用于创建解密器，启动后更新需要重启应用。没有可用密钥时，默认解密器原样返回输入；解密失败也保留密文，应在实际使用位置确认得到的是明文。[解密器选择](../../wind-config-center/core/src/main/java/com/wind/configcenter/core/ConfigFunctionRootObject.java)

### 使用 CRE 读取凭据

凭据提供者返回纯文本时，传一个凭据名称。

```properties
spring.datasource.password=@{CRE('database-password')}
```

凭据提供者返回 JSON 时，第二个参数指定 JSON 的字符串字段。例如凭据 `database-account` 的内容为 `{"username":"demo_user","password":"example-value"}`，可分别读取两个值。

```properties
spring.datasource.username=@{CRE('database-account','username')}
spring.datasource.password=@{CRE('database-account','password')}
```

凭据名称由提供者解释。使用阿里云 KMS 时，Wind Integration 的实现按名称读取托管凭据，返回纯文本或 JSON；其初始访问身份必须由运行环境独立提供，不能依赖这次尚未读取到的凭据。认证方式、端点和默认提供者的装配见 [Integration 的 KMS 接入](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/alibabacloud/kms.md)。使用其他凭据服务时，实现下面的提供者接口即可。

表达式参数使用英文单引号，多个参数用英文逗号分隔。表达式求值失败时，加载器保留本次求值的原文本；远程文件按整份文本求值，因此不能假定前面的表达式已经替换成功。失败日志包含异常消息，表达式中不要直接嵌入明文凭据。[表达式求值](../../wind-config-center/core/src/main/java/com/wind/configcenter/core/ConfigFunctionEvaluator.java)

<a id="credentials-provider"></a>

### 注册凭据提供者

已有凭据集成模块时，使用其实现。本地开发可以从环境变量读取同名凭据，将下面的文件放到启动模块的 `src/main/java/com/example/demo/config/EnvironmentCredentialsProvider.java`。

```java
package com.example.demo.config;

import com.wind.core.WindCredentialsProvider;

public final class EnvironmentCredentialsProvider implements WindCredentialsProvider {
    @Override
    public String getCredentials(String credentialsName) {
        String value = System.getenv(credentialsName);
        if (value == null) {
            throw new IllegalStateException("未设置凭据环境变量 " + credentialsName);
        }
        return value;
    }
}
```

在同一模块创建 `src/main/resources/META-INF/services/com.wind.core.WindCredentialsProvider`，内容为实现类的全名。

```text
com.example.demo.config.EnvironmentCredentialsProvider
```

提供者需要公开的无参构造方法，上面的类自带这个构造方法。加载发生在 Spring Bean 初始化之前，提供者需要自行取得凭据。使用这个本地实现时，可在启动环境中设置 `DEMO_DB_PASSWORD`，再将配置写成 `@{CRE('DEMO_DB_PASSWORD')}`。JSON 凭据同样可以存入环境变量后按字段读取。[凭据接口](../../wind-core/src/main/java/com/wind/core/WindCredentialsProvider.java)

[返回文档首页](../README.md)
