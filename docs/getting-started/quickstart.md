# Quick Start

本文用 Wind Archetype 生成一个 Spring Boot 工程，启动后直接访问模板自带的 HTTP 接口。首次本地运行无需先准备数据库、Nacos 或 Kafka；确认接口跑通后，再按业务需要接入数据源、配置中心、日志推送和其他 Wind 项目。

项目地址：[wind-middleware](https://github.com/fengwuxp/wind-middleware)。已有应用按[Maven 接入](existing-project.md)选择模块，无需重新生成工程。

[项目生成](#项目生成) · [项目启动](#项目启动) · [Nacos](#nacos-接入) · [日志](#日志推送到-elk) · [Wind Security](#wind-security-接入) · [Wind Integration](#wind-integration-接入) · [Wind Payment Plugin](#wind-payment-plugin-接入)

## 项目生成

示例使用 Wind `4.1.0-SNAPSHOT`、Spring Boot `4.1.3` 和 JDK 25。先用 `mvn -version` 确认 Maven 使用的 JDK，并确认 Maven 仓库能解析模板和所需构件。

在准备存放工程的目录中执行以下命令。

```sh
mvn -B archetype:generate \
    -DarchetypeGroupId=com.wind.archetype \
    -DarchetypeArtifactId=wind-archetype \
    -DarchetypeVersion=1.0.0-SNAPSHOT \
    -DgroupId=com.wind.demo \
    -DartifactId=wind-demo \
    -Dversion=1.0.0-SNAPSHOT \
    -Dpackage=com.wind.demo
```

`archetypeVersion` 是工程模板版本；`groupId`、`artifactId`、`version` 是新应用的 Maven 坐标，`package` 是 Java 基础包名。执行后得到 `wind-demo/`，用 IDE 打开其中的 `pom.xml`。

`archetypeCatalog` 指定模板目录的位置。使用刚安装到本机的模板时，在命令末尾加 `-DarchetypeCatalog=local`。

| 值 | 目录来源 |
| --- | --- |
| `local` | 本机 `~/.m2/archetype-catalog.xml` |
| `remote` | Maven 远程仓库的 Catalog |
| `internal` | Archetype 插件内置目录 |

团队仓库需要先发布相应模板；本机自行生成时参见[模板构建步骤](../contributing.md#archetype)。不要仅凭相同的 SNAPSHOT 版本号认定缓存模板与当前源码一致。

### 工程结构

生成的工程按以下职责划分。`bootstrap` 依赖 `web`，`web` 依赖 `biz`，业务接口由 `face` 提供。

| 模块 | 放置内容 |
| --- | --- |
| `bootstrap` | 启动类、启动配置和组件装配 |
| `web` | Controller、HTTP 参数与响应 |
| `face` | 业务服务接口 |
| `biz` | 业务服务实现 |
| `core` | 应用共享类型与常量 |
| `infrastructure` | 数据库、外部系统等基础设施接入 |
| `tests` | 跨模块测试、测试配置与数据 |

模块职责、依赖方向以及接口和实现的命名，见[项目开发规范](../development/conventions.md#模块与包分别表达什么)。

应用父 POM 继承 `com.wind.middleware:wind-middleware`。若生成结果仍保留 `${revision}` 作为父版本，将它改为实际使用的 `4.1.0-SNAPSHOT`。模板自身将业务源码编译级别设为 21，当前 Wind 4.1 库的运行仍需要 JDK 25。

## 项目启动

模板的 `bootstrap` 模块已默认引入 `wind-logging`，并在未指定 profile 时回退到 `dev` 日志配置。首次本地运行只需设置应用名，并关闭尚未配置的 Kafka 日志发送即可直接启动；需要接入本地数据库或其他中间件时，再按[本地启动与调试](local-development.md)准备运行资源。

本例的 Maven `artifactId` 为 `wind-demo`，Spring 应用名按[命名约定](../development/conventions.md#应用构件和包的命名)取 `winddemo`。在 `bootstrap/src/main/resources/application.properties`（或同目录 `bootstrap.properties`）中设置应用名：

```properties
spring.application.name=winddemo
```

在 IDE 中选择主类 `com.wind.demo.bootstrap.AppApplication`，classpath 选择 `bootstrap` 模块，JDK 选择 25，在 VM options 中关闭 Kafka 日志发送（可选一并显式指定 `dev` profile）：

```text
-Dspring.profiles.active=dev
-Dspring.logging.logback.kafka-appender.enabled=false
```

第二项只关闭 Kafka 远程投递，控制台和本地文件日志照常输出。若应用包含数据库读写或调用 `SpringProgrammaticTransactions`，再在 `bootstrap` 模块[添加 JDBC 依赖并配置数据库连接](local-development.md#只使用本地配置)。[编程式事务前提](../faq.md#transaction-manager)

在生成的 `wind-demo/` 根目录编译启动模块及其依赖：

```sh
mvn -pl bootstrap -am clean compile
```

随后运行启动类。应用启动并持续运行后，可以访问模板自带的接口：

```sh
curl -i -H 'Wind-Trace-Id: quickstart-01' \
  http://localhost:8080/archetype/api/v1/examples
```

默认端口下应返回 HTTP 200、响应头 `Wind-Trace-Id: quickstart-01`，JSON 的 `data` 为 `Hello Word`。已接入认证时，需按应用的访问规则提供凭证或放行该测试路由。

从 `web` 的 `ExampleController` 可以沿调用找到 `face` 的 `ExampleService` 和 `biz` 的实现。增加业务时，在同样的位置声明接口、实现规则并提供 HTTP 入口。示例路径前缀在 `core` 的 `AppConstants` 中定义。[模板 Controller](../../wind-archetype/web/src/main/java/com/wind/archetype/web/controller/ExampleController.java)

## Nacos 接入

使用 Nacos 管理应用配置时，在 `bootstrap/pom.xml` 中增加依赖。版本由 Middleware 父 POM 管理：

```xml
<dependency>
    <groupId>com.wind.middleware</groupId>
    <artifactId>wind-nacos-spring-cloud-config-starter</artifactId>
</dependency>
```

保留前面的 profile 和日志参数，在 VM options 中补充应用名及连接信息。这能让启动器在读取远程配置前就确定应用名。已在 `bootstrap.properties` 中设置同一应用名时，可以省略第一项。地址和命名空间 ID 按实际环境替换，用户名和密码按服务端鉴权要求提供。

```text
-Dspring.application.name=winddemo
-Dspring.cloud.nacos.config.server-addr=nacos.example.internal:8848
-Dspring.cloud.nacos.config.namespace=<命名空间ID>
-Dspring.cloud.nacos.config.username=<用户名>
-Dspring.cloud.nacos.config.password=<密码>
```

profile 选择 Spring 配置，命名空间决定远程配置范围。以 `winddemo` 为例，在选定命名空间发布 `APP / winddemo.properties`，再按[读取第一项业务配置](../guides/nacos-config.md#读取第一项业务配置)核对应用实际取得的值。

启动器通过 Java SPI 查找 `WindCredentialsProvider`，即使远程文件中没有凭据表达式也需要这个实现。已接入凭据模块的工程复用它的实现和 SPI 登记。初次接入可以按[环境变量示例](../guides/nacos-config.md#credentials-provider)注册本地提供者。

Nacos 使用容器或端口转发时，还要提供客户端可达的 gRPC 端口，默认是 `server-addr` 端口加 1000。外部映射改变这个差值时，在 JVM 参数中设置 `-Dnacos.server.grpc.port.offset=<差值>`。完整的分组、共享和端口示例见[从配置中心加载配置启动应用](../guides/nacos-config.md)。

## 日志推送到 ELK

当前模板的 `bootstrap/pom.xml` 已默认声明 `wind-logging` 依赖，已有工程按需在启动模块添加：

```xml
<dependency>
    <groupId>com.wind.middleware</groupId>
    <artifactId>wind-logging</artifactId>
</dependency>
```

`bootstrap/src/main/resources/logback-spring.xml` 使用以下内容。当前模板已提供此文件，已有自定义日志配置的项目按需合并：

```xml
<?xml version="1.0" encoding="UTF-8"?>
<configuration>
    <include resource="com/wind/logging/logback/wind.xml"/>
    <include resource="com/wind/logging/logback/profiles/logback-${SPRING_PROFILES_ACTIVE:-dev}.xml"/>
</configuration>
```

内置 profile 文件对应 `dev`、`sit`、`pre`、`prod`（未设置 `spring.profiles.active` 时默认回退 `dev`）。同时启用多个 profile 或使用其他名称时，第二个 include 应明确指向所需文件，不能把组合名称当作文件名。

只在本地查看日志时，保留[项目启动](#项目启动)中的参数即可。要把日志送入 ELK，先准备 Kafka broker、topic 和写入 Elasticsearch 的消费链路。保留 `dev` 等其他启动参数，移除 `-Dspring.logging.logback.kafka-appender.enabled=false`，再将以下两项加入 JVM 启动参数或 IDE 的 VM options。

```text
-Dspring.kafka.log.bootstrap-servers=kafka.example.internal:9092
-Dspring.kafka.log.topic=winddemo-logs
```

日志初始化早于 Nacos 应用配置加载。topic 填写最终名称，`KafkaAppenderConfig` 补取系统属性时不会展开 `${spring.application.name}`。使用环境变量管理部署参数时，可由启动脚本将实际值传入这两项 `-D` 参数。

重启后输出一条带唯一标识的业务日志，分别在控制台、日志文件和 Kafka topic 查找它。Kafka 收到消息后，再检查日志平台的消费与索引。[输出配置与排障](../guides/kafka-logging.md)

## Wind Security 接入

项目地址：[wind-security](https://github.com/fengwuxp/wind-security)

需要登录认证和 JWT 时，在 `bootstrap/pom.xml` 中增加依赖：

```xml
<dependency>
    <groupId>com.wind.security</groupId>
    <artifactId>wind-security-authentication</artifactId>
    <version>4.1.0-SNAPSHOT</version>
</dependency>
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-security</artifactId>
</dependency>
```

业务层提供账号与权限数据，`bootstrap` 装配安全组件，`web` 提供登录和业务入口。密钥、令牌状态存储及过滤链的接入步骤见 [Security 接入已有服务](https://github.com/fengwuxp/wind-security/blob/main/docs/getting-started/existing-service.md)。验证码、MFA 等能力按[验证码与 MFA 指南](https://github.com/fengwuxp/wind-security/blob/main/docs/guides/captcha-and-mfa.md)另选模块。

## Wind Integration 接入

项目地址：[wind-integration](https://github.com/fengwuxp/wind-integration)

需要共享业务组件或外部服务适配时，按用途选择模块。例如使用金额类型，在引用它的业务模块 POM 中增加：

```xml
<dependency>
    <groupId>com.wind.integration</groupId>
    <artifactId>wind-money</artifactId>
    <version>4.1.0-SNAPSHOT</version>
</dependency>
```

金额运算和流程路径计算不要求云账号。指标查询需要应用提供事实映射和数据源，流程实例由应用驱动并保存，按业务需要分别选择对应模块。

使用外部存储、密钥或通知服务时，先确定实际服务，再选择公共 API 与实现。业务模块依赖 API，`infrastructure` 封装资源访问，`bootstrap` 装配客户端。Wind Integration 提供阿里云 OSS、KMS、DirectMail 和钉钉实现；使用其他服务时，可继续使用已有 SDK，或将它适配到公共接口。

使用阿里云 OSS、DirectMail 或 KMS 时，引入所选产品的实现 JAR 并配置访问身份。OSS、邮件使用 Spring 自动装配时，再加入阿里云 Starter。KMS 可显式装配或通过启动期 SPI 接入。共享身份、独立身份和资源参数见[阿里云认证与产品选择](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/alibabacloud/index.md)。钉钉群机器人使用自己的 token 和加签密钥。其他模块见 [Wind Integration 开发者 Wiki](https://github.com/fengwuxp/wind-integration/blob/main/docs/README.md)。

## Wind Payment Plugin 接入

项目地址：[wind-payment-plugin](https://github.com/fengwuxp/wind-payment-plugin)

需要接入支付渠道时，在装配渠道客户端的模块 POM 中增加对应依赖。以支付宝为例：

```xml
<dependency>
    <groupId>com.wind.payment</groupId>
    <artifactId>wind-payment-plugin-alipay</artifactId>
    <version>4.1.0-SNAPSHOT</version>
</dependency>
```

使用微信支付时，将 `artifactId` 换为 `wind-payment-plugin-wechat`。业务模块若直接引用公共支付类型，还需声明 `com.wind.payment:wind-payment-plugin-core` 依赖。

应用先准备渠道商户配置、支付场景和通知地址，再在启动模块装配插件。插件负责预下单、查单、退款和通知适配，业务服务负责订单、支付流水及幂等更新。预下单返回二维码或拉起支付参数，不能据此把订单标记为支付成功。

依赖、商户字段、通知参数和处理顺序见[支付渠道接入](../guides/payment-plugin.md)。需要分布式任务调度、嵌入式资金记账或 Socket.IO v5 实时连接路由时，分别参见 [Wind Job · 璇玑](https://github.com/fengwuxp/wind-job)、[Wind Funds · 玉衡](https://github.com/fengwuxp/wind-funds) 和 [Wind Socket.IO · 天津](https://github.com/fengwuxp/wind-socketio)，完整选型对比见[项目全景与文档导航](../reference/wind-projects.md)。

## 参考资料

- 模板生成与 Catalog：[Maven Archetype 笔记](http://blog.zollty.com/b/archive/maven-archetype.html)、[IDEA 创建 Maven 工程与 Catalog 选择](https://www.cnblogs.com/amylis_chen/p/14393298.html)。本文已给出 Wind 的坐标、目录选项与生成步骤，资料中的版本按实际环境核对。
- Nacos 端口与兼容性：[客户端 gRPC 端口配置讨论](https://github.com/alibaba/nacos/issues/11554)、[Nacos 2.0 兼容性说明](https://nacos.io/zh-cn/docs/v2/upgrading/2.0.0-compatibility.html)。具体启动参数与加载流程以本 Wiki 的配置中心指南为准。

[返回 Wiki](../README.md)
