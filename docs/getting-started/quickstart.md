# Quick Start

通过 Wind Archetype 创建 Spring Boot 工程，配置运行环境，再按项目需要接入配置中心、日志、认证和外部服务。本文使用 Wind `4.1.0-SNAPSHOT`、Spring Boot `4.1.3` 和 JDK 25；先用 `mvn -version` 确认 Maven 使用的 JDK，并确保所配置的 Maven 仓库能解析对应构件。

[项目生成](#项目生成) · [项目启动](#项目启动) · [Nacos](#nacos-接入) · [日志](#日志推送到-elk) · [Wind Security](#wind-security-接入) · [Wind Integration](#wind-integration-接入) · [Wind Payment Plugin](#wind-payment-plugin-接入)

## 项目生成

通过 Maven Archetype 生成项目，例如：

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

应用父 POM 继承 `com.wind.middleware:wind-middleware`。若生成结果仍保留 `${revision}` 作为父版本，将它改为实际使用的 `4.1.0-SNAPSHOT`。模板自身将业务源码编译级别设为 21，当前 Wind 4.1 库的运行仍需要 JDK 25。

## 项目启动

IDEA 的运行配置、仅本地配置与团队 Nacos 两种路径，以及按需组件的启动前提，集中说明在[本地启动与调试](local-development.md)。下面先给出模板工程的基本步骤。

在启动模块中设置应用名称：采用 Bootstrap 配置加载的工程可沿用模板的 `bootstrap/src/main/resources/bootstrap.properties`；纯本地配置的工程放在 `bootstrap/src/main/resources/application.properties`，避免仅因文件存在就假定它已加载。

```properties
spring.application.name=wind-demo
```

在 IDE 中配置运行项：主类选择生成工程的 `com.wind.demo.bootstrap.AppApplication`，classpath 选择 `bootstrap` 模块，JDK 选择 25。VM options 至少设置当前环境：

```text
-Dspring.profiles.active=dev
```

`dev` 用来选择 Spring profile，也会被模板的 Logback 配置用于选择日志文件。部署到测试或生产环境时，按对应环境调整。

启动前还需完成两项装配：

- **数据源与事务管理器**：接入应用实际使用的数据源，确保启动容器中有与其匹配的 `PlatformTransactionManager`。当前 `wind-server` 启动时会查找这个 Bean，模板不会自动补齐数据库配置；`tests` 中的测试配置也不会进入业务启动模块。[本地数据源配置](local-development.md#只使用本地配置) · [事务管理器要求](../faq.md#transaction-manager)
- **日志依赖**：模板已经带有 `logback-spring.xml`，使用它时需补齐下文的[日志依赖与配置](#日志推送到-elk)。暂用 Spring Boot 默认控制台日志时，可移除生成工程中的这份 XML，并清理旧编译输出后重新构建。

Nacos、Security、Integration 和支付插件按项目实际需要选择。完成所选接入项的依赖、配置及启动参数后，在应用根目录执行：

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

在 VM options 中增加连接参数，替换为实际地址和命名空间 ID。用户名、密码按服务端鉴权要求提供：

```text
-Dspring.cloud.nacos.config.server-addr=nacos.example.internal:8848
-Dspring.cloud.nacos.config.namespace=<命名空间ID>
-Dspring.cloud.nacos.config.username=<用户名>
-Dspring.cloud.nacos.config.password=<密码>
```

profile 与命名空间分别选择应用环境和远程配置范围，二者的对应关系由部署配置确定。以应用名 `wind-demo` 为例，在选定命名空间发布 `APP / wind-demo.properties`，应用启动后从 Spring 环境读取其中的业务属性。

上述 Wind Nacos 启动器还会通过 Java SPI 查找 `WindCredentialsProvider`。项目已有凭据实现时，加入该实现及 SPI 登记；没有实现时，按[凭据提供者说明](../guides/nacos-config.md#credentials-provider)接入。仅引入 Nacos starter 并不包含这个应用侧实现。

Nacos 使用容器或端口转发时，还要提供客户端可达的 gRPC 端口，默认是 `server-addr` 端口加 1000。外部映射改变这个差值时，在 JVM 参数中设置 `-Dnacos.server.grpc.port.offset=<差值>`。完整的分组、共享和端口示例见[从配置中心加载配置启动应用](../guides/nacos-config.md)。

## 日志推送到 ELK

Wind 的日志组件将日志发送到 Kafka，由日志平台消费并写入 Elasticsearch 等存储。先准备可达的 Kafka broker、目标 topic 和消费链路，再在 `bootstrap/pom.xml` 中增加依赖：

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
    <include resource="com/wind/logging/logback/profiles/logback-${SPRING_PROFILES_ACTIVE}.xml"/>
</configuration>
```

内置 profile 文件对应 `dev`、`sit`、`pre`、`prod`。同时启用多个 profile 或使用其他名称时，第二个 include 应明确指向所需文件，不能把组合名称当作文件名。

Kafka 地址与 topic 需要在日志初始化时可用，放入 JVM 启动参数或 IDE 的 VM options：

```text
-Dspring.kafka.log.bootstrap-servers=kafka.example.internal:9092
-Dspring.kafka.log.topic=wind-demo-logs
```

这两项不能等待 Nacos 应用配置加载后再提供。topic 填写最终名称；`KafkaAppenderConfig` 的系统配置补取逻辑不会展开 `${spring.application.name}`。使用环境变量管理部署参数时，可由启动脚本将实际值传入这两项 `-D` 参数。

启动后输出一条可辨认的业务日志，分别检查控制台、日志文件和 Kafka topic。Kafka 中收到消息后，再检查日志平台的消费与索引。暂时不发送 Kafka 时设置 `-Dspring.logging.logback.kafka-appender.enabled=false`。自定义格式、参数和保留策略见[应用日志与 Kafka 输出](../guides/kafka-logging.md)。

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

使用外部存储、密钥或通知服务时，先确定实际服务，再选择公共 API 与实现。业务模块依赖 API，`infrastructure` 封装资源访问，`bootstrap` 装配客户端。当前仓库已有阿里云 OSS、KMS、DirectMail 和钉钉实现；使用其他服务时，可继续使用已有 SDK，或将它适配到公共接口。

只有选择阿里云产品时，才引入相应产品 JAR 和阿里云凭据配置。OSS、邮件使用 Spring 自动装配时，再加入阿里云 Starter；KMS 按产品页选择显式装配或启动期 SPI。共享身份、独立身份、端点与资源参数见[阿里云认证与产品选择](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/alibabacloud/index.md)。其他模块从 [Integration 开发者指南](https://github.com/fengwuxp/wind-integration/blob/main/docs/README.md)选择。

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

依赖、商户字段、通知参数和处理顺序见[支付渠道接入](../guides/payment-plugin.md)。

[返回 Wiki](../README.md)
