# 维护 Java 基础镜像

基础镜像维护者负责提供可复用的 JDK、操作系统资源、运行身份和工具；应用构建再加入可执行 JAR，运行时接入环境配置。本文说明怎样准备 Temurin 或 GraalVM 的 JVM 运行镜像。应用打包、JVM 参数和启动脚本见[构建与运行应用镜像](container-images.md)，滚动发布与终止流程见[Kubernetes 指南](kubernetes.md)。

当前 Wind 库要求 JDK 25。[基础镜像仓库 wind-k8s-imags](https://github.com/fengwuxp/wind-k8s-imags)的现有实现仍以 Java 21 为主，下面保留它们的构建思路和迁移条件；旧标签与旧脚本不等于已经验收的 JDK 25 基础镜像。

## 先选 JDK、系统和架构

| 路线 | 适用条件 | 构建顺序 |
| --- | --- | --- |
| Temurin 官方 JDK 镜像 | 采用供应商维护的 JDK 安装与系统集成，应用依赖能在所选系统上运行 | 官方 JDK 层 → 本文公共运行层 → 应用镜像 |
| GraalVM 官方 JVM 镜像 | 需要 GraalVM JVM，能够采用其提供的操作系统与软件包体系 | 选择 `jdk-community` 镜像，再按该系统准备运行资源 |
| Ubuntu 上安装 GraalVM 发行包 | 已确定使用 GraalVM，又有明确的 Ubuntu 运行要求，愿意维护发行包及系统集成 | Ubuntu＋GraalVM JDK 层 → 本文公共运行层 → 应用镜像 |

GraalVM 的 `jdk-community` 与 `native-image-community` 用途不同。这里仍用 `java -jar` 运行应用，没有进行 Native Image 编译，也不能从镜像名称中的 `slim` 推断它经过 jlink 裁剪。官方 GraalVM 镜像提供 x64、AArch64 等选择，Oracle Linux slim 路线使用 `microdnf`；不能直接把本文 Ubuntu 的 apt 命令搬进去。选择 Ubuntu 可以源于团队维护经验，并不表示 Oracle Linux 不兼容。[GraalVM 镜像说明](https://www.graalvm.org/latest/getting-started/container-images/)

先确定运行节点的 `linux/amd64` 或 `linux/arm64`，再选择对应镜像和发行包。原生库、字体处理和诊断工具也需匹配该架构。Temurin 官方目录包含 `eclipse-temurin:25-jdk-noble`；此标签可作 Ubuntu 24.04 路线的起点，交付时再记录实际版本、平台和镜像摘要。[官方镜像定义](https://raw.githubusercontent.com/docker-library/official-images/master/library/eclipse-temurin)

## 备齐构建输入

建立自己的 `java-base/` 构建目录，至少包含公共运行层的 `Dockerfile.runtime` 和 `startup.sh`。启动脚本可以采用[应用指南中的 JDK 25 示例](container-images.md#启动参数与环境)。若部署使用停机脚本，再准备已与实际终止流程对齐的脚本；不要仅因旧镜像曾包含它就原样复制。

两条路线共用下面的运行约定：

| 资源 | 作用与维护要求 |
| --- | --- |
| `JAVA_HOME`、PATH | 指向实际安装的 JDK；用镜像 ENV 明确提供，不依赖登录 Shell |
| UID/GID | 本文示例显式选择 `1001:1001`；已有平台使用其他值时，连同应用镜像和卷权限一起调整 |
| `/home/admin/run` | 工作目录和启动脚本；应用镜像再放入 `bootstrap.jar` |
| `/home/admin/nas` | 示例启动脚本写 GC 日志、heap dump 的位置，运行用户必须可写 |
| `/home/admin/logs` | 预留应用日志目录；日志真正写到哪里仍由应用配置决定 |
| `/opt/arthas` | 仅在需要随镜像提供诊断工具时保留，并核对它与目标 JDK 的兼容性 |
| `/tmp` 或显式临时目录 | JVM、诊断和可选证书处理可能使用；只读根文件系统部署需要另外准备可写位置 |

时区文件、操作系统 locale、JVM 字符编码各有作用。设置 `LANG=en_US.UTF-8` 只选择 locale，不会生成它；设置 `TZ=Asia/Shanghai` 也需要系统存在对应时区数据。处理图片或文档时，还需安装实际字体和字体相关本地库。

## Temurin 路线：复用官方 JDK 层

下面是 `Dockerfile.runtime`。它以 Ubuntu 系 JDK 镜像为输入，前一阶段只准备 Arthas，最终阶段安装运行资源、创建明确身份并复制必要文件。`JDK_IMAGE` 默认使用前述 Temurin 标签；采用后文的自建 Ubuntu GraalVM JDK 层时，只需把它替换为已构建并核对的镜像引用。

本例选择随镜像提供 Arthas，因此必须传入团队已选定版本及可信来源的 SHA-256。现有仓库使用过 `4.0.5`，这里不把它作为 JDK 25 的默认推荐。不需要 Arthas 时，删除 `tools` 阶段及对应的 `COPY --from=tools`，不用给一个无用途的版本占位。

```dockerfile
ARG JDK_IMAGE=eclipse-temurin:25-jdk-noble
FROM ${JDK_IMAGE} AS tools
USER root
ARG ARTHAS_VERSION
ARG ARTHAS_SHA256
RUN set -eu; \
    test -n "$ARTHAS_VERSION"; test -n "$ARTHAS_SHA256"; \
    apt-get update; \
    apt-get install -y --no-install-recommends ca-certificates curl unzip; \
    curl -fSL "https://github.com/alibaba/arthas/releases/download/arthas-all-${ARTHAS_VERSION}/arthas-bin.zip" \
      -o /tmp/arthas-bin.zip; \
    printf '%s  %s\n' "$ARTHAS_SHA256" /tmp/arthas-bin.zip | sha256sum -c -; \
    mkdir -p /opt/arthas; \
    unzip -q /tmp/arthas-bin.zip -d /opt/arthas

FROM ${JDK_IMAGE}
USER root
ENV TZ=Asia/Shanghai LANG=en_US.UTF-8 LANGUAGE=en_US:en LC_ALL=en_US.UTF-8
RUN set -eu; \
    apt-get update; \
    DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
      fontconfig fonts-dejavu-core locales tzdata; \
    sed -i 's/^# *en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen; \
    locale-gen en_US.UTF-8; \
    ln -snf "/usr/share/zoneinfo/$TZ" /etc/localtime; \
    printf '%s\n' "$TZ" > /etc/timezone; \
    groupadd --gid 1001 admin; \
    useradd --uid 1001 --gid 1001 --create-home --shell /bin/bash admin; \
    mkdir -p /home/admin/run /home/admin/nas /home/admin/logs; \
    chown root:root /home/admin /home/admin/run; \
    chmod 0755 /home/admin /home/admin/run; \
    chown admin:admin /home/admin/nas /home/admin/logs; \
    rm -rf /var/lib/apt/lists/*
COPY --from=tools /opt/arthas/ /opt/arthas/
COPY --chmod=0755 startup.sh /home/admin/run/startup.sh
USER 1001:1001
WORKDIR /home/admin/run
```

这里假定基底尚无冲突的 `admin` 名称或 UID/GID 1001；冲突时按实际基底调整，不能忽略创建失败。JDK、工具和脚本由 root 拥有，只把需要写入的日志目录交给应用用户，不对整个 `/opt` 做递归 chown。需要停机 hook 时，在自己的最终阶段增加对应脚本的 `COPY --chmod=0755`，并与 Deployment 中的路径保持一致。

此文件未覆盖基础镜像的 ENTRYPOINT；最终继承什么入口，要核对所选 JDK 镜像。应用层仍负责选择启动命令。下面的构建命令在 `java-base/` 执行，变量填写已选定的真实值；它们不是要求在运行容器中下载工具：

```bash
docker build --platform "${BASE_PLATFORM:?例如 linux/amd64 或 linux/arm64}" \
  -f Dockerfile.runtime \
  --build-arg "ARTHAS_VERSION=${ARTHAS_VERSION:?请设置已核对的版本}" \
  --build-arg "ARTHAS_SHA256=${ARTHAS_SHA256:?请设置可信校验值}" \
  -t wind-java:25-jdk-candidate .
```

`COPY` 从最后的 `.` 所代表的 context 读取文件。若检查基础镜像仓库的旧实现，三份脚本实际位于 `java/21/`，正确的上下文关系是 `-f java/21/temurin/Dockerfile java/21/`，GraalVM wrapper 同理。仅把 `java/21/temurin/` 当 context，无法读取上一级脚本；旧 README 的 `java-21` 路径也与现目录不同。[构建 context](https://docs.docker.com/build/concepts/context/)

## GraalVM 路线：先准备 Ubuntu JDK 层

现有仓库分两步：`jdk/graalvm/21/ubuntu/jammy/Dockerfile` 先制作 Ubuntu 22.04 上的 GraalVM JDK，再由 `java/21/graalvm/Dockerfile` 增加工具、用户和目录。历史版本为 `21.0.2`、构建后缀 `+13.1`；当前应用要求 JDK 25，需重新选择发行包，不能仅修改镜像名称。

从官方发行记录选择目标版本的 Linux 压缩包及其可信校验值，确认该发行包支持所选 Ubuntu 系统。旧的下载规则是：

```text
https://github.com/graalvm/graalvm-ce-builds/releases/download/jdk-{版本}/graalvm-community-jdk-{版本}_{架构}_bin.tar.gz
linux/amd64 → linux-x64
linux/arm64 → linux-aarch64
```

这是历史资产命名规则，选择新版本时以该版本实际发布的资产为准，不盲目拼接 URL。下面的 `Dockerfile.graal-jdk` 接收已核对的 URL 和摘要；假定压缩包内有单一顶层 JDK 目录，解包后可得到 `bin/java`、`bin/javac`、`release` 等文件。它将 JDK 放到稳定路径 `/opt/graalvm`，避免依赖压缩包顶层目录名中的构建后缀。

```dockerfile
ARG UBUNTU_IMAGE=ubuntu:24.04
FROM ${UBUNTU_IMAGE} AS jdk
ARG TARGETARCH
ARG GRAALVM_URL
ARG GRAALVM_SHA256
RUN set -eu; \
    case "$TARGETARCH" in \
      amd64) jdk_arch=x86_64 ;; \
      arm64) jdk_arch=aarch64 ;; \
      *) echo "不支持的目标架构：$TARGETARCH" >&2; exit 1 ;; \
    esac; \
    test -n "$GRAALVM_URL"; test -n "$GRAALVM_SHA256"; \
    apt-get update; \
    apt-get install -y --no-install-recommends ca-certificates curl tar; \
    curl -fSL "$GRAALVM_URL" -o /tmp/graalvm.tar.gz; \
    printf '%s  %s\n' "$GRAALVM_SHA256" /tmp/graalvm.tar.gz | sha256sum -c -; \
    mkdir -p /opt/graalvm; \
    tar -xzf /tmp/graalvm.tar.gz --strip-components=1 --no-same-owner -C /opt/graalvm; \
    grep -qx "OS_ARCH=\"$jdk_arch\"" /opt/graalvm/release; \
    test -x /opt/graalvm/bin/java; test -x /opt/graalvm/bin/javac

FROM ${UBUNTU_IMAGE}
ENV JAVA_HOME=/opt/graalvm
ENV PATH=/opt/graalvm/bin:$PATH
RUN apt-get update && \
    apt-get install -y --no-install-recommends ca-certificates libstdc++6 zlib1g && \
    rm -rf /var/lib/apt/lists/*
COPY --from=jdk /opt/graalvm/ /opt/graalvm/
RUN java -version && javac -version
```

这只是 Ubuntu JDK 层，尚未创建应用用户或日志目录。所选发行包若还需要其他运行库，应按其要求补齐；后续公共运行层会提供字体、locale 和时区。`TARGETARCH` 来自构建目标，在使用它的阶段显式声明；两种 CPU 架构应分别使用各自的发行包和校验值，不能把 amd64 文件用作多架构通用输入。

先构建 JDK 层，再复用前面的 `Dockerfile.runtime`：

```bash
docker build --platform "${BASE_PLATFORM:?请设置目标平台}" \
  -f Dockerfile.graal-jdk \
  --build-arg "GRAALVM_URL=${GRAALVM_URL:?请设置目标发行包 URL}" \
  --build-arg "GRAALVM_SHA256=${GRAALVM_SHA256:?请设置可信校验值}" \
  -t wind-graalvm:25-jdk-candidate . &&
docker build --platform "$BASE_PLATFORM" \
  -f Dockerfile.runtime \
  --build-arg JDK_IMAGE=wind-graalvm:25-jdk-candidate \
  --build-arg "ARTHAS_VERSION=${ARTHAS_VERSION:?请设置已核对的版本}" \
  --build-arg "ARTHAS_SHA256=${ARTHAS_SHA256:?请设置可信校验值}" \
  -t wind-java:25-graalvm-candidate .
```

两次构建需使用能够访问同一中间镜像的构建器；使用远程或多平台构建器时，明确中间镜像如何导入或通过仓库提供。跨架构构建还需要对应的执行环境或仿真能力，本文的静态示例不证明构建器已具备它。

### 迁移旧 Dockerfile 时保留哪些含义

| 旧实现或配置 | 当前应怎样理解 |
| --- | --- |
| GraalVM 三阶段：安装 JDK、下载 Arthas、最终运行层 | 仍可采用。本文拆成独立 JDK 层与共用运行层，避免复制两套用户和工具配置 |
| `GRAALVM_VERSION=21.0.2`、`GRAALVM_BUILD=+13.1` | 旧发行包解压名为 `graalvm-community-openjdk-21.0.2+13.1`；新的版本和目录名需重新核对 |
| `/usr/java/default`、`/usr/java/latest` 链接，以及 priority 20000 的 `update-alternatives` | 仅复制 `/opt` 中的 JDK 不会把这些链接和 alternatives 数据带到最终阶段。本文用 JAVA_HOME/PATH；确有消费者依赖旧位置时，在最终阶段另行建立 |
| 安装 `gnupg` | 工具存在不表示已经校验下载；当前仓库的 GraalVM 下载段没有签名或摘要验证，本文示例显式检查所提供的 SHA-256 |
| 只设置 `LANG`、`LC_ALL` | 旧三阶段示例未生成 locale；当前仓库的 Ubuntu JDK 源码已有 `locale-gen`。本文在共用运行层显式生成 |
| `jdk.sh` | 当前 `java/21/jdk.sh` 固定 `/opt/java/openjdk` 和 `jdk-21.0.7+6`，不适用于 `/opt/graalvm`。直接 exec 不加载它，登录 Shell 若 source 却会覆盖正确环境；本文不复制这份过期文件 |
| `useradd -u 1001`、`USER admin` | 只固定 UID，不能推断数字 GID。本文显式建立 `1001:1001`；已有镜像应核对实际用户组 |
| 清理命令后的 `\|\| true` | 可能掩盖前面下载或解压失败。构建失败应保留，不把整条准备链的错误当作可以忽略的清理结果 |
| `apt-get purge -y` 却没有包名 | 不能用来证明工具已移除；需要说明要移除哪些实际包，并核对最终结果 |

## 证书、入口和运行权限要接在一起

系统 CA 信任库与 Java truststore 是两套资源。安装 `ca-certificates` 不保证新加的系统证书已经进入应用所用的 Java truststore。Temurin 当前 Ubuntu 入口脚本支持按 `USE_SYSTEM_CA_CERTS` 启用同步；仓库的 GraalVM 基底也复制了一个同职责的 `/__cacert_entrypoint.sh`。本文自建 GraalVM JDK 示例没有自动带入该脚本，若需要相同能力，应另行选择、保留来源并审阅对应脚本及依赖。

这些入口会处理系统 CA 和 `/certificates/*.crt`；JDK truststore 不可写时，可能复制到临时位置并通过 `JAVA_TOOL_OPTIONS` 指定新路径。因此临时目录仍需可写。以非 root 运行时，脚本不能据此更新系统信任库；Java 客户端与其他系统客户端的信任结果可能不同。实际行为以选定镜像版本的入口源码为准。[Temurin 证书入口](https://raw.githubusercontent.com/adoptium/containers/main/25/jdk/ubuntu/noble/entrypoint.sh)

应用 Dockerfile 重新声明 ENTRYPOINT 会覆盖基础镜像入口，不会自动先执行证书初始化。对于**已经确认包含该脚本且准备好证书依赖**的镜像，可把应用入口改成下面的串联形式；其他镜像应选择构建期导入或应用明确指定 truststore 等实际方案。

```dockerfile
ENTRYPOINT ["/__cacert_entrypoint.sh", "/bin/bash", "/home/admin/run/startup.sh"]
```

证书脚本最终要 `exec` 后续命令，启动脚本再 `exec java`，使信号传递保持完整。仅配置 `USE_SYSTEM_CA_CERTS`，却覆盖掉入口，不会触发同步。[Docker ENTRYPOINT 规则](https://docs.docker.com/reference/dockerfile/#entrypoint)

运行权限也要核对最终结果。现有旧 wrapper 将整个 `/opt` 归给 `admin`，其中包括 JDK 和工具；“非 root 用户”不表示这些文件不可修改。本文公共运行层只授予日志目录写权限；后续应用层的 `COPY --chown` 会重新决定脚本、JAR 等文件的所有者，挂载也会改变目录的实际权限，因此仍需检查最终镜像和运行卷。Kubernetes 的 `runAsUser`、`runAsGroup`、只读根文件系统和卷挂载需在部署中显式设置，当前 Middleware Deployment 不能被视作已经完成这些隔离。镜像使用名称形式 `USER admin` 时，仅加 `runAsNonRoot` 也可能不足以让平台验证 UID，应明确实际数字身份。

## 裁剪工具与控制网络分别处理

多阶段构建能把下载用的 `curl`、`unzip` 留在准备阶段，最终只复制 JDK 或工具文件。但最终阶段所继承的基底可能原本就有 `curl`、`wget` 等命令；不安装它们与确认它们不存在是两回事。旧 Temurin 示例最终还安装了 `unzip`，当前仓库的 wrapper 则显式移除 `curl`、`wget`、`unzip`，迁移时应核对所选版本，而不是把“多阶段”当作裁剪结果。

保留应用和诊断真正需要的工具，删除无消费者的下载工具；同一运行层不要为了下载 Arthas 而长期保留完整下载工具链。裁剪前检查停机脚本、证书入口和故障排查是否依赖相关命令。例如旧的 HTTP shutdown 脚本需要 curl，删除后要同步选择可用的终止方式。完整 JDK 加 Arthas 也不能称为只有 JRE 的最小镜像。

删除命令不等于禁止联网，Java HTTP 客户端仍能发起网络请求。出入站控制要在真实流量经过的位置实施，并保留应用需要的配置中心或外部接口访问；构建器、节点访问镜像仓库属于各自的出口需求。阿里云部署可使用互联网边界防火墙保护实际出口对应的 ECS 公网 IP、NAT EIP 等受支持资产：先确认资产已开启保护，再配置访问控制并查看流量日志。该产品默认访问控制为放行，仅开通服务不等于限制出站，也不能直接推断所有 Pod 已隔离。其他环境使用已有平台的出口控制机制即可。[阿里云适用范围与保护条件](https://help.aliyun.com/zh/cloud-firewall/cloudfirewall/internet-firewall)

## 交给应用使用前核对结果

维护者需要在目标平台完成构建和实际运行检查，再把镜像引用交给应用。至少核对下面几类结果，失败时回到相应层定位：

| 检查 | 能确认的内容 |
| --- | --- |
| `java -version`、`javac -version`、`$JAVA_HOME/release` | 所选发行版、JDK 版本及架构；路径没有被旧 profile 覆盖 |
| `id`、工作目录、文件所有权 | 实际 UID/GID，以及日志、dump、临时目录能否写入 |
| `locale -a`、时区与实际字体处理 | 操作系统资源已准备，包含中文文件名或文档处理的实际用例可工作 |
| 最终 ENTRYPOINT/CMD 与一次应用启动 | 入口是否按预期串联、参数与信号能否传递；不能只看 Dockerfile 的最后一行 |
| Java 客户端访问预期的受信 TLS 服务 | 应用实际使用的 truststore 与证书链生效，而不是仅看到证书文件存在 |
| 最终工具清单与出口日志 | 裁剪没有破坏所需流程，网络规则覆盖真实出口 |

完成这些检查后，固定交付镜像的摘要、平台和输入版本，再由应用按[应用镜像指南](container-images.md)打包及验收。静态检查不能代替目标平台上的包安装、证书同步、跨架构运行和网络规则验证。

[返回 Wiki](../README.md)
