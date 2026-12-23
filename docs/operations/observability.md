# 监控应用状态与运行指标

Actuator 把应用的健康状态、指标和运行信息提供给探针、监控系统及运维人员。`wind-server` 已依赖 Spring Boot Actuator 和 Micrometer Prometheus registry；应用仍需决定开放哪些端点、从哪个地址访问，以及谁有权调用。本文按当前 Spring Boot 4.1 配置。

健康探针回答实例是否应继续运行、是否可以接收流量；指标用于观察一段时间内的请求、资源和业务变化；构件信息用于核对运行版本。这三类信息需要结合使用，单次健康检查成功不代表业务链路全部正常。

## 先分清三个条件

一个 Actuator HTTP 请求能成功，需要同时满足以下条件。

| 条件 | 决定什么 | 常见配置或接线 |
| --- | --- | --- |
| 端点及操作可用 | 依赖、Bean 和自动配置条件满足，允许相应读写操作 | `management.endpoint.<id>.access`；自定义端点需注册 Bean |
| HTTP 暴露 | 把可用操作映射为 HTTP 路径 | `management.endpoints.web.exposure.include`，默认仅 `health` |
| 访问授权 | 哪些调用者能访问该路径、执行该操作 | 应用的 Security 过滤链，以及管理网络的访问规则 |

`access=read-only` 仅保留读取操作，`unrestricted` 允许端点提供的读写操作，`none` 禁止访问；这里的 access 不代表调用者身份或角色授权。自动配置还会根据端点是否可用决定创建哪些 Bean。仅把名称加入 HTTP 暴露列表，不能创建缺少依赖或未注册的端点。

`management.endpoints.access.default` 设置各端点的默认操作权限，单个端点可以覆盖；`management.endpoints.access.max-permitted` 是所有端点共同的上限。HTTP 的 `exclude` 优先于 `include`。排查端点缺失时，需要一起查看这些设置。

使用 Spring Security 默认管理安全自动配置时，健康端点通常允许匿名访问，其他请求需要认证；应用提供自己的 `SecurityFilterChain` 后，这套默认规则会退让。不能仅凭 `wind-server` 包含部分 Security 依赖，推断管理端点已经受到保护。应用应把管理路径、健康探针和抓取账号纳入自己的访问规则，认证接线见 [Wind Security](https://github.com/fengwuxp/wind-security/blob/main/docs/guides/authentication.md)。

## 配置一个只读监控入口

将下面内容放入应用启动配置，例如 `src/main/resources/application.properties`。同环境统一管理时，也可以使用 [Nacos 全局配置](../guides/nacos-config.md#全局配置)。这是选择四个读取端点的示例，合并到已有配置时保留应用明确需要的其他端点。

```properties
management.server.port=8899
management.endpoints.access.default=none
management.endpoint.health.access=read-only
management.endpoint.info.access=read-only
management.endpoint.metrics.access=read-only
management.endpoint.prometheus.access=read-only
management.endpoints.web.exposure.include=health,info,metrics,prometheus
management.endpoint.health.show-details=never
management.endpoint.health.probes.enabled=true
```

默认路径前缀是 `/actuator`。未设置 `management.server.port` 时，管理端点与业务共用 `server.port`；上例将管理 HTTP 入口放到 8899。需要改变前缀时配置 `management.endpoints.web.base-path`，同时调整探针和抓取路径。独立管理端口可用 `management.server.address` 指定监听地址；绑定到回环地址后，远端探针和采集器便不能直接连接它。

独立端口用于区分访问入口，不自动阻止公网访问，也不自动完成认证。部署时需确认实际监听地址、网络路由和过滤链；HTTP 暴露配置也不管理 JMX 暴露范围。

下面是各端点的用途。按需要增加到暴露列表和 access 配置中，不必一次开放全部端点。

| 端点 | 用途与选择条件 |
| --- | --- |
| `health` | 总体健康状态，以及 liveness、readiness 健康组 |
| `info` | 已注册的信息贡献者提供的应用信息；没有相应信息时可能返回 `{}` |
| `metrics` | 查询 Micrometer 指标名称、数值和标签，适合定位某个指标 |
| `prometheus` | 输出 Prometheus 可抓取的指标文本，供采集器定时拉取 |
| `gitinfos` | Wind 的构件 Git 信息端点，需要额外注册端点 Bean 和构建资源 |
| `loggers` | 查询日志级别；允许写操作时可临时调整级别 |
| `beans` | 查询 Spring Bean 组成，按需用于装配排查 |
| `mappings` | 查询请求映射，按需用于接口或端点路径排查 |
| `env` | 查询环境属性及来源；脱敏和授权条件需另外核对，不等于可以公开配置 |
| `shutdown` | 通过写操作关闭应用上下文，仅在明确需要远程关闭入口时选择 |

`beans`、`mappings`、`env` 会暴露应用内部结构或配置线索，通常只给有对应诊断权限的调用者。需要它们时设置对应端点的 `access=read-only`，并在现有 HTTP 暴露列表中追加名称。

## 健康、存活和就绪分别看什么

使用上例配置后，健康入口为：

| 请求 | 用途 |
| --- | --- |
| `GET /actuator/health` | 聚合当前启用的健康贡献者，具体组成取决于依赖、Bean 和配置 |
| `GET /actuator/health/liveness` | 进程内部是否处于可存活状态，供平台判断是否需要重启 |
| `GET /actuator/health/readiness` | 当前是否接受业务流量，供平台决定是否将请求路由到该实例 |

Boot 4.1 默认启用 probes；显式填写 `probes.enabled=true` 可以表达部署约定。默认 liveness 组包含 `livenessState`，readiness 组包含 `readinessState`，不会自动把数据库、Redis 等外部依赖全部加入。就绪状态拒绝流量时，readiness 返回 `OUT_OF_SERVICE` 和 HTTP 503，liveness 仍可能返回 `UP` 和 HTTP 200。

不要把共享数据库的一次故障直接等同于所有实例都应重启。外部依赖是否加入 readiness，应依据应用在该依赖失效后还能否提供所承诺的服务决定；总体 `/health` 的组成也应单独核对。

接流量前必须完成的数据加载或预热，需要由应用定义完成条件；默认 readiness 不会识别这些业务动作。启动阶段的接入位置、异步处理和失败影响见[启动阶段与预热](startup-warmup.md)。

### 控制检查内容和详情

`management.endpoint.health.show-details` 支持 `never`、`when-authorized`、`always`。上例使用 `never`，不向调用方返回内部检查详情。需要运维人员查看详情时，可以使用 `when-authorized` 并配置实际的认证、角色规则；`management.endpoint.health.roles` 可限定有权查看详情的角色。`always` 会向所有能访问该端点的调用者显示详情，不适合作为通用默认。

旧配置中的 `management.health.defaults.enabled=false` 会关闭受默认健康开关控制的自动健康检查，例如相关数据库或磁盘检查；显式启用的检查和应用自定义贡献者仍需分别判断。它可以减少不需要的依赖探测，但此后 `/health` 为 UP 也不能证明那些依赖可用。

`management.health.livenessstate.enabled=true` 和 `management.health.readinessstate.enabled=true` 可单独创建这两个可用性指标；在 Boot 4.1 已启用 probes 的情况下，不必再重复设置。应用需要调整检查范围时，选择具体指标或健康组，不用关闭全部默认检查来代替分组。

### 对接仓库中的 Kubernetes 模板

[应用模板](../../k8s/app.yaml)使用 8899 上的 readiness 作为启动探针和就绪探针，使用 liveness 作为存活探针。就绪失败会影响流量接入，存活失败达到阈值则由 Kubernetes 执行重启策略，两者不能互换。

独立管理端口能够响应，不保证业务端口也能处理请求。需要让探针经过业务 HTTP 入口时，可设置 `management.endpoint.health.probes.add-additional-paths=true`，在主端口提供 `/livez` 和 `/readyz`，并同步修改实际探针目标及访问规则。

Wind 另有停机标记指标：启用后，每三秒检查固定路径 `/tmp/8899` 是否存在，并报告 UP 或 DOWN。它不会因为管理端口改变而改变路径，也不会自行排空请求或退出进程。需要将它纳入 readiness 时，按[服务端停机接线](../guides/web-server.md#参与停机与服务器配置)启用 Bean 并追加健康组成员；不要只创建标记就认为流量已停止。

`server.shutdown=graceful` 控制收到关闭请求后的服务端排空过程；还需结合 `spring.lifecycle.timeout-per-shutdown-phase`、探针与路由更新时间，以及平台终止等待时间。仓库模板引用的 pre-stop 脚本由运行镜像提供，模板本身不证明脚本已存在或停机流程已经生效。完整时序与验证见[滚动发布与优雅下线](kubernetes.md#让摘流先于进程退出)。

## 查询指标并让 Prometheus 拉取

`metrics` 和 `prometheus` 读取的是 Micrometer 指标，但用途和输出不同。先查询 `/actuator/metrics` 取得当前已有的指标名称，再请求某个名称。例如应用已经注册 JVM 内存指标时：

```bash
curl -i 'http://127.0.0.1:8899/actuator/metrics'
curl -i 'http://127.0.0.1:8899/actuator/metrics/jvm.memory.used?tag=area:heap'
curl -i 'http://127.0.0.1:8899/actuator/prometheus'
```

命令中的地址表示本机或已经转发到本机的管理端口；使用实际环境时替换地址，并按应用认证方式携带凭据。某些指标需要组件创建或产生请求后才出现，应先查返回的名称和标签，不假定每个应用的指标集合完全相同。`metrics` 使用点分名称，Prometheus 输出通常转换为下划线名称并附加单位或类型后缀。

`wind-server` 已带 Prometheus registry，正常自动配置下可生成抓取端点；若应用排除了该依赖，或关闭了 `management.prometheus.metrics.export.enabled`，需先恢复对应组件。端点可以访问后，还需要配置 Prometheus 的抓取目标，例如在采集器的 `prometheus.yml` 中增加：

```yaml
scrape_configs:
  - job_name: wind-demo
    metrics_path: /actuator/prometheus
    static_configs:
      - targets: ['wind-demo.internal:8899']
```

`wind-demo.internal` 是示例主机名，要替换为采集器能访问的实际目标。HTTPS、认证和服务发现方式按部署设置，采集器也必须获准访问该端点。到 Prometheus 的 Targets 页面确认目标为 UP，并核对最近一次抓取错误和实际指标，才算完成这条采集链路。

仓库 Kubernetes 模板已有 `prometheus.io/scrape=true`、端口 8899 和 `/actuator/prometheus` 路径注解。注解只有被采集器的发现规则识别才会生效；[业务 Service](../../k8s/service.yaml)仅将端口 80 转发到业务端口 8080，不会顺带提供管理端口。实际采用 Pod 发现还是管理 Service，需要与采集配置和网络可达性一致。

## 核对正在运行的构件

Wind 的 `gitinfos` 用 artifactId 定位 JAR 中的构建资源。按照[构件信息端点接线](../guides/web-server.md#查询实际运行的构件)注册 `JarGitInfosEndpoint` 后，将 `gitinfos` 加到现有 HTTP 暴露列表；使用前面的默认拒绝配置时，还需设置：

```properties
management.endpoint.gitinfos.access=read-only
```

随后查询指定构件：

```bash
curl -i 'http://127.0.0.1:8899/actuator/gitinfos/wind-server'
```

端点读取 `META-INF/wind-server/git.properties`。换成其他 artifactId 时，对应路径为 `META-INF/{artifactId}/git.properties`；资源不存在时，当前实现返回空属性 `{}`，不是自动判断服务不健康。

当前根 [POM](../../pom.xml)在 `发布版本` profile 中配置 `pl.project13.maven:git-commit-id-plugin:4.9.10`，于 Maven `initialize` 阶段执行 `revision`，开启 `generateGitPropertiesFile`，输出到 `${project.build.outputDirectory}/META-INF/${project.artifactId}/git.properties`。日期格式为 `yyyy-MM-dd HH:mm:ss`，仅导出以下六个字段：

| 字段 | 内容 |
| --- | --- |
| `git.branch` | 构建时的分支 |
| `git.build.time` | 构建时间 |
| `git.build.version` | 构建版本 |
| `git.commit.id` | 完整提交标识 |
| `git.commit.id.abbrev` | 缩写提交标识 |
| `git.commit.time` | 提交时间 |

profile 还配置了 `gitDescribe.skip=false`、`always=false`、`dirty=-dirty`；实际写入文件的字段仍受上述 `includeOnlyProperties` 限制。采用其他构建方式时，需要确认最终 JAR 包内确实包含该资源。普通 `/actuator/info` 不会自动代替这个按构件路径读取的端点。

将返回的提交和版本与本次发布清单比较，可以定位运行构件；读到一个提交标识本身，不表示它就是期望版本，也不能代替对依赖、配置和业务行为的核对。

## 需要写操作时再单独开放

### 临时调整日志级别

通过 HTTP 查询日志级别时，在现有暴露列表中追加 `loggers`，并在管理网络和应用安全规则中允许指定诊断人员访问对应的 GET 路径。沿用前面的只读监控配置时，保留原有四个端点。

```properties
management.endpoint.loggers.access=read-only
management.endpoints.web.exposure.include=health,info,metrics,prometheus,loggers
```

临时修改级别时，保留 HTTP 暴露配置，把上面的 `read-only` 改为 `unrestricted`，并单独授权指定运维主体执行 POST。若全局 `max-permitted=read-only`，单个端点的设置不能突破该上限。

```properties
management.endpoint.loggers.access=unrestricted
```

下面以已存在的 logger `com.example.demo` 为例。先从列表中确定名称，再记录它当前的 `configuredLevel` 和 `effectiveLevel`；前者是显式配置，后者是考虑继承后的实际级别。

```bash
curl -i 'http://127.0.0.1:8899/actuator/loggers'
curl -i 'http://127.0.0.1:8899/actuator/loggers/com.example.demo'
curl -i -X POST 'http://127.0.0.1:8899/actuator/loggers/com.example.demo' \
  -H 'Content-Type: application/json' \
  -d '{"configuredLevel":"ERROR"}'
curl -i 'http://127.0.0.1:8899/actuator/loggers/com.example.demo'
```

POST 成功时返回 204，再次 GET 应看到新的级别。排查完成后恢复原来的 `configuredLevel`：原来为 `WARN` 就写回 `WARN`；原来没有显式配置、字段缺省或为 null 时，清除覆盖以恢复继承，而不是统一改成 INFO。

```bash
curl -i -X POST 'http://127.0.0.1:8899/actuator/loggers/com.example.demo' \
  -H 'Content-Type: application/json' \
  -d '{"configuredLevel":null}'
curl -i 'http://127.0.0.1:8899/actuator/loggers/com.example.demo'
```

调整作用于当前实例的运行时日志系统，不会持久化回 Logback 文件或配置中心，也不会自动同步所有副本。只读 access 下没有这项写操作；即使允许写操作，认证、授权或 CSRF 规则仍可能拒绝 POST，需要按应用的安全策略处理。

### 通过端点关闭应用

多数部署可以由平台发送终止信号，不需要 HTTP 关闭入口。确实采用 Actuator shutdown 时，设置 `management.endpoint.shutdown.access=unrestricted`、在现有 HTTP 暴露列表中追加 `shutdown`，并配置专门的调用授权。它是 `POST /actuator/shutdown` 写操作，GET 和 `access=read-only` 不能代替；调用会关闭当前应用上下文。

旧的 `management.endpoint.shutdown.enabled=true` 在 Boot 4.1 仍有兼容路径，但已弃用，应迁移为上述 access 配置。对应新旧键不能同时保留；全局旧键 `management.endpoints.enabled-by-default` 同样应迁移为 `management.endpoints.access.default`，不要和新键并用。`server.shutdown=graceful` 说明关闭时如何处理在途请求，不会自行开放或授权 shutdown 端点。

## 根据现象排查

| 现象 | 先核对 |
| --- | --- |
| 连接失败 | 管理端口是否监听、监听地址、实际路由及网络规则；先区别业务端口和管理端口 |
| 端点返回 404 | 路径前缀、Bean 或依赖、access、HTTP include/exclude；`gitinfos` 还需要注册端点 |
| 返回 401、403 或登录跳转 | 当前请求命中的 Security 过滤链、调用凭据、角色规则；写操作还可能涉及 CSRF |
| GET 正常但 POST 为 405 | 是否仅允许 read-only，以及该端点是否本来就提供写操作 |
| 健康返回 503 | 失败的是总体健康还是某个健康组，再定位该组成员；不要直接据此扩大重启范围 |
| Prometheus 端点正常但没有采集数据 | 采集目标、发现规则、路径、网络与认证，再检查 Targets 错误和指标是否已产生 |
| `gitinfos` 返回 `{}` | artifactId 是否正确、最终 JAR 是否包含对应构建资源、构建 profile 是否实际启用 |

日志中的请求关联方式见[请求追踪](../guides/request-tracing.md)，日志输出接线见 [Kafka 日志](../guides/kafka-logging.md)。这些能力帮助解释一次请求或一段运行状态，不替代指标采集与告警配置。

需要进一步观察目标 JVM 的线程或方法时，见 [Arthas 诊断指南](troubleshooting.md)。端点配置参考 [Spring Boot 4.1 文档](https://docs.spring.io/spring-boot/4.1/reference/actuator/endpoints.html)，具体默认值与兼容行为应以应用使用的小版本为准。

[返回 Wiki](../README.md)
