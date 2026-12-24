# 使用云效构建与部署

云效 Flow 负责把代码检出、构建、镜像推送和部署步骤串起来。这里有两种流程：基础镜像流水线交付可复用的 Java 运行环境；应用流水线把某次源码构建为可执行 JAR 和应用镜像，再把同一镜像发布到目标集群。不要把基础镜像中的 JDK、CI 构建任务使用的 JDK 和应用运行时的 JVM 参数混为一组设置。

本文使用通用示例名 `example`、命名空间 `demo-dev` 和占位仓库 `registry.example.com`。实际账号、地址和凭据由团队的服务连接与部署配置提供。Dockerfile、启动脚本和滚动发布机制分别见[基础镜像](java-base-images.md)、[应用镜像](container-images.md)及 [Kubernetes 指南](kubernetes.md)；本页说明它们在流水线中如何交接。

## 先准备访问身份和运行环境

| 环节 | 需要具备的条件 |
| --- | --- |
| 检出代码 | Flow 能访问所选代码仓库，并明确本次分支、Tag 或提交及任务工作目录 |
| 编译应用 | 构建环境有匹配的 JDK 25、Maven 和依赖仓库配置；生成工程的编译设置也已对齐 |
| 构建镜像 | 构建器能拉取选定基底，支持目标架构，并能读取完整构建 context |
| 推送镜像 | 选择有目标仓库推送权限的镜像服务连接，或使用所选步骤支持的凭据管理方式 |
| 提交部署 | Kubernetes 服务连接能访问正确集群，并有目标命名空间所需的发布权限 |
| Pod 拉取镜像 | 节点或 Pod 使用的身份能拉取完整镜像地址，且网络可达 |

构建器能推送镜像，不表示运行节点也能拉取。镜像仓库服务连接与集群连接也不是同一个权限。选择私有构建集群还是云效提供的构建环境，应依据代码、依赖仓库、镜像仓库和集群的实际可达性决定；不要把某个历史构建环境或工具版本当作平台当前默认。

## 流程一：交付 Java 基础镜像

这条流程从基础镜像仓库检出 Dockerfile 和脚本，准备 context，构建并推送，再输出镜像引用。它不包含应用 Maven 打包，也不要求放入业务 JAR。

历史流程使用两个运行选择变量。保留名称时，大小写也应一致；它们都是该流水线的自定义选择，不能自动改变 Dockerfile 或构建机环境。

| 变量 | 历史选择 | 当前接线含义 |
| --- | --- | --- |
| `buildType` | 默认 `eclipse-temurin`，可选 `eclipse-temurin`、`graalvm` | 选择基础镜像路线，并显式映射到实际 Dockerfile、JDK 基底或 GraalVM 发行包 |
| `jdkVersion` | 默认及可选值均为 `21` | 旧 Java 21 构建输入；当前 Wind 使用 JDK 25，需同时更新并验证实际 JDK 内容，不能只改标签中的数字 |

按以下顺序配置任务：

1. 选择基础镜像代码源和版本，确认本任务下载了该代码源。使用多个代码源时，明确工作目录，不能依赖界面上显示的仓库名称猜路径。
2. 准备所选 Dockerfile 的全部输入。采用[公共运行层示例](java-base-images.md#temurin-路线复用官方-jdk-层)时，context 包含 `Dockerfile.runtime` 和 `startup.sh`，并提供选定的 JDK 镜像、Arthas 版本和校验值；GraalVM 路线先按该指南准备 JDK 层。
3. 添加“镜像构建并推送”步骤，选择目标镜像仓库的服务连接，填写完整镜像地址、Dockerfile 路径、构建参数与目标平台。核对所选步骤实际采用的 context 和工作目录。
4. 推送成功后，保留镜像步骤生成的输出，记录完整地址、标签或摘要及源码版本，供应用镜像选择已经验收的基底。

旧流程曾先把 `jdk.sh`、`startup.sh`、`prestop.sh` 从 `java/` 复制到 `java/${buildType}/`，再使用 `java/${buildType}/Dockerfile`。这是当时的目录约定；当前基础镜像仓库使用 `java/21/temurin`、`java/21/graalvm`，而 `buildType=eclipse-temurin` 也不直接等于当前目录名。应按实际 context 组织文件，不能把旧复制命令照搬到新目录。旧配置中的 BuildKit `v0.11.6` 也只代表当时选择，当前以所选任务和构建器支持情况为准。

服务连接负责授权，镜像地址负责确定推送目标，两者都需要设置。不要将登录密码写入 Dockerfile 或普通构建参数。不同版本界面可能将登录与构建拆为“Docker Login”和“镜像构建并推送”两个步骤，按当前任务能力配置即可。[自定义镜像仓库构建与推送](https://help.aliyun.com/zh/yunxiao/user-guide/build-and-push-custom-image-repositories)

Flow 镜像任务指定 `contextPath` 时，`COPY` 以该目录为基准；未指定时，以 Dockerfile 所在目录为 context，不能直接套用 Docker CLI 当前工作目录的默认值。每个镜像任务的 Dockerfile 和 context 来自同一代码源，需要的脚本也应在这个 context 内。[镜像 context 规则](https://help.aliyun.com/zh/yunxiao/user-guide/issues-in-image-building)

GraalVM JDK 层与公共运行层若分在不同任务，先推送 JDK 层，再把已推送的完整引用作为后续 `JDK_IMAGE` 输入。本地同名标签不会自动出现在另一个构建器中；第一步失败时也不能让第二步继续使用旧基底。

## 流程二：从应用源码交付到集群

### 在同一任务内完成打包和镜像输入准备

主例把 Java 构建、context 准备和镜像构建放在同一个 Flow 任务的顺序步骤中。Flow 的同任务步骤共享工作空间；不同任务的工作空间独立，不能假定上一个任务的 `cp` 或本地目录仍然存在。[任务与工作空间](https://help.aliyun.com/zh/yunxiao/user-guide/pipelined-task-jobs)

应用应已按[可执行 JAR 接线](container-images.md#把启动模块打成可执行-jar)配置 `repackage`、`finalName` 和真实启动类。当前 Archetype 的原始启动模块并没有自动提供这项打包配置。下面在**生成应用的根目录**执行，假设应用已经准备 `image-context/Dockerfile`、`image-context/startup.sh`，且启动模块产物为 `bootstrap/target/bootstrap.jar`：

```bash
set -eu
mvn -version
mvn -B -Dmaven.test.skip=false -DskipTests=false -Dtest.ignore.failure=false verify
test -s bootstrap/target/bootstrap.jar
test -f image-context/Dockerfile
test -f image-context/startup.sh
cp bootstrap/target/bootstrap.jar image-context/bootstrap.jar
```

这些测试开关覆盖父 POM 中可能生效的跳过测试与忽略失败设置。命令使用 `verify`，以便执行已绑定的集成测试阶段；只运行 `package` 不能替代它。仍需查看实际测试报告，而不是只看任务为绿色。若改为 `-pl bootstrap -am` 局部构建，它不会自动执行独立测试模块，测试范围应另行安排。

构建步骤之后，检查 JAR 内的 `BOOT-INF`、manifest 和构件版本，再让镜像步骤读取同一 context。本仓旧 `k8s/docker/Dockerfile` 仍引用 Java 21 基底并继承启动脚本，不能与新的 JDK 25 应用示例混搭；选定哪套 Dockerfile，就准备它实际 `COPY` 的文件及基底条件。

### 推送镜像，并把完整引用交给部署

镜像构建步骤填写已授权的目标仓库、Dockerfile 路径 `image-context/Dockerfile`、`contextPath=image-context` 和基础镜像构建参数。标签可以关联本次提交，例如单代码源应用采用 `example-${CI_COMMIT_SHA}`；完整地址的形式是：

```text
registry.example.com/demo/example:example-${CI_COMMIT_SHA}
```

`CI_COMMIT_SHA` 是获取代码后的提交标识。多代码源时，应根据实际源选择带编号的变量，避免取错仓库的提交；同一提交若允许重复构建，还需区分构建输入和最终镜像摘要，不能仅靠相同源码标签认定内容相同。[Flow 内置变量](https://help.aliyun.com/zh/yunxiao/user-guide/environment-variables)

在 Kubernetes 发布步骤的变量区域，把 `IMAGE` 的来源选为**上游镜像构建步骤输出的完整镜像地址**。界面可能以步骤名和标签展示选项，需核对解析后的值确实带仓库与标签，或是完整 digest 引用。不要只传 `example-提交号`，也不要手填另一个本地短标签。镜像步骤的输出表示已推送产物，后续任务引用该产物身份，不需要重新拼一遍仓库地址。[镜像产物与引用](https://help.aliyun.com/zh/yunxiao/user-guide/step-product-artifacts)

采用 ACR 时，根据集群实际网络选择输出的公网或 VPC 地址；地址可解析不等于节点已获授权。当前仓库模板没有内置 `imagePullSecrets`，也不证明已经存在节点或 ServiceAccount 的拉取身份。若选择 `imagePullSecrets`，需在 Pod 所在命名空间准备对应 Secret，具体凭据由平台管理。[私有镜像拉取条件](https://kubernetes.io/docs/tasks/configure-pod-container/pull-image-private-registry/)

### 需要拆任务时，分别传文件和变量

| 要传递的内容 | 正确的交接方式 |
| --- | --- |
| 同一任务内的 JAR 和 context | 前一步写入共享工作空间，后一步读取明确路径 |
| 跨任务的 JAR 或完整 context | 上游使用“构建物上传”归档确定文件；下游引用该次产物，在自己的工作区下载、解包并核对路径，不能用缓存代替产物交接 |
| 镜像 | 直接引用上游镜像产物的完整地址；应用镜像和基础镜像分别使用各自输出 |
| 脚本计算出的普通变量 | 按构建环境使用 Flow 的变量注入及“设置变量”能力，不能仅在 Shell 中 `export` 后就期待另一任务收到 |
| 部署环境配置 | 在部署任务中明确赋值或引用受控配置，再渲染到 YAML；流水线变量不会自动进入容器 |

例如采用“指定容器环境”或“默认 VM 环境”，脚本向 `$FLOW_ENV` 追加 `名称=值`，供后续步骤读取；跨任务还需用“设置变量”提升为流水线级变量。历史“默认环境”使用 `.env` 和 `USER_` 前缀，两种写法不能混用。写入后在后续步骤核对，当前 Shell 不会因此自动获得一个新变量。[环境变量传递](https://help.aliyun.com/zh/yunxiao/user-guide/environment-variables)

拆分构建任务时，还要把下游重新下载的源码固定到同一提交，避免 Dockerfile、脚本或部署模板来自另一个分支状态。构建失败应中止依赖它的任务，不能用残留 JAR 或旧同名镜像继续发布。

## 配置 Kubernetes 发布任务

选择目标集群服务连接，并将 YAML 路径指向应用仓库中的 `k8s` 目录。常用文件名是 `app.yaml`、`service.yaml`；有入口需求时由应用另行提供 `ingress.yaml`。当前仓库只提供 Deployment 和 ClusterIP Service，不包含 Ingress，也不会自动生成公网入口。

本例不启用 Replace 模式，不跳过 TLS 校验或模板校验。需要其他发布策略时，先确认其更新语义；不能因为某一步失败就默认绕过连接或模板检查。YAML 中的 `${...}` 由 Flow 发布步骤的变量机制渲染，不是 Kubernetes 自动执行 Shell 替换。[Kubernetes 发布配置](https://help.aliyun.com/zh/yunxiao/user-guide/kubernetes-kubectl-released-1)

按当前 [Deployment](../../k8s/app.yaml) 和 [Service](../../k8s/service.yaml) 填写下列输入。两份模板使用相同应用名和环境值，保持 Deployment selector、Pod labels 与 Service selector 一致。

| 模板变量 | 示例或来源 | 实际用途 |
| --- | --- | --- |
| `SPRING_APPLICATION_NAME` | `example` | 资源名、选择器及容器中的应用名 |
| `SPRING_PROFILE_ACTIVE` | `dev` | 自定义单数模板键，渲染为环境标签、容器的 `SPRING_PROFILES_ACTIVE`，并追加 JVM `-Dspring.profiles.active` |
| `K8S_NAMESPACE` | `demo-dev` | Kubernetes 命名空间，与 Nacos namespace、镜像仓库命名空间分别配置 |
| `IMAGE` | 上游镜像步骤输出 | 已推送的完整应用镜像引用，不是基础镜像参数 |
| `REPLICAS` | 按部署容量填写整数 | 当前模板的副本数 |
| `JAVA_OPTS` | 按应用容量选择的一行 JVM 参数 | 经容器环境交给启动脚本，在 `-jar` 前使用 |
| `SPRING_CLOUD_OPTS` | 配置中心等启动参数的受控值 | 例如 `-Dspring.cloud.nacos.config.server-addr=...` 与 namespace、鉴权参数；模板还会追加 profile |
| `REQUEST_CPU`、`REQUEST_MEMORY` | 按调度需求填写 | Pod 的资源请求量 |
| `LIMIT_CPU`、`LIMIT_MEMORY` | 按运行容量填写 | 容器资源上限，与堆大小分别设置 |
| `TIME_ZONE` | 例如 `Asia/Shanghai` | 渲染为容器 `TZ`，由启动脚本消费 |

应用名含下划线时，先按 [Kubernetes 命名示例](kubernetes.md#先把模板接成同一个应用)修改应用仓库中的两份模板。以 `demo_app` 为例，保留容器的 `SPRING_APPLICATION_NAME=demo_app` 和 Nacos 业务配置 `APP / demo_app.properties`，另用 `demo-app` 作为资源名前缀和 `application` 标签值。当前模板共用一个变量，只在 Flow 中新增变量不会自动完成映射。

旧配置示例曾使用 CPU 请求 `0.2`、内存请求 `1Gi`，CPU 上限 `1`、内存上限 `2Gi`。这些只是当时的输入，不是所有应用的容量基线。固定堆、百分比堆、G1 参数以及历史区间见[内存配置说明](container-images.md#固定堆与按内存比例设置堆)，不要把旧 Java 8 CMS 参数直接交给 JDK 25。

`POD_NAME`、`POD_IP` 由当前模板的 Downward API 在运行时取得，不需要从流水线猜值。`EXPOSE_PORT` 只属于旧 Dockerfile 的构建参数，不会修改 `server.port`、Service 或探针端口。当前部署模板也没有注入 `SPRING_APPLICATION_OPTS`；仅在云效新增同名变量，不会把它自动送入容器。

历史部署样例使用 `appName` 标签、固定一个副本，并且只有就绪与存活探针。当前模板使用 `application` 标签、`REPLICAS` 变量，并包含启动探针和停机 hook。新建部署按当前模板保持选择器一致；已有 Deployment 的 `spec.selector` 不能直接改名，应沿用现有对象的选择关系，确需迁移时按部署变更处理，不能直接换模板后发布。管理端口固定为示例中的 8899，业务端口为 8080，Service 为 80 → 8080；完整端口、健康与停机条件按[Kubernetes 指南](kubernetes.md)核对。

为便于辨认旧部署，历史两组探针参数保留如下。它们不代表当前模板默认值，也不应与当前启动探针参数直接拼接。

| 历史探针 | 路径（端口 8899） | 首次延迟 | 周期 | 超时 | 成功阈值 | 失败阈值 |
| --- | --- | --- | --- | --- | --- | --- |
| readiness | `/actuator/health/readiness` | 30 秒 | 3 秒 | 1 秒 | 1 | 10 |
| liveness | `/actuator/health/liveness` | 30 秒 | 5 秒 | 1 秒 | 1 | 5 |

## 每个成功状态分别确认什么

| 流水线结果 | 还应核对的证据 |
| --- | --- |
| Java 构建成功 | 实际测试报告、选定源码与依赖、可执行 JAR 的身份；不能只看退出状态 |
| 镜像构建并推送成功 | 输出的仓库、标签或摘要与本次产物一致，构建器推送日志没有失败 |
| YAML 渲染完成 | 占位符已替换、数值和引号正确、命名空间与选择器一致、IMAGE 是所选完整引用 |
| 发布任务提交成功 | 集群已接受目标资源，Pod 没有镜像拉取或调度错误 |
| 新 Pod Ready | 实际镜像、管理探针和业务请求均符合预期；旧实例退出过程也已核对 |

当前模板使用 `IfNotPresent`。重复推送同一个标签，不一定改变 Pod 模板，也不能保证节点重新拉取；一次发布应关联明确镜像身份，环境晋级时复用已验证的产物。出现失败时，从对应环节的日志继续检查，不把推送成功、资源提交成功和业务可用当成同一结果。

[返回 Wiki](../README.md)
