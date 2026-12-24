# 用 Arthas 缩小运行时问题范围

接口突然变慢、线程持续繁忙，或部署后的行为与源码不符时，先记录发生时间、实例、请求范围和近期变更，再用运行时证据检验一个具体判断。Arthas 可以查看 JVM、线程和已加载的类，也可以临时增强方法以观察调用；它不会自动判断业务结果是否正确。

先从已有日志、指标和调用链定位实例，再按本页由浅入深观察。`dashboard`、`thread`、`jvm`、`sc`、`sm` 主要读取运行状态；`watch`、`trace` 会增强目标类，并在应用执行过程中采集数据，有额外成本。观察到足够证据就结束，不必把全部命令运行一遍。

## 先确认要连接哪个进程

本项目当前构建目标是 JDK 25。Arthas 当前 4.x 官方说明包含 JDK 25 支持，但旧分发包不因此自动兼容；使用团队已核准、与目标 JVM 相容的版本。仓库不包含 Arthas 安装包，也不会通过 Wind 依赖自动开启它。[Arthas 项目说明](https://github.com/alibaba/arthas) · [项目构建配置](../../pom.xml)

在目标应用所在的主机或容器内确认以下前提：

- 使用与应用一致的操作系统用户，具备目标进程和诊断目录所需权限。诊断工具需要完整 JDK 的 Attach 能力；只有精简运行时的镜像可能缺少工具或模块。
- PID 属于当前看到的进程命名空间。宿主机、应用容器和调试容器里的 PID 可能不同；同一个 Pod 不代表已经共享进程和文件系统视图。
- JVM 没有禁止 Attach，动态加载 Agent 的策略允许该操作。`-XX:+DisableAttachMechanism`、`-XX:-EnableDynamicAgentLoading` 等目标启动配置会影响附加；不能靠换一个用户或重复发送信号解决。
- 目标临时目录、Arthas 工作目录和日志目录可访问，磁盘有空间。工具文件还必须能被目标 JVM 读取；容器内 `/opt/arthas` 不一定与宿主机同名目录是同一份文件。

在操作系统终端执行，只列进程身份，不主动展开全部启动参数：

```sh
id
java -version
jps -l
```

`java -version` 显示当前终端选择的 Java，不证明目标进程也使用它。把 `jps` 输出与应用名、容器和启动记录对应起来；没有列出目标时检查用户、JDK 和命名空间，不猜 PID。目标启动参数可包含凭据，收集时只保留诊断所需字段。

本仓 [Dockerfile](../../k8s/docker/Dockerfile) 仍引用 `wind-java:21-jdk`，启动脚本由基础镜像提供；[Deployment 模板](../../k8s/app.yaml) 传入 `JAVA_OPTS`，但不证明实际运行镜像、用户或 JVM 参数。JDK 25 构件必须使用匹配运行环境，模板不能替代现场核对。[镜像模板边界](../contributing.md#container-deployment)

## 从现有工具目录启动

以下假设完整工具已经按团队方式准备在 `/opt/arthas`。在与目标应用一致的用户及命名空间内执行：

```sh
cd /opt/arthas &&
java -jar arthas-boot.jar
```

从列表选择已经核实的应用进程，确认输出中的 PID 和附加结果，再进入 Arthas 提示符。只有 boot JAR 而没有匹配版本的完整分发包时，启动器可能还需要下载文件；隔离环境应提前准备完整包。附加失败先查当前用户的 `~/logs/arthas/` 日志，核实目标用户、文件权限、JDK、端口占用及已有 Arthas 会话。[官方快速入门](https://arthas.aliyun.com/doc/quick-start.html)

容器中优先在应用容器内使用已有工具。需要独立调试容器时，按所用版本的[官方容器说明](https://arthas.aliyun.com/doc/docker.html)处理 PID、mount namespace 和目标文件访问；不要把共享 Pod 网络当作已经满足 Attach 条件，也不要为排障直接把诊断端口暴露到公网。

以下 `text` 代码块都是在 Arthas 提示符中输入的命令，不是操作系统 Shell。先用 `version` 确认实际版本；某个参数不被识别时，用该命令的 `-h` 核对当前分发包。

## 先看线程和 JVM，再选一个方向

```text
version
dashboard -i 5000 -n 3
thread -n 3 -i 1000
jvm
```

| 观察 | 用来判断什么 | 不能直接得出的结论 |
| --- | --- | --- |
| dashboard 的线程、内存与 GC 概况 | 问题发生时，CPU、线程或内存哪个方向更值得继续查 | 一次高占用就证明泄漏，或某个线程一定是根因 |
| thread 的繁忙线程堆栈 | 采样期间哪些线程消耗 CPU，正在执行什么代码 | 低 CPU 就代表没有阻塞、排队或外部等待 |
| jvm 的版本、启动时间、参数及内存配置 | 当前连接的 JVM 是否与预期实例、版本和配置一致 | 启动参数存在就证明配置生效到所有业务组件 |

`dashboard` 每 5 秒刷新，共 3 次；`thread -i` 的单位也是毫秒，CPU 占比来自这段采样窗口，不是请求耗时。采样本身也消耗资源。结合异常时段重复少量观察，避免把 Arthas 自身线程的活动当成业务热点。[dashboard](https://arthas.aliyun.com/doc/dashboard.html) · [thread](https://arthas.aliyun.com/doc/thread.html) · [jvm](https://arthas.aliyun.com/doc/jvm.html)

拿到目标线程 ID 后，例如 42，可进一步查看：

```text
thread 42
thread -b
```

将 42 换成刚才实际观察到的线程 ID。`thread -b` 用于查找造成 synchronized 阻塞的锁持有者，不覆盖 `java.util.concurrent.Lock`、数据库锁或网络等待。看到 WAITING 或 TIMED_WAITING 也不等于异常，要结合线程用途及其是否持续不前进判断。

## 先核对实际加载的类和方法

下面用 `com.example.order.OrderQueryService` 的 `query` 方法表示已从堆栈定位到的业务入口；这是替换位置，Wind 不提供这个类。执行前改成目标应用的真实全限定类名和方法名。

```text
sc -d com.example.order.OrderQueryService
sm -d com.example.order.OrderQueryService query
```

`sc -d` 展示已加载类的来源和 ClassLoader，适合核对是否加载了预期 JAR；`sm -d` 展示声明在该类上的方法及签名，父类方法需要查其声明类。没有命中时，先确认目标类是否已加载、是否查错实例或代理层，不立即扩大成全包匹配。

同名类被多个 ClassLoader 加载时，记录 `sc` 显示的 `classLoaderHash`，后续在支持该选项的命令上用 `-c <实际hash>` 限定。类匹配还可能涉及子类；检查命令返回的实际匹配数量。方法名相同不代表只有一个签名，重载方法的参数索引要逐个核实。[sc](https://arthas.aliyun.com/doc/sc.html) · [sm](https://arthas.aliyun.com/doc/sm.html)

## 对一个方法观察结果或耗时

只有线程和日志还不能区分假设时，再对已经确认的单个类、方法使用增强命令。下面的示例限制类匹配数量和输出次数；命中后仍要检查 `Affect` 中的类与方法数量，避免误匹配代理、子类或重载。

先观察完成时的返回值是否为空、是否抛异常，不输出完整请求或响应：

```text
watch com.example.order.OrderQueryService query '{params.length, returnObj == null, throwExp == null ? null : throwExp.getClass().getName()}' -f -n 3 -x 1 -m 1
```

输出依次是参数数量、返回值是否为 null、异常类型。`location=AtExit` 表示正常返回，`AtExceptionExit` 表示异常退出；正常返回 null 也可能是合法结果，需回到方法契约判断。需要查看某个具体字段时，只选择已确认可输出的字段，避免直接展开 Token、个人数据或完整对象。

| 观察时点 | 可解释的内容 |
| --- | --- |
| `-b` 调用前 | 进入方法时的 params；此时没有返回值和抛出异常 |
| `-s` 正常返回后 | returnObj，以及此时的 params |
| `-e` 异常退出后 | throwExp，以及此时的 params |
| `-f` 完成后，默认时点 | 正常返回和异常退出都会观察 |

方法可能修改参数对象，因此完成时的 params 不一定等于入口值。`-x` 只控制对象展开深度，不会脱敏；OGNL 表达式能调用 Java 方法，也不是只读沙箱，不在表达式中调用写库、远程请求或修改状态的方法。[watch](https://arthas.aliyun.com/doc/watch.html)

若问题是慢调用，观察超过 100 ms 的调用路径：

```text
trace com.example.order.OrderQueryService query '#cost > 100' -n 3 -m 1
```

`#cost` 的单位为毫秒。`trace` 展示匹配方法中的子调用耗时，不会自动递归展开全部层级，也不跨线程或跨服务组成分布式链路；默认还会跳过部分 JDK 方法。先从占时较多的子调用选择下一观察点。增强和计时本身会影响耗时，条件过滤只减少输出，不能消除采集成本。[trace](https://arthas.aliyun.com/doc/trace.html)

`-n 3` 限制符合条件的输出次数，不是 3 秒超时。没有调用或条件始终不满足时，命令仍可能等待；短暂观察后没有必要继续，就按 Ctrl+C 结束当前前台命令。高频方法即使只输出几次，也可能在命中前产生大量采集工作。

## 结束当前观察并退出

先用 Ctrl+C 结束前台观察。若把命令放到了后台，使用 `jobs` 查出自己的任务，再以 `kill <任务ID>` 停止；这是 Arthas 任务 ID，不是操作系统 PID。断开终端不会自动结束后台任务。[后台任务](https://arthas.aliyun.com/doc/async.html)

| 动作 | 实际作用 |
| --- | --- |
| `reset com.example.order.OrderQueryService` | 还原指定类的 Arthas 增强；替换成实际增强过的类名 |
| `quit` | 退出当前客户端；服务端、其他客户端和增强不会因此全部停止 |
| `stop` | 停止目标 JVM 内的 Arthas 服务，断开所有 Arthas 客户端，并还原其增强类；不是关闭业务 JVM |

多人同时诊断同一 JVM 时，先确认共享影响再 reset 或 stop。`stop` 不会回滚通过 redefine/retransform 替换的类内容，本页也不使用这些修改代码的命令。完成诊断后保留脱敏后的实例、时间、命令范围、关键结果和仍未证实的判断；一次未命中不证明问题不存在。[reset](https://arthas.aliyun.com/doc/reset.html) · [quit](https://arthas.aliyun.com/doc/quit.html) · [stop](https://arthas.aliyun.com/doc/stop.html)

## 常规附加失败时：容器 PID 1 的历史处理方式

Linux HotSpot 的 Attach Listener 可以由标记文件和 SIGQUIT 触发。只有确认常规附加失败与监听器未启动有关、目标确实是已获诊断授权的 HotSpot 进程，且当前用户及文件访问符合目标 JVM 要求时，才考虑下面的手动步骤。优先使用与目标版本匹配的 Arthas/JDK 附加实现，不把这段命令当通用修复。

以下假定在目标应用的 PID 及文件系统命名空间内操作，Java 进程确实是 PID 1，目标临时目录是 `/tmp`，标记路径不存在其他人的文件。若 PID 1 是 init、Shell 或其他程序，不能执行。每一步都应先核实前一步结果；`touch` 失败时停止，不能继续发送信号。

```sh
arthas_target_pid=1
touch "/proc/${arthas_target_pid}/cwd/.attach_pid${arthas_target_pid}" &&
kill -SIGQUIT "${arthas_target_pid}" &&
sleep 2 &&
ls -l "/proc/${arthas_target_pid}/root/tmp/.java_pid${arthas_target_pid}" &&
cd /opt/arthas &&
java -jar arthas-boot.jar
```

`.attach_pid*` 是请求启动监听器的标记，`.java_pid*` 是预期的 Attach socket 路径；等待 2 秒或看到文件都不等于 Arthas 已附加成功。跨命名空间时 PID 和文件路径关系会变化，不能直接照搬。HotSpot 未接受标记时，SIGQUIT 可能只产生线程转储；目标不是 HotSpot 时信号行为还可能完全不同。此方法也不能绕过被禁用的 Attach、动态 Agent 限制或用户校验。需要处理遗留标记时，仅处理已经确认由自己创建的文件，不删除现有 Attach socket 或其他诊断会话的文件。[官方容器诊断](https://arthas.aliyun.com/doc/docker.html) · [OpenJDK Attach Listener](https://github.com/openjdk/jdk/blob/master/src/hotspot/os/posix/attachListener_posix.cpp)

启动器报告附加成功后，核对 PID，再在 Arthas 提示符下用 `version` 确认分发版本、用 `jvm` 核对目标 JVM 的版本和启动时间。附加失败时先查日志和容器权限，不要反复发送信号。观察期间对照应用的 CPU 和请求延迟，开销超出预期时[结束当前观察](#结束当前观察并退出)。

[返回 Wiki](../README.md)
