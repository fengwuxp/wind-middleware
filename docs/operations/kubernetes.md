# 滚动发布与优雅下线

滚动发布要同时解决两件事：新实例确认能接流量后再替换旧实例，旧实例停止接收新流量后仍有时间处理在途请求。Deployment、健康探针、Service 路由和应用关闭过程分别参与其中，单独设置 `maxUnavailable: 0` 或 `server.shutdown=graceful` 都不能保证发布无损。

本页以仓库的 [Deployment 模板](../../k8s/app.yaml)、[Service 模板](../../k8s/service.yaml) 和 Wind 停机健康指标为依据。应用使用 JDK 25、Spring Boot 4.1；镜像制作见[构建与运行应用镜像](container-images.md)，管理端点与健康组见[监控与健康检查](observability.md)。Kubernetes 行为还需对照实际集群版本与入口控制器验证。

通过阿里云云效 Flow 发布时，镜像输出、模板变量和集群连接的配置见[云效构建与部署](aliyun-devops.md)。

## 先把模板接成同一个应用

将两个模板复制到应用的部署配置目录，由现有发布流水线或模板工具填入实际值。`${...}` 是文本占位符，Kubernetes 不会自动按终端环境变量替换它们。

| 模板变量 | 要核对的内容 |
| --- | --- |
| `K8S_NAMESPACE`、`SPRING_APPLICATION_NAME`、`SPRING_PROFILE_ACTIVE` | 资源命名空间、应用名与环境标签；Deployment selector、Pod labels 和 Service selector 要一致 |
| `IMAGE`、`REPLICAS` | 已构建的准确镜像和副本数；replicas 渲染后是整数，镜像应可重复定位到同一构件 |
| `REQUEST_CPU`、`REQUEST_MEMORY`、`LIMIT_CPU`、`LIMIT_MEMORY` | 调度资源与运行上限，还要容纳发布时增加的实例 |
| `JAVA_OPTS`、`SPRING_CLOUD_OPTS`、`TIME_ZONE` | JVM、配置中心相关参数和运行时区；避免把凭据直接写进发布记录 |

当前模板用 `SPRING_APPLICATION_NAME` 同时填写资源名、选择器和容器中的应用名。`demoapp` 可以直接共用。`demo_app` 符合[应用命名约定](../development/conventions.md#应用构件和包的命名)，但 Deployment 和 Service 名不能含下划线。为这个应用新建部署时，先在应用的模板中把资源名与 Spring 应用名分开，再核对渲染结果。

- 容器保留 `SPRING_APPLICATION_NAME=demo_app`，应用的 `spring.application.name` 仍为 `demo_app`，Nacos 业务配置仍读 `APP / demo_app.properties`。
- Deployment 和容器可命名为 `demo-app`，Service 可命名为 `demo-app-svc`。调用方使用实际的 Service 名。
- Deployment 的 `spec.selector.matchLabels`、Pod 模板的 `metadata.labels` 和 Service 的 `spec.selector` 都使用 `application: demo-app` 和相同的环境标签。已有 Deployment 要保留原选择器。

模板通过 Downward API 注入 Pod 名和 IP，业务端口为 8080、管理端口为 8899。Service 是 ClusterIP，按标签选择 Pod，将端口 80 转发到 8080；它没有暴露管理端口，也没有自动创建公网 Ingress。探针直接访问 Pod 的 8899，不要求 Service 先暴露这个端口。容器 `ports` 中只声明 8080 也不会阻止应用监听 8899，实际监听、访问授权和网络策略仍须满足探针要求。

Prometheus 注解只是提供发现信息，需采集器实际消费；`imagePullPolicy: IfNotPresent` 也不能保证复用标签时节点拉到新镜像。发布前应在渲染结果中核对镜像标识、选择器、数值类型、资源和端点，不直接提交仍含占位符的文件。

## 选择先增还是先减

仓库采用以下 Deployment 配置片段：

```yaml
spec:
  strategy:
    type: RollingUpdate
    rollingUpdate:
      maxSurge: 1
      maxUnavailable: 0
```

| 设置 | 更新时的取舍 |
| --- | --- |
| `maxSurge: 1`、`maxUnavailable: 0` | 允许先增加一个实例，保持期望的可用副本数，再逐步缩减旧实例；需要额外调度和运行资源 |
| `maxSurge: 0`、`maxUnavailable: 1` | 允许先减少一个旧实例再补新实例，降低增量容量要求；单副本时可能出现没有可用实例的窗口 |

这两个值约束控制器的更新策略，不会防止应用崩溃、探针误判或节点故障。旧 Pod 可能仍在终止并占用资源，不能用副本数加一作为所有时刻的资源绝对上限。新实例一直不就绪时，先增后减的发布也可能停在等待状态，应检查启动、镜像和资源，而不是跳过就绪检查。

模板未设置 `minReadySeconds`，其默认值为 0：Pod 一旦就绪即可被控制器视为可用，不代表已经经过一段稳定承载期。需要稳定观察窗口时，按应用启动与预热行为配置并验证。[Deployment 更新策略](https://kubernetes.io/docs/concepts/workloads/controllers/deployment/)

## 用三种探针决定启动、接流量和重启

仓库三个 HTTP 探针都访问管理端口 8899，当前值如下：

| 探针 | 路径 | 初始延迟 | 周期 | 单次超时 | 连续失败阈值 |
| --- | --- | --- | --- | --- | --- |
| startupProbe | `/actuator/health/readiness` | 20 秒 | 10 秒 | 1 秒 | 10 次 |
| readinessProbe | `/actuator/health/readiness` | 10 秒 | 3 秒 | 1 秒 | 3 次 |
| livenessProbe | `/actuator/health/liveness` | 10 秒 | 10 秒 | 1 秒 | 5 次 |

startup 成功前不执行 readiness 和 liveness；成功后由后两者持续判断是否接流量、是否需要重启。readiness 失败只使容器退出就绪状态，仍会继续探测；startup 或 liveness 达到失败条件则触发容器终止及重启策略。不要用检查外部共享依赖的失败直接触发所有实例反复重启。

`initialDelaySeconds`、`periodSeconds`、`timeoutSeconds` 和连续失败次数共同影响观察时机；它们不是“恰好第几秒摘流或重启”的承诺。负载、调度、探针执行时刻和版本差异都会影响结果，未就绪时 readiness 的执行频率还可能加快。先用启动最慢场景、短暂故障与恢复场景校准，再调整阈值。[探针语义与参数](https://kubernetes.io/docs/concepts/workloads/pods/probes/)

本模板把 readiness 同时作为 startup 判断，因此任何加入 readiness 的外部条件也可能延长启动或导致启动探针失败。探针应得到真实健康响应，而非认证跳转页。独立管理端口健康也不能证明 8080 业务入口正常；必要时采用业务端口上的 `/readyz`、`/livez` 并同步修改探针，接线见[健康与管理端口](observability.md#对接仓库中的-kubernetes-模板)。

需要在接流量前加载数据或预热执行路径时，先确定应用的完成条件，再安排探针预算；具体时序与失败处理见[启动阶段与预热](startup-warmup.md)。

## 让摘流先于进程退出

正常删除或缩容旧 Pod 时，平台终止和端点更新并行推进，大致关系如下：

```text
Pod 进入终止过程，宽限期开始计时
  ├─ 控制面更新 Service 对应端点的终止/就绪状态 → 路由组件逐步感知
  └─ kubelet 执行 preStop → hook 返回 → 向容器主进程发送终止信号
                                              ↓
                                   应用停止接新请求、处理在途请求并退出
宽限期耗尽仍未结束 → 平台可强制终止
```

通常的容器停止信号是 SIGTERM，实际还应核对镜像的 STOPSIGNAL。启动脚本用 `exec java` 可以让 Java 接替 Shell，避免信号只到达中间 Shell；存在 init 或包装脚本时，要验证其转发行为。

Pod 删除本身会使对应端点进入终止状态，并将 ready 标为 false，不必先创建 Wind 标记才会发生。这个状态变化不等于所有网关、负载均衡器和客户端已经同步，已有连接也不一定立即关闭。preStop 可为路由传播留时间，但 hook 返回后才进入平台正常的发信号步骤；等待越长，留给应用关闭的预算越少。[Pod 终止流程](https://kubernetes.io/docs/concepts/workloads/pods/pod-termination/) · [生命周期 hook](https://kubernetes.io/docs/concepts/containers/container-lifecycle-hooks/)

### 可选：把 Wind 停机标记接到 readiness

应用已接入 `wind-server` 与 Actuator 时，可在实际应用配置中明确：

```properties
management.server.port=8899
management.endpoint.health.probes.enabled=true
wind.server.health.graceful-shutdown.enabled=true
management.endpoint.health.group.readiness.include=readinessState,gracefulShutdown
server.shutdown=graceful
spring.lifecycle.timeout-per-shutdown-phase=20s
```

已有 readiness 成员时追加 `gracefulShutdown`，不要覆盖原业务检查。`GracefulShutdownHealthIndicator` 在独立调度线程中按 3 秒固定延迟检查 `/tmp/8899`，文件存在时报告 DOWN，路径不随管理端口配置变化。它不退出进程、不直接拒绝业务请求，也不清理标记。[健康指标源码](../../wind-server/src/main/java/com/wind/server/actuator/health/GracefulShutdownHealthIndicator.java) · [Bean 开关](../guides/web-server.md#参与停机与服务器配置)

优先把标记留在当前容器独享、随容器重建的可写层。若 `/tmp` 挂载了 `emptyDir` 等在同一 Pod 内容器重启后仍保留数据的卷，旧标记会影响下一次 readiness。本模板的 startup 也检查同一路径，可能因此反复重启。确需保留卷时，先确认路径专属于该应用容器、旧进程已退出，再由启动脚本在 JVM 启动前只处理本应用遗留的标记。不要让副本共用标记，也不要在共享目录中无条件删除文件。

下面是替换模板中 `spec.template.spec` 对应字段的示例片段，其余镜像、标签、资源和探针仍保留。它直接调用已有 Shell，不依赖镜像中的停机脚本名：

```yaml
spec:
  template:
    spec:
      terminationGracePeriodSeconds: 45
      containers:
        - name: order-api
          lifecycle:
            preStop:
              exec:
                command: ["/bin/sh", "-c", "touch /tmp/8899 && sleep 15"]
```

将 `order-api` 换成实际容器名，在已有 Deployment 的相应位置修改，不把这个不完整片段作为独立资源提交。镜像需有 `/bin/sh`、`touch`、`sleep`，应用用户需能写该路径。这个 hook 只创建标记并等待，返回后由平台发送终止信号；不会主动调用 shutdown 端点。15 秒是演示值，应以健康检查、探针判断和实际路由传播的观测来决定，不能据此承诺此时已无新请求。

在测试环境先验证“标记存在 → readiness 返回非成功 → Pod 不就绪”的实际链路，并确认 liveness 未被这个标记错误拖为失败。再验证正常发布时新请求逐步转移、原实例继续处理在途请求、hook 返回后应用收到终止信号。

另测一次带停机标记的同 Pod 容器重启。核对 Pod UID 不变、容器重启计数增加，确认新进程启动时没有遗留标记，startup 通过、readiness 恢复，且观察多个检查周期后仍然就绪。仅替换整个 Pod 无法验证卷中标记是否会残留。

### 给整个关闭过程留预算

模板的 `terminationGracePeriodSeconds: 45` 包括 preStop 执行时间和应用正常退出时间，不是 hook 之后再给 45 秒。Spring 的 `timeout-per-shutdown-phase` 是每个生命周期阶段的等待上限，也不是整个 JVM 的总关闭上限；还要考虑多个阶段、连接释放和业务任务。不要把示例中的 15、20、45 简单相减后当作固定的安全余量。

为关闭过程安排预算时，应覆盖 hook、路由传播所需等待、Web 在途请求、应用后台工作的收尾以及观测到的余量。异步任务、MQ 消费、长连接和正在提交的事务需要各自明确的停止与恢复规则；Web graceful shutdown 不会自动替它们保存进度或实现重试幂等。超期强停、节点突然失联也不会完整执行理想流程。[Spring Boot 优雅关闭](https://docs.spring.io/spring-boot/4.1/reference/web/graceful-shutdown.html)

### 现有脚本不能直接视为已经接通

当前仓库模板调用 `/home/admin/run/pre-stop.sh`，相邻镜像仓库的 JDK 21 镜像实际复制的是 `prestop.sh`。历史示例还出现过脚本标题与 hook 路径不一致的情况。使用脚本式 hook 时，必须对齐 manifest、镜像 COPY 目标、执行权限和 Shell；仅有 YAML 路径并不证明文件存在。

历史停机方案先等待 20 秒，再 POST 本机 8899 的 `/actuator/shutdown`，根据 curl 退出状态打印结果，最后再等 10 秒。它希望给摘流和请求收尾留时间，但固定等待不能证明路由已经更新；curl 未启用 HTTP 失败判断时，收到 4xx/5xx 仍可能返回退出码 0，且未设超时的请求会耗尽 hook 预算。shutdown 端点还需要显式开放和授权，返回响应也不等于整个应用已退出。

当前相邻仓库的 `java/21/prestop.sh` 则用 `jps` 模糊匹配进程，先做线程转储、等 15 秒、发送 TERM，再等 10 秒；它没有创建 `/tmp/8899`。这与上面的标记方案和历史 HTTP 关闭方案是不同实现，不能拼接成一条已验证流程。部署时选择并验证一种完整接线；本页不要求用脚本重复发送信号或绕过平台终止机制。

## 在一次发布中观察请求与生命周期

在隔离测试环境准备一个可重复、无写入副作用且正常返回 HTTP 200 的业务请求，从客户端实际使用的网关或 Service 入口访问，不只直连某个 Pod。用已有发布流程更新 Deployment 镜像，让负载覆盖发布前、滚动过程和旧实例退出后；同时记录 Pod、端点、hook、应用关闭日志和请求结果。不要通过直接杀进程来替代正常滚动发布验证。

下面脚本保存为测试工作目录中的 `wrk-test.lua`，逐线程统计非预期 HTTP 状态码，最后汇总，不打印响应正文：

```lua
threads = {}
status_counts = {}

function setup(thread)
    table.insert(threads, thread)
end

function response(status, headers, body)
    if status ~= 200 then
        status_counts[status] = (status_counts[status] or 0) + 1
    end
end

function done(summary, latency, requests)
    local totals = {}
    for _, thread in ipairs(threads) do
        for status, count in pairs(thread:get("status_counts")) do
            totals[status] = (totals[status] or 0) + count
        end
    end
    for status, count in pairs(totals) do
        io.write(string.format("HTTP %d: %d\n", status, count))
    end
end
```

在已安装 wrk 的测试机上，从小负载开始；将地址替换为已获准的测试入口：

```sh
wrk -t2 -c10 -d90s -s ./wrk-test.lua --latency \
    'http://order-api.test.example.com/api/ping'
```

`-t` 是线程数，`-c` 是总连接数，`-d` 是持续时间，`-s` 指定 Lua 脚本，`--latency` 输出延迟分布。旧示例的 8 线程、500 连接、90 秒仅代表一次负载设置，不是默认容量；脚本选项应为 `-s` 或 `--script`，不能写成 `--s`。按已经确认的容量逐步调整，并确保窗口覆盖实际发布全过程。[wrk 参数](https://github.com/wg/wrk) · [脚本接口](https://github.com/wg/wrk/blob/master/SCRIPTING)

非 200 计数只适用于这里约定返回 200 的接口，其他成功状态应按接口契约调整。还要看 wrk 的连接、读写、超时错误和延迟；没有 HTTP 响应的失败不会进入 response 回调，HTTP 200 内的业务失败也不会自动被本脚本识别。自定义 response 回调本身有处理成本，单次 90 秒没有报错不能证明所有发布、长请求和故障情况都无损。

验收时按时间对照请求记录、端点变化和容器日志，标出异常窗口及受影响的业务请求。仅看 rollout 完成或探针 UP 无法确认以下结果。

- 新实例实际接到流量后旧实例才退出。对照端点变化和旧实例最后收到新请求的时间，检查路由更新期间是否仍有流量到达旧实例。
- 旧实例停止接收新流量后，在途请求仍能完成。核对 hook 结束、应用收到终止信号和进程退出的时间，确认是否在终止期限内正常退出或被强制终止。
- 在隔离测试环境中分别延长请求、模拟短暂启动失败，检查请求结果和滚动进度是否符合预定策略。

[返回 Wiki](../README.md)
