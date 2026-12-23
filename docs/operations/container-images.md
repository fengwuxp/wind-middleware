# 构建与运行应用镜像

应用镜像需要包含可执行的 Spring Boot JAR，并使用能够运行它的 JDK、启动脚本和文件目录。构建成功只说明镜像层生成成功；应用能否启动，还取决于运行时配置、外部依赖和资源限制。

当前 Wind 分支使用 Spring Boot 4.1、JDK 25。仓库 [Dockerfile](../../k8s/docker/Dockerfile)仍引用 `wind-java:21-jdk`，相邻 `wind-k8s-imags` 仓库的 Java 镜像源码也主要对应 Java 8 和 21。这些模板保留了目录与启动约定，使用本分支构件前必须选择并验证 JDK 25 运行镜像，不能直接沿用旧标签。

[打包 JAR](#把启动模块打成可执行-jar) · [构建上下文](#准备一个明确的构建上下文) · [启动参数](#启动参数与环境) · [构建与试运行](#构建和试运行) · [内存与日志](#内存gc-和日志) · [验证镜像](#核对构建与运行结果)

## 把启动模块打成可执行 JAR

普通 Maven JAR 不会自动携带 Spring Boot 启动器和全部运行依赖。启动模块需要执行 `spring-boot-maven-plugin` 的 `repackage`，得到能够用 `java -jar` 启动的产物。业务库模块继续生成普通 JAR，不在每个模块重复打包可执行应用。

当前 [Archetype 启动模块](../../wind-archetype/bootstrap/pom.xml)没有绑定这项执行；其父级继承的是 `spring-boot-dependencies`，也不能据此假定已有 `spring-boot-starter-parent` 的插件执行。生成应用后，在自己的 `bootstrap/pom.xml` 中合并以下配置，并将启动类改为应用的实际全名：

```xml
<build>
    <finalName>bootstrap</finalName>
    <plugins>
        <plugin>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-maven-plugin</artifactId>
            <version>4.1.3</version>
            <configuration>
                <mainClass>com.example.demo.bootstrap.AppApplication</mainClass>
            </configuration>
            <executions>
                <execution>
                    <goals>
                        <goal>repackage</goal>
                    </goals>
                </execution>
            </executions>
        </plugin>
    </plugins>
</build>
```

示例插件版本与当前 Wind 的 Spring Boot 4.1.3 基线一致；已有应用以自己的 Spring Boot 依赖管理为准，选择对应插件版本。

`finalName` 放在 Maven 的 `build` 下，指定产物名为 `bootstrap.jar`。`repackage` 默认绑定 `package` 阶段，并由插件重写 manifest 的 `Main-Class`、`Start-Class`；未指定 classifier 时，重新打包的 JAR 替换主产物，普通归档通常保留为 `.original`，后者不能当作本例运行产物。[Boot 4.1 打包说明](https://docs.spring.io/spring-boot/4.1/maven-plugin/packaging.html)

Archetype 自身仍声明 Java 21 的业务源码编译级别。使用当前 Wind 库时，将生成工程中的 Java 编译配置与 JDK 25 对齐，并用 `mvn -version`、effective POM 核对实际工具链。把业务源码编译为 21 并不会降低它所依赖的 Wind 库的运行要求。

完成项目规定的测试后，在生成应用的根目录打包。以下步骤使用同一个 Bash 终端。先用 `clean package` 重新生成 JAR，只有打包、列出内容和读取清单都成功后，才将路径保存在 `app_jar` 中。

```bash
unset app_jar app_image
(
  [[ -f pom.xml && -f bootstrap/pom.xml ]] &&
  mvn -version &&
  mvn -B -pl bootstrap -am \
    -Dmaven.test.skip=false -DskipTests=false -Dtest.ignore.failure=false clean package &&
  jar tf bootstrap/target/bootstrap.jar &&
  unzip -p bootstrap/target/bootstrap.jar META-INF/MANIFEST.MF
) && app_jar="$PWD/bootstrap/target/bootstrap.jar"
```

命令显式覆盖父 POM 默认的跳过测试和忽略测试失败设置；`-pl bootstrap -am` 只选择启动模块及其依赖，独立测试模块仍按项目要求执行。检查 `BOOT-INF/classes/`、`BOOT-INF/lib/` 和 manifest 中的启动器、`Start-Class` 是否对应应用。不要仅以文件名判断它已经完成 repackage。`-U` 可要求 Maven 检查更新的 SNAPSHOT 和缺失的 release；只在需要更新依赖时使用，不把跳过测试作为默认打包步骤。

## 基础镜像与应用镜像

基础镜像负责稳定运行环境，应用镜像负责本次应用产物。两层镜像的职责划分不等于 Spring Boot JAR 内部的 layers；下面仍然整体复制一个可执行 JAR，没有进行依赖层提取。

| 基础镜像负责 | 应用镜像负责 |
| --- | --- |
| JDK 版本、CPU 架构和操作系统运行库 | 本次构建的 `bootstrap.jar` |
| 运行用户、工作目录、可写日志目录 | 应用名、入口脚本及需要开放的端口声明 |
| 时区、字体等应用确实需要的资源 | 与本次发布对应的镜像标签或摘要 |
| 按需提供诊断工具和统一脚本 | 运行时接收环境配置，不把各环境凭据固化进镜像 |

需要自行维护基底时，按[Java 基础镜像指南](java-base-images.md)选择 Temurin 或 GraalVM 路线，准备 JDK、工具、用户、目录及证书。以下应用示例要求这些运行条件已经具备；不把基础镜像标签当作验收结果。

### 准备一个明确的构建上下文

下面展示应用层的最小接线。先选择一个**已经验证的 JDK 25 Linux 基础镜像**：具备 Bash、可用的 Java 命令、UID/GID 1001 的运行权限，以及该用户可写的 `/home/admin/nas`。需要 `Asia/Shanghai` 等命名时区或字体时，基础镜像也应提供相应资源。基础镜像地址通过构建参数传入，不假定本机已经存在 `wind-java:25-jdk`。

在应用工程的 `image-context/` 下保存以下 `Dockerfile` 和下一节的 `startup.sh`。构建时再把这两个文件和刚检查过的 `bootstrap.jar` 复制到本次专用的临时目录。

```dockerfile
ARG JAVA_BASE_IMAGE
FROM ${JAVA_BASE_IMAGE}

ARG SPRING_APPLICATION_NAME=example
WORKDIR /home/admin/run
COPY --chown=1001:1001 bootstrap.jar startup.sh ./
ENV SPRING_APPLICATION_NAME=${SPRING_APPLICATION_NAME} \
    TZ=Asia/Shanghai
USER 1001:1001
EXPOSE 8080
ENTRYPOINT ["/bin/bash", "/home/admin/run/startup.sh"]
```

`COPY` 的源路径相对于构建 context，不是相对于 `Dockerfile` 的位置。即使通过 `docker build -f ...` 选择了其他目录中的 Dockerfile，也不能借 `../` 读取 context 外的脚本。相邻历史模板中的脚本复制路径需要先整理到实际 context；本例将三份输入放在同一目录，避免依赖隐含路径。

本例用 Bash 直接执行脚本，因此不依赖脚本的可执行位；如果入口直接填写脚本路径，构建时还需设置执行权限。这个 ENTRYPOINT 会覆盖基础镜像原入口，依赖运行时证书初始化的应用需按[证书入口接线](java-base-images.md#证书入口和运行权限要接在一起)另行串联。`EXPOSE 8080` 是镜像端口声明，不会改变 `server.port`，也不会将端口发布到宿主机。

## 启动参数与环境

将以下内容保存为 `image-context/startup.sh`。它选择 Java 命令、核对日志目录，再用 `exec` 把容器入口进程替换为 JVM，使终止信号能够到达 Java 进程。

```bash
#!/usr/bin/env bash
set -euo pipefail

if [[ -n "${JAVA_HOME:-}" ]]; then
  java_cmd="${JAVA_HOME}/bin/java"
else
  java_cmd="$(command -v java)"
fi
[[ -x "$java_cmd" ]] || { echo 'Java 不可执行' >&2; exit 1; }

log_dir="${JVM_LOG_DIR:-/home/admin/nas}"
[[ -d "$log_dir" && -w "$log_dir" ]] || {
  echo "日志目录不可写：$log_dir" >&2
  exit 1
}
instance="${POD_NAME:-standalone}"
read -r -a java_opts <<< "${JAVA_OPTS:-}"
read -r -a cloud_opts <<< "${SPRING_CLOUD_OPTS:-}"
read -r -a app_opts <<< "${SPRING_APPLICATION_OPTS:-}"

exec "$java_cmd" "${java_opts[@]}" \
  "-Dpod.name=${instance}" \
  "-Xlog:gc*,safepoint:file=${log_dir}/gc-${instance}.log:time,uptime,level,tags:filecount=5,filesize=20M" \
  -XX:+HeapDumpOnOutOfMemoryError \
  "-XX:HeapDumpPath=${log_dir}/dump-${instance}.hprof" \
  "${cloud_opts[@]}" "${app_opts[@]}" \
  -Dfile.encoding=UTF-8 \
  "-Duser.timezone=${TZ:-Asia/Shanghai}" \
  -jar /home/admin/run/bootstrap.jar "$@"
```

三个 `*_OPTS` 是启动脚本约定的环境变量，不是 JVM 自动读取的标准变量。每项使用单行、按空白分隔，本例的 `read -a` 只读取第一行；适合 `-Xmx512m`、`-Dspring.profiles.active=dev` 等单个参数中没有空格的值。变量中的引号不会再被当作 Shell 语法解析，`$(date ...)` 也不会二次执行。需要含空格的 JVM 参数时，在脚本中用独立、加引号的参数传递，不通过拼接命令或 `eval` 处理。

| 输入 | 放置位置与用途 |
| --- | --- |
| `JAVA_OPTS` | `-jar` 前，例如堆大小、GC 和 JVM 诊断参数 |
| `SPRING_CLOUD_OPTS` | `-jar` 前，通常是 Nacos 等启动期配置的 `-Dkey=value` |
| `SPRING_APPLICATION_OPTS` | 仍在 `-jar` 前，只能按 JVM 参数规则填写；名称不表示可以放 `--spring.*` |
| 容器入口的尾部参数 | `-jar bootstrap.jar` 后，由 `"$@"` 保留每个参数，适合 `--server.port=8080` 等 Spring Boot 参数 |
| `TZ`、`POD_NAME`、`JVM_LOG_DIR` | 分别选择时区、日志实例标识和 GC／dump 目录 |

例如 Nacos 地址、命名空间通过 `-Dspring.cloud.nacos.config.server-addr=...`、`-Dspring.cloud.nacos.config.namespace=...` 提前提供；启用鉴权时还需对应 username/password。实际值和凭据由部署配置提供，不写入 Dockerfile。具体加载时机与键名见 [Nacos 接入](../guides/nacos-config.md#将服务接入-nacos)。Kafka 日志地址和 topic 同样需要在日志初始化前可用，见[日志接入](../guides/kafka-logging.md)。

JDK 25 默认字符集通常为 UTF-8，本例显式约定文件编码。历史脚本还设置 `-Dsun.jnu.encoding=UTF8` 处理 Java 8 中文路径问题；这是平台相关的内部属性，不能代替操作系统 locale、文件名编码和目标 JDK 的实际验证。时区使用应用约定的系统时区；本例选择 `Asia/Shanghai`，需要其他时区时覆盖 `TZ`。

### 构建和试运行

确认打包输出中的启动类和依赖正确后，留在应用根目录继续执行。`JAVA_BASE_IMAGE` 要先设置为团队已经验证的镜像引用，发布时可固定到摘要。构建上下文只包含前述三份输入，不放凭据文件。

```bash
unset app_image
[[ ${app_jar:-} == "$PWD/bootstrap/target/bootstrap.jar" ]] &&
  context=$(mktemp -d "${TMPDIR:-/tmp}/wind-image.XXXXXXXX") &&
  cp image-context/Dockerfile image-context/startup.sh "$app_jar" "$context/" &&
  docker build \
    --build-arg "JAVA_BASE_IMAGE=${JAVA_BASE_IMAGE:?请先设置已验证的 JDK 25 基础镜像}" \
    --build-arg SPRING_APPLICATION_NAME=example \
    -t example:1.0.0-test "$context" &&
  app_image=example:1.0.0-test
```

`"$context"` 指向新建的构建目录，在该目录内构建时也可用 `.`。确认镜像构建成功后才会设置 `app_image`，复制或构建失败时不会沿用旧标签试运行。临时目录保留在 `$context`，按本次构建的工作目录管理，无需用通配符删除 JAR。`--no-cache` 只控制构建层缓存，需要重新检查基底时使用对应的拉取策略，并核对最终摘要。

试运行前，准备好应用实际依赖的数据源、配置中心及认证配置；[快速开始](../getting-started/quickstart.md#项目启动)中的启动前提仍然成立。下面使用部署方准备的 `runtime.env`，以及已经允许容器 UID 1001 写入的日志目录；文件和目录均不放入镜像。示例的 1 GiB 容器限制与 512 MiB 最大堆只用于说明两者分别设置，不是容量承诺。

```bash
docker run --rm --name example \
  --memory=1g \
  --env-file ./runtime.env \
  -e 'JAVA_OPTS=-Xms128m -Xmx512m' \
  --mount "type=bind,src=${APP_LOG_DIR:?请设置已准备好的绝对日志路径},dst=/home/admin/nas" \
  -p 127.0.0.1:8080:8080 \
  -p 127.0.0.1:8899:8899 \
  "${app_image:?请先完成本次镜像构建}" \
  --server.port=8080 --management.server.port=8899
```

`runtime.env` 由应用的配置管理流程准备，例如 profile、Nacos 和日志相关启动参数；不要在公开文档或镜像层中复制真实凭据。宿主机端口映射只对 `docker run` 生效；Kubernetes 使用自己的网络与 Service。挂载目录会覆盖镜像中同路径的内容和权限，基础镜像已创建目录不代表挂载后仍然可写。

## 内存、GC 和日志

容器内存限制涵盖整个进程。`-Xmx` 只限制 Java 堆，此外还有元空间、线程栈、代码缓存、直接内存、GC 和本地库等开销。即使堆尚未达到上限，进程也可能超过容器限制而被系统杀死。

因此先给非堆和应用所用本地资源留空间，再结合负载观察调整 `-Xms`、`-Xmx`。Java 抛出的 `OutOfMemoryError` 与容器的 OOM kill 是不同结果；被系统直接终止时，不能期待 JVM 一定来得及生成 heap dump。退出码也应结合平台的终止原因、日志和资源曲线判断。

当前脚本使用 JDK 25 的统一日志 `-Xlog:gc*,safepoint:...`，按大小轮转 GC 文件。`HeapDumpOnOutOfMemoryError` 与 `HeapDumpPath` 控制 JVM OOME 时的堆转储；转储需要足够磁盘空间和写权限，重复使用已有文件名也可能导致写入失败。多实例要使用各自标识和存储路径。GC 日志、heap dump 与应用 Logback 日志是不同输出，应用日志配置见[日志指南](../guides/kafka-logging.md)，JVM 参数含义见 [JDK 25 命令说明](https://docs.oracle.com/en/java/javase/25/docs/specs/man/java.html)。

### 固定堆与按内存比例设置堆

`-Xms`、`-Xmx` 适合已经明确堆大小的服务。多环境、多服务共用启动脚本时，也可以用 `InitialRAMPercentage`、`MaxRAMPercentage`，按 JVM 识别到的可用内存计算初始堆和最大堆，减少逐个填写绝对值的工作。

在支持容器检测的 Linux HotSpot 上，JDK 10 及之后默认启用 `UseContainerSupport`，内存基准可来自被识别的容器限制；Kubernetes 的 `requests.memory` 不是这个上限。仍需核对目标 JDK、cgroup 与实际启动结果：没有容器限制或检测未生效时，可能按主机内存计算，尤其不能把同一配置直接用于多人共享的本地开发机。百分比也不是已启动 JVM 随容器限制实时调整最大堆的机制。

例如识别到 2 GiB 上限时，35% 的算术值是 716.8 MiB；4 GiB 的 75% 是 3 GiB。实际堆大小还会经过 JVM 的对齐与选择，不能要求结果逐字等于计算值。`InitialRAMPercentage` 主要决定初始量，`-Xms` 同时设置最小和初始堆，两者不完全等价。不要同时堆叠两套配置后仍以为按百分比生效：显式 `-Xms`、`-Xmx` 会决定对应的堆大小，应检查最终 JVM 参数。

历史 Java 21 的固定值、百分比组合及经验区间见[附录](#历史-java-21-堆与-gc-配置)，使用前仍需按当前应用验证。

## 核对构建与运行结果

发布前需要逐层确认产物、镜像和运行行为：可执行 JAR 包含预期启动类及依赖；最终镜像的 JDK、架构、用户和目录符合约定；运行时参数确实进入 JVM 或应用；日志可写；外部配置和业务依赖可用。镜像标签、Dockerfile 文本和一次 `java -version` 均不能单独证明完整服务已接通。

应用已开放 `metrics` 且注册对应启动指标时，可以从管理端口查询启动阶段耗时：

```bash
curl -i 'http://127.0.0.1:8899/actuator/metrics/application.started.time'
curl -i 'http://127.0.0.1:8899/actuator/metrics/application.ready.time'
```

`started` 对应应用上下文完成刷新后的启动阶段，`ready` 对应启动 runner 执行完成后的阶段。这些耗时不证明业务缓存、JIT 或下游连接已经充分预热；事件监听器与指标的时间边界见[启动阶段与预热](startup-warmup.md)。端点创建、授权及健康探针的条件见[监控指南](observability.md)。

停机也要核对实际脚本，而非只看名字：本仓 Deployment 引用 `/home/admin/run/pre-stop.sh`，相邻镜像源码文件名为 `prestop.sh`，两者需要在应用部署中对齐；相邻脚本还使用 `/data/oss` 存储线程转储，并不写入 Wind 停机健康标记。旧的“等待 20 秒 → curl 调用 shutdown → 再等 10 秒”也不保证已经摘流和排空请求，curl 退出成功不等于 HTTP 成功或进程关闭完成。完整的终止预算、摘流与验证流程见[滚动发布与优雅下线](kubernetes.md#让摘流先于进程退出)。

XML、Shell 语法检查和 `java -version` 可以发现结构或参数解析问题，不能替代实际打包和镜像运行。显式 `MaxRAM` 的模拟也不能证明真实 Linux cgroup 检测、容量或性能收益；使用前仍需在目标环境核对应用产物、镜像架构、挂载权限、资源限制和完整启动。

## 附录：历史部署参数与基础镜像

### 历史 Java 21 堆与 GC 配置

下面两组是历史 Java 21 配置，用于解释固定值和百分比的区别；数值不是当前 JDK 25 的容量建议。第一组使用固定堆：

```text
-Xms350m -Xmx1024m -XX:+UseG1GC -XX:MaxMetaspaceSize=256m -XX:InitiatingHeapOccupancyPercent=70 -XX:+ParallelRefProcEnabled -XX:+UseStringDeduplication -XX:+AlwaysPreTouch
```

第二组使用初始 35%、最大 75%：

```text
-XX:InitialRAMPercentage=35.0 -XX:MaxRAMPercentage=75.0 -XX:+UseG1GC -XX:MaxMetaspaceSize=256m -XX:InitiatingHeapOccupancyPercent=70 -XX:+ParallelRefProcEnabled -XX:+UseStringDeduplication -XX:+AlwaysPreTouch
```

两组各选一种堆设置方式。用于本文启动脚本时，填写成一行 `JAVA_OPTS`。其余参数也要结合实际分配模式、暂停时间和启动成本选择：

| 参数 | 作用及条件 |
| --- | --- |
| `InitialRAMPercentage=35.0` | 计算初始堆，不能保证启动期间没有 GC |
| `MaxRAMPercentage=75.0` | 计算最大堆，剩余空间仍需覆盖全部非堆开销；留下 25% 不保证一定够用 |
| `UseG1GC` | 选择 G1；是否适合服务目标仍需观察实际负载 |
| `MaxMetaspaceSize=256m` | 限制元空间，达到上限可能出现 Metaspace OOME；不限制全部本地内存，也不保证避免容器 OOM |
| `InitiatingHeapOccupancyPercent=70` | 调整并发标记启动相关阈值，默认值为 45；G1 默认启用自适应 IHOP，显式设为 70 不会自动关闭自适应预测，不能理解为永远到 70% 才开始标记 |
| `ParallelRefProcEnabled` | 并行处理引用；当前 JDK 25 的 G1 已默认开启，不保证每种负载都因此降低暂停 |
| `UseStringDeduplication` | 对重复字符串的内容存储去重，如多处保存相同交易号或用户标识；有处理开销，也不是 G1 独有能力 |
| `AlwaysPreTouch` | 预触已请求的堆页，把一部分缺页和内存提交成本移到启动或扩展时；不代表总会在启动时分配整个 Xmx，可能增加启动耗时和当时的内存压力 |

G1 自适应标记的机制见 [G1 调优说明](https://docs.oracle.com/en/java/javase/25/gctuning/garbage-first-garbage-collector-tuning.html)。字符串去重自 JDK 18 起也支持 Serial、Parallel 和 ZGC，不能沿用“只有 G1 支持”的旧结论。[JDK 18 发行说明](https://www.oracle.com/java/technologies/javase/18-relnote-issues.html)

以下是历史经验区间，保留供容量讨论时对照。业务名称不能替代测量，选择前要核对线程数量、直接内存、缓存、本地库和实际容器限制。

| 历史场景 | 初始堆比例 | 最大堆比例 | 当时的考虑 |
| --- | --- | --- | --- |
| Web／API | 30–50% | 65–80% | 为元空间、线程栈、缓存和直接内存留量 |
| 批处理／大数据 | 60–70% | 80–90% | 仅在确认本地内存竞争较小时考虑较高堆占比 |
| 延迟敏感服务 | 20–35% | 50–70% | 给本地内存和其他开销更多余量 |
| 开发／测试 | 10–30% | 40–60% | 减少同环境中的资源争用 |

这些区间没有替当前应用完成压测。先核对 JVM 识别的限制和最终堆大小，再观察启动、峰值负载、GC 与进程总内存；不能只看 Java 堆曲线。流水线中怎样将 `JAVA_OPTS` 和容器资源量送入部署模板，见[云效构建与发布](aliyun-devops.md)。

### 历史 Java 8 参数怎样迁移

旧 Java 8 部署样例使用 `-XX:+PrintGCDetails`、`-XX:+PrintGCDateStamps` 和 `-Xloggc:/home/admin/nas/gc-${POD_IP}-$(date +%s).log`，dump 文件也以 Pod 和时间命名。时间表达式只有写在 Shell 命令中并由 Shell 执行时才展开；把同一段文字塞进 `JAVA_OPTS` 不会自动执行日期命令。迁移到 JDK 25 时改用[启动脚本](#启动参数与环境)中的统一日志语法。

下面保留旧配置的用途，供排查遗留启动参数。它们不构成当前 JDK 25 的推荐参数集。

历史 1 G 档的完整组合如下，供辨认旧部署值；其中 CMS 参数不能用于 JDK 25：

```text
-Xmx600M -Xms600M -Xmn200M -XX:MaxMetaspaceSize=148M -XX:MetaspaceSize=148M -XX:+UseConcMarkSweepGC -XX:CMSInitiatingOccupancyFraction=70 -XX:+UseCMSInitiatingOccupancyOnly -XX:+CMSClassUnloadingEnabled -XX:+CMSParallelRemarkEnabled -XX:LargePageSizeInBytes=128m -XX:ReservedCodeCacheSize=120M -XX:-UseGCOverheadLimit -XX:SoftRefLRUPolicyMSPerMB=0 -Duser.timezone=GMT+08
```

| 历史参数 | 原用途与迁移注意 |
| --- | --- |
| `-XX:+UseConcMarkSweepGC` | 选择 CMS；现代 JDK 已移除 CMS，JDK 25 不能继续使用 |
| `-XX:CMSInitiatingOccupancyFraction=70` | 配置 CMS 老年代触发占用阈值；历史调优范围常取 70–80%，不能迁移成所有 GC 的通用阈值 |
| `-XX:+UseCMSInitiatingOccupancyOnly` | 要求 CMS 按指定占用阈值触发，随 CMS 一起退出当前配置 |
| `-XX:+CMSClassUnloadingEnabled` | 允许 CMS 类卸载，属于旧收集器设置 |
| `-XX:+CMSParallelRemarkEnabled` | CMS remark 阶段并行处理，属于旧收集器设置 |
| `-XX:LargePageSizeInBytes=128m` | 指定大页大小，是否生效还依赖系统与 JVM 支持；不是 CMS 的组成部分或通用优化 |
| `-XX:ReservedCodeCacheSize=240M` | 设置 JIT 代码缓存容量，计入进程内存预算 |
| `-XX:-UseGCOverheadLimit` | 关闭 GC 开销过高的一类 OOME 判定，不能解决内存不足 |
| `-XX:SoftRefLRUPolicyMSPerMB=0` | 调整软引用存活策略，不保证引用立即清理 |
| `-XX:+DisableExplicitGC` | 忽略显式 `System.gc()` 请求，采用前需理解库的实际依赖 |
| `-XX:-OmitStackTraceInFastThrow` | 诊断重复快速抛出的部分异常时保留堆栈，需评估额外开销 |
| `-Duser.timezone=GMT+08` | 历史固定偏移时区设置；当前按应用约定选择命名时区或显式偏移 |

旧样例另给出以下容量表。表中的 M 对应 JVM 参数后缀；“规格”是当时的容器档位，不能据此认定所有非堆开销都已覆盖。迁移时根据真实负载重新定额，不把 `Xmn`、固定元空间上限或整张表直接套到当前收集器。

| 历史规格 | `Xms = Xmx` | `Xmn` | `MetaspaceSize = MaxMetaspaceSize` |
| --- | --- | --- | --- |
| 1 G | 600 M | 200 M | 148 M |
| 2 G | 1344 M | 448 M | 192 M |
| 3 G | 2048 M | 768 M | 256 M |
| 4 G | 2688 M | 960 M | 256 M |
| 5 G | 3392 M | 1216 M | 512 M |
| 6 G | 4096 M | 1536 M | 512 M |
| 7 G | 4736 M | 1728 M | 512 M |
| 8 G | 5440 M | 未设置 | 512 M |

当时的代码缓存示例分别是：1 G 档 `ReservedCodeCacheSize=120M`、2 G 档 `180M`、4／6／8 G 档 `240M`。`MetaspaceSize` 是触发元数据 GC 的初始阈值，并不表示启动时预分配同样大小的元空间；`MaxMetaspaceSize` 才限制其最大值。

### 历史 Alpine、TLS 和工具安装

Java 8 基础镜像曾采用 `eclipse-temurin:8-jdk-alpine`，将 apk 软件源换为 USTC 镜像，并安装 `libstdc++`、`ttf-dejavu`、`fontconfig`、`curl`、`tzdata`、`wget`、`bash-completion`、`busybox`、`libc6-compat`。其中字体和时区服务于运行需求，`ip`、`telnet`、`ping`、`nslookup` 等用于诊断；镜像是否包含相应命令仍需核对具体包和 BusyBox applet。Debian／Ubuntu 基底使用不同的软件包体系，不能照搬 apk 命令。

Alpine 的 musl、本地库兼容与 Java 版本都可能影响应用。旧的 Java 8u121／8u131 TLS 握手问题不能解释所有 TLS 失败；应先核对当前 JDK 与服务端支持的协议、证书信任、主机名及所用客户端库，再决定修复位置。

历史方案还列出 `org.bouncycastle:bcprov-jdk18on:1.77`、`org.bouncycastle:bcprov-ext-jdk18on:1.77`，并通过 `Security.addProvider(new BouncyCastleProvider())` 注册算法提供者。这是旧依赖记录，不是当前推荐版本；添加 JCA provider 不等于安装 [JSSE provider](https://downloads.bouncycastle.org/java/docs/bctls-jdk18on-javadoc/org/bouncycastle/jsse/provider/BouncyCastleJsseProvider.html)，也不是打开 TLS 1.3 的通用开关。不要为当前 JDK 25 无差别补入这两个旧依赖。

另一条历史路线使用 Oracle Java 8 server JRE 发行包制作 Docker 镜像，其许可、维护状态和运行组件范围需独立核对，不能作为本分支默认基底。诊断工具同样有版本前提：相邻镜像源码固定了 Arthas 4.0.5，并放入 `/opt/arthas`，这不证明该包已适配本次 JDK 25 应用。需要诊断时按[运行故障排查](troubleshooting.md)选择已验证工具，不在每次应用启动时临时下载。

[返回 Wiki](../README.md)
