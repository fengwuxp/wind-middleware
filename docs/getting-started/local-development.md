# 在本地启动 Wind 应用

本页面向已经取得业务工程、准备在本机运行和调试的开发者。Wind Middleware（天枢）、Wind Security（天关）、Wind Integration（阁道）和 Wind Payment Plugin（市楼）等项目提供应用按需引入的组件能力；本地通常启动的是消费这些组件的业务应用（仅接入独立调度服务端 [Wind Job · 璇玑](https://github.com/fengwuxp/wind-job) 时才需另行启动其 Server）。新建工程先按[快速开始](quickstart.md)生成，再回到本页准备运行配置。

[准备运行环境](#先确认启动入口与依赖) · [IDEA 配置](#在-idea-中创建运行配置) · [本地或 Nacos 配置](#选择配置来源) · [日志](#本地日志与-kafka) · [可选组件](#按实际使用的组件准备资源) · [确认启动结果](#运行并确认结果)

## 先确认启动入口与依赖

当前 Middleware 分支的 Wind 版本为 `4.1.0-SNAPSHOT`，使用 JDK 25，父版本基于 Spring Boot 4.1.3。先执行 `java -version`、`mvn -version`，并核对 IDE 的 Project SDK、Maven Runner 和运行配置使用的 JDK；终端版本正确不等于 IDE 也选对了。已有业务应用以自己的父 POM／BOM 和依赖树为准。[版本与 Maven 接入](existing-project.md)

从 Archetype 生成的工程，以 `bootstrap` 作为启动模块。生成包名为 `com.wind.demo` 时，主类是 `com.wind.demo.bootstrap.AppApplication`；已有应用应使用自己的主类，不能照抄其他项目截图里的包名或 JDK。

运行前准备好以下内容：

| 项目 | 要确认的内容 |
| --- | --- |
| Maven 构件 | 所需 Wind 版本可从配置的仓库取得；修改库源码后，按所属项目构建说明生成本地构件，并刷新消费应用依赖 |
| 数据源与事务 | 纯 HTTP 服务可直接启动；应用涉及数据库读写或使用 `SpringProgrammaticTransactions` 时，准备可达数据源、所需表结构及唯一（或标有 `@Primary`）的 `PlatformTransactionManager` |
| 日志 | 启动模块中的 Logback 配置引用了哪些 XML 和类，运行 classpath 中就要有对应依赖 |
| 外部资源 | 按应用真正装配的客户端、监听器和作业准备 MySQL、Redis、Nacos、消息或云资源；不是每个项目都需要全部服务 |
| 配置身份 | 确定应用名、profile、远程命名空间以及本地测试身份；这些值各自有作用，不能仅凭 `dev` 推定其他值 |

模板的 `tests` 模块配置不会自动进入业务启动模块；H2 测试通过也不代表业务应用的数据源已就绪。编程式事务的装配条件见[常见问题](../faq.md#transaction-manager)。

资源位于团队内网时，先通过团队批准的 VPN／SASE 等方式获得网络访问，并确认 DNS、数据库端口以及 Nacos 所需端口可达。配置中的地址必须是本机能访问的地址，不能直接使用只在 Kubernetes 集群内有效的 Service 或 Pod 地址。具体地址、账号、证书和权限从团队的资源管理渠道取得，避免随共享运行配置提交。

## 在 IDEA 中创建运行配置

打开业务工程根 `pom.xml` 并完成 Maven 导入，进入 **Run → Edit Configurations**，选择已有启动配置或创建 Spring Boot／Application 配置。

| IDEA 字段 | 如何填写 |
| --- | --- |
| Main class | 实际业务启动类，例如生成工程的 `com.wind.demo.bootstrap.AppApplication` |
| Use classpath of module | 应用启动模块，Archetype 工程为 `bootstrap` |
| JDK／JRE | 与应用依赖匹配的 JDK，当前 Wind 4.1 分支使用 25 |
| Working directory | 业务应用根目录；配置引用相对文件路径时，以此为基准 |
| VM options | JVM 系统属性，格式为 `-Dkey=value`；未显示时在 **Modify options → Add VM options** 中启用 |
| Environment variables | 进程环境变量，格式为 `NAME=value`，不加 `-D`；用于数据库、云身份等明确支持环境变量的入口 |
| Program arguments | Spring Boot 参数可写为 `--server.port=8081`；它与 VM options 不是同一个输入框 |
| Active profiles | 选择 Spring profile；与 `-Dspring.profiles.active` 二选一设置，避免配置冲突 |

本地 JDBC 示例将数据库参数写在 `application-dev.properties` 中，请先启用 `dev`。沿用 Wind 日志组件时，再加上第二行参数关闭 Kafka 发送。

```text
-Dspring.profiles.active=dev
-Dspring.logging.logback.kafka-appender.enabled=false
```

第一项选择应用的 dev 配置；第二项禁止 Wind Kafka appender 发送日志。它们不代替数据源、事务管理器或日志依赖的装配，也不会自动关闭消息消费、定时任务或支付调用。

启动参数的读取时机不同，不能随意在三个输入框之间替换。尤其是 Kafka appender 的开关由 JVM 系统属性读取，应使用上面的 `-D` 写法；只写进 `application-dev.properties` 或 Nacos APP 文件不能保证它生效。

## 选择配置来源

### 只使用本地配置

没有引入 Wind Nacos starter 的应用，可以使用 `application.properties` 和 `application-dev.properties` 等本地文件。新建模板采用单数据源 JDBC 时，下面以真实 MySQL 测试库为例完成装配；使用其他数据库时，选择对应的驱动和 JDBC URL。已有 ORM、JTA 或自定义数据源／事务配置的应用沿用原装配，不重复添加另一套。

在 `bootstrap/pom.xml` 的 `<dependencies>` 中添加 JDBC Starter 和数据库驱动。当前 Wind 父 POM 继承的 Spring Boot 4.1.3 已管理这两个构件的版本，可以省略 `<version>`；Starter 提供 JDBC 自动配置与 HikariCP 连接池，MySQL 驱动需在运行时可用。

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-jdbc</artifactId>
</dependency>
<dependency>
    <groupId>com.mysql</groupId>
    <artifactId>mysql-connector-j</artifactId>
    <scope>runtime</scope>
</dependency>
```

准备已经存在且本机可达的测试数据库及访问账号，在 `bootstrap/src/main/resources/application-dev.properties` 中引用本机环境变量：

```properties
spring.datasource.url=${LOCAL_DB_URL}
spring.datasource.username=${LOCAL_DB_USER}
spring.datasource.password=${LOCAL_DB_PASSWORD}
```

这三个 `LOCAL_DB_*` 名称是本例的应用约定，在 IDEA 的 Environment variables 中分别提供真实测试值。`LOCAL_DB_URL` 使用实际 JDBC 地址，例如测试库确实位于本机时可填 `jdbc:mysql://127.0.0.1:3306/wind_demo`；按实际资源修改主机、端口和库名，并用 `LOCAL_DB_USER`、`LOCAL_DB_PASSWORD` 提供该库的账号和密码。激活前面的 `dev` profile，使这些属性进入启动环境；业务所需表结构仍由应用的建表或迁移流程准备。

保留模板的 `@SpringBootApplication`，不要排除数据源及 JDBC 事务自动配置。未自行提供 `DataSource`、`XADataSource` 或 R2DBC `ConnectionFactory` 时，Boot 可按上述连接配置创建 Hikari 数据源；存在单个数据源候选（或多个数据源中有明确的 `@Primary`）且尚无 `TransactionManager` 时，JDBC 事务自动配置会提供匹配的 `PlatformTransactionManager`。已有事务管理器时复用它，并确认它管理应用实际使用的资源。仅填写连接属性不会补齐这些依赖与装配条件。连接池参数见[HikariCP 配置](../guides/nacos-config.md#配置-hikaricp-连接池)。

纯本地配置路线将应用名放在启动模块的 `application.properties` 中，例如 `bootstrap/src/main/resources/application.properties`，也可通过 `-Dspring.application.name=winddemo` 提前提供：

```properties
spring.application.name=winddemo
```

当前 Wind Nacos 初始化入口不会用 `spring.cloud.nacos.config.enabled=false` 或 `wind.app.config.enabled=false` 来跳过连接创建。已有应用包含该 starter 时，不能只加这两个参数就认定它已离线；不需要 Nacos 的本地运行应选择不包含该初始化入口的应用依赖组合，或使用应用已经实现并验证的隔离配置。

普通本地 Spring 属性不会自动执行 Wind 的 `@{CRE(...)}` 配置表达式。需要远程配置求值时，按下面的 Nacos 路线准备对应凭据提供者。

### 使用团队开发环境的 Nacos

启动模块引入 `wind-nacos-spring-cloud-config-starter`，并按[Nacos 接入](../guides/nacos-config.md#将服务接入-nacos)完成依赖与配置。连接信息需要在早期初始化时可用，可以放在 VM options：

```text
-Dspring.application.name=winddemo
-Dspring.cloud.nacos.config.server-addr=<本机可达的主机:端口>
-Dspring.cloud.nacos.config.namespace=<开发环境命名空间ID>
-Dspring.cloud.nacos.config.username=<测试账号>
-Dspring.cloud.nacos.config.password=<本地提供的密码>
```

尖括号内容都需要替换，不能作为字面值使用。profile 决定应用配置选择，Nacos namespace 决定远程配置范围；选择 `dev` 不会自动替你选中开发命名空间。应用名为 `winddemo` 时，先确认所选命名空间中有 `APP / winddemo.properties`，以及应用需要的中间件配置。

Wind Nacos 初始化还会创建默认配置求值器，并通过 Java SPI 获取 `WindCredentialsProvider`；即使本次配置没有使用 CRE，也要满足该初始化前提。提供者由应用实际凭据方案实现，不是填一个任意密码或仅声明 Spring Bean 即可。[凭据提供者](../guides/nacos-config.md#credentials-provider)

如果使用端口映射，Nacos 的客户端 gRPC 端口也必须可达。默认偏移量为 1000；存在不同映射时按实际差值设置，例如客户端访问端口为 18848、可达 gRPC 端口为 18948，则使用：

```text
-Dnacos.server.grpc.port.offset=100
```

这里的 100 来自这组示例端口，不是本地开发固定值。只连通控制台或 HTTP 端口不能证明客户端配置连接可用。[端口映射说明](../guides/nacos-config.md#容器部署时映射客户端-grpc-端口)

## 本地日志与 Kafka

先核对启动模块的 `logback-spring.xml`。当前 Archetype 的 `bootstrap` 模块已默认引入 `wind-logging`，并在未指定 profile 时回退到 `logback-dev.xml`；已有应用若仅引入 `wind-server`（其对 `wind-logging` 的依赖为 `optional`）且采用这套日志 XML，仍需显式添加 `wind-logging` 依赖。选择自有 Logback 配置或 Boot 默认日志时，应确认旧资源不再从构建输出被加载。[日志接入](../guides/kafka-logging.md)

本地只看控制台或文件日志时，保留 `-Dspring.logging.logback.kafka-appender.enabled=false`。联调 Kafka 时，只把这个开关改成 `true`，再追加 broker 和 topic。保留原有的 profile、应用名和 Nacos 连接参数，以下仅列出与 Kafka 有关的三项。

```text
-Dspring.logging.logback.kafka-appender.enabled=true
-Dspring.kafka.log.bootstrap-servers=localhost:9092
-Dspring.kafka.log.topic=winddemo-logs
```

地址只是本机 Kafka 的示例。topic 写最终字符串，不在 VM options 中期待 `${spring.application.name}-logs` 被 Spring 自动展开。当前 appender 的补取逻辑先查同名 JVM 系统属性，再查同名进程环境变量，不会自动转换成大写下划线名称；最直接的本地配置方式是使用上述 `-D`。普通进程启动脚本如采用自己的环境变量，也应显式把值传给这些 JVM 属性。

## 按实际使用的组件准备资源

| 组件 | 本地启动前需要确定 |
| --- | --- |
| Wind Security | 应用实际注册的过滤链、测试签名密钥、用户／Token 状态存储及访问规则；单实例可用已支持的本地存储实现，不默认要求 Redis。[Security 接入](https://github.com/fengwuxp/wind-security/blob/main/docs/getting-started/existing-service.md) |
| Wind Integration | 只为所用能力准备资源。Excel 等本地能力不要求云账号；OSS、邮件、KMS 等需要匹配的客户端装配和测试身份。[Integration 接入](https://github.com/fengwuxp/wind-integration/blob/main/docs/getting-started/existing-project.md) |
| RocketMQ | 确定本地是否启动监听器、连接哪个测试环境、消费组及 topic/tag；避免把运行应用误认为只是发送一条测试消息。[消息接入](../guides/rocketmq.md) |
| Wind Job / ElasticJob | 使用 [Wind Job · 璇玑](https://github.com/fengwuxp/wind-job) 时核对 `wind.job.server-url` 及本地忽略同步的 profile；维护存量 ElasticJob 时确定是否装配 ZooKeeper 注册中心与作业注册器，任务可能在启动时触发。[存量作业接入](../guides/scheduled-jobs.md) |
| Wind Payment Plugin | 按实际插件场景提供测试商户配置、渠道环境和应用回调入口；本地 profile 不会自动切成渠道沙箱。[支付接入](../guides/payment-plugin.md) |

### 阿里云身份按需要覆盖

不使用阿里云能力时，无需为了启动填写云凭据。使用相应 Starter 且实际消费其默认身份时，本机不具备 ACK 的 RRSA/OIDC 投影环境，可按团队允许的测试身份选择本地认证方式。例如使用静态 AK 的 VM options：

```text
-Dwind.alibaba.credentials.type=access_key
-Dwind.alibaba.credentials.access-key=<测试身份的AccessKeyId>
-Dwind.alibaba.credentials.secret-key=<配对的AccessKeySecret>
```

这些值由本地运行环境提供，包含它们的运行配置不要存成共享项目文件。三项覆盖适用于实际使用全局默认身份的客户端；它不会清除其他配置来源中已经填写的 `role-arn`、`oidc-provider-arn`、`oidc-token-file-path`。切换身份时应使用互斥配置并移除不再适用的字段，而不是用空串掩盖。

OSS 或邮件如果设置了产品独立认证字段，会整组优先使用该产品身份，不能仅覆盖全局 AK 就认定全部客户端已经切换。KMS 的默认 SPI 初始化身份也有独立路径。客户端还可能在 Bean 创建时就解析凭据，不应等到首次接口调用才考虑这些条件。[阿里云统一身份与产品配置](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/alibabacloud/index.md) · [KMS 初始身份](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/alibabacloud/kms.md)

### 确认任务与验签开关由谁消费

本地是否运行后台任务、是否使用测试验签配置，应由应用已有的装配条件决定。参考工程中的业务开关不能直接套到所有 Wind 项目。

`elasticjob.enabled=false` 仅在实际使用并由对应 ElasticJob Spring Boot starter 消费时关闭其自动配置；手工声明的 `WindElasticJobRegistrar` 不读取这个开关。应用使用 Wind 注册器时，应检查自己的条件配置或任务环境规则，也要确认注册中心是否仍会连接。不能只看到参数就认为任务已经停止。

`wind.security.enabled=false` 只控制相应 Wind 自动配置，不是关闭应用过滤链、验证码与请求验签的总开关。Middleware 请求签名由应用接线，本页不提供通用的“关闭全部验签”参数。需要本地例外时沿用应用已经明确的测试规则，并分别验证允许与拒绝请求。[接口签名](../guides/request-signing.md)

支付环境也要明确选择：支付宝插件的网关地址缺省为生产网关，实际调用以应用最终的 `serviceUrl` 配置为准；微信插件沙箱标志缺省为 false。仅在本机运行不会改变它们；启用沙箱还需渠道实际支持和对应测试材料。异步通知必须能从渠道访问到应用的测试回调地址，`localhost` 服务启动成功不代表渠道能够回调。

## 运行并确认结果

下面以 Archetype 工程为例，在应用根目录编译启动模块及依赖。已有多模块应用将 `bootstrap` 换成实际启动模块；单模块应用直接运行 `mvn compile`。

```sh
mvn -pl bootstrap -am compile
```

随后在 IDEA 运行已配置的主类。使用命令行启动时，先按[打包说明](../operations/container-images.md)配置 Spring Boot `repackage` 并生成可执行 JAR，再运行 `java -jar <可执行JAR>`；普通 Maven JAR 不能直接作为启动包。

Archetype 示例在默认端口下，可用下面的只读请求检查：

```sh
curl -i -H 'Wind-Trace-Id: local-check-01' \
  http://localhost:8080/archetype/api/v1/examples
```

未被应用访问规则拦截时，应返回 HTTP 200，响应头 `Wind-Trace-Id: local-check-01`，JSON 的 `data` 为 `Hello Word`。已有业务工程使用自己的健康或只读入口；接入 Security 后按实际规则提供测试凭证，不能把认证拒绝一概当作服务没启动。

确认进程持续运行、只读接口可用后，再核对实际配置来源、验证数据源等所用外部资源的连接、查看日志输出，并检查所需的监听器或任务是否按预期启动。应用使用了支付或认证能力时，还需分别验证对应业务流程；进程运行和只读接口成功不能代替这些验证。

| 启动现象 | 优先核对 |
| --- | --- |
| JDK 类版本不兼容 | Project SDK、Maven Runner、启动配置的 JRE，以及实际 Wind 依赖版本 |
| 调用编程式事务报事务管理器未初始化 | 启动模块是否具备真实数据源／事务配置，多事务管理器时是否已标记 `@Primary`；不要误用 tests 模块的 Bean |
| 日志 XML 或 appender 类找不到 | 运行 classpath 中的日志依赖、资源路径和旧构建输出 |
| 明明设了关闭参数，仍连接 Nacos | Wind 初始化入口是否还在 classpath；该参数是否被实际入口消费 |
| Nacos 超时 | 本机网络、DNS、命名空间、鉴权和客户端可达的 gRPC 端口 |
| 切成 AK 后仍提示 OIDC 配置错误 | 全局残留角色字段、产品独立身份，以及 KMS 是否使用另一条初始化路径 |
| 本地出现意外任务或消息消费 | 实际注册器／监听器 Bean、对应环境条件与目标资源，不能只看 profile 名称 |

[快速开始](quickstart.md) · [常见问题](../faq.md) · [返回 Wiki](../README.md)
