# 开发与维护

修改 Wind 源码、在本地安装构件，或更新工程模板时，使用本页中的命令。运行前通过 `mvn -version` 确认 Maven 使用 JDK 25。以下路径均相对于 Wind Middleware 仓库根目录。

<a id="local-install"></a>

## 安装本地构件

例如，需要在本机项目中试用 `wind-jackson` 时，安装 BOM、JSON 模块及其依赖。

```sh
mvn -pl wind-dependencies,wind-jackson -am -P发布版本 -Dmaven.test.skip=true install
```

`-pl` 指定构建的模块，`-am` 同时构建它们依赖的仓内模块。`发布版本` profile 会解析 POM 中的版本占位符，使独立消费项目能够加载安装后的父 POM。安装其他模块时，替换 `-pl` 后面的模块路径。

## 运行测试

项目默认跳过测试，且默认允许忽略测试失败。检查代码修改时，显式开启测试并让失败反映在命令退出状态中。下面只运行 `WindJsonTests`。

```sh
mvn -pl wind-jackson -am -Dmaven.test.skip=false \
    -Dtest=WindJsonTests -Dsurefire.failIfNoSpecifiedTests=false \
    -Dtest.ignore.failure=false test
```

`-Dsurefire.failIfNoSpecifiedTests=false` 允许依赖模块没有这个测试类。测试报告位于对应模块的 `target/surefire-reports/`。[测试配置](../pom.xml)

<a id="archetype"></a>

## 构建和发布工程模板

先安装模板工程及其依赖，再生成 Archetype。

```sh
mvn -pl wind-archetype/tests,wind-archetype/bootstrap -am -P发布版本 -Dmaven.test.skip=true install
cd wind-archetype
mvn archetype:create-from-project -Darchetype.properties=./archetype.properties
```

生成结果位于 `wind-archetype/target/generated-sources/archetype/`。在同一终端中继续执行，安装模板到本机 Maven 仓库。

```sh
cd target/generated-sources/archetype
mvn install
```

模板的发布坐标取自 `wind-archetype/archetype.properties`。向团队仓库发布时，在生成工程中配置好仓库目标和 Maven 凭据，再执行 `mvn deploy`。使用本地模板创建业务工程的命令见[创建 Spring Boot 应用](getting-started/quickstart.md)。

生成后检查业务工程的父版本、目录及启动配置。工程结构和启动步骤统一维护在 Wiki 的[创建应用](getting-started/quickstart.md)中。

<a id="source-code-loading"></a>

## 为代码生成读取 Java 源码

`com.wind.tools:wind-codegen-sources-supports` 使用 JavaParser 将 `Class<?>` 对应的 Java 源文件解析为语法树。`SourceCodeProvider.getCompilationUnit(clazz)` 返回 `Optional<CompilationUnit>`，还可以查询类型、方法、字段、枚举和注解声明。

从 Maven 工程的 classes 目录加载类型时，提供者在所属模块的源码目录中查找源文件。从依赖 JAR 加载类型时，需要在同一目录提供对应的 `-sources.jar`。当前实现找不到源码包会记录警告并返回空结果，源码包由使用方提前下载到 Maven 本地仓库。[源码提供者](../tools/codegen-sources-supports/src/main/java/com/wind/tools/codegen/SourceCodeProvider.java) · [JavaParser](https://github.com/javaparser/javaparser)

<a id="container-deployment"></a>

## 镜像与 Kubernetes 示例

仓库的 `k8s/` 保存 [Dockerfile](../k8s/docker/Dockerfile)、[Deployment](../k8s/app.yaml) 和 [Service](../k8s/service.yaml) 模板。部署前需要替换应用名、镜像、命名空间和资源配置，并在基础镜像中提供启动及停机脚本。当前 Dockerfile 仍引用 `wind-java:21-jdk`，使用本分支 JDK 25 构件时应选用匹配的运行镜像。[语雀镜像化部署资料](https://www.yuque.com/suiyuerufeng-akjad/wind/gws9ob2crzlk5tw3)

## 文档目录与命名

| 位置 | 内容 |
| --- | --- |
| 根 `README.md` | 项目用途、主要能力、版本要求和文档入口 |
| `docs/README.md` | Wiki 导航 |
| `docs/overview.md` | 设计思想、核心概念、能力关系及应用职责 |
| `docs/getting-started/` | 依赖接入和工程创建 |
| `docs/guides/` | 按模块主题解释概念、设计、流程、接入和扩展 |
| `docs/reference/` | 模块坐标等供查询的信息 |
| `docs/faq.md` | 按故障现象查找原因及处理方式 |

文档按能力或使用主题组织，例如“请求追踪”“指标定义与查询”。Java 类型在说明抽象和调用示例时出现。文件名使用英文小写，多词用连字符。页面标题使用中文，保留 Java 类型、配置键和协议字段的原名。一个主题保留一份正文，其他页面用相对链接引用。

接入步骤应写出依赖、配置文件位置、调用方式和预期结果。源码链接供进一步阅读。修改示例后，核对配置键与当前实现，检查生成工程里的链接是否仍然有效。

### 正文归属

项目根 README 介绍项目并链接 Wiki，`docs/README.md` 作为 Wiki 首页。模块的概念、流程、参数、使用说明和来源信息统一放在 `docs/` 中，模块目录通过源码、POM 和 Wiki 的模块参考相互关联。

迁移已有说明时，先承接独有的构建、兼容、许可或来源信息，再更新引用并移除旧文件。一个主题维护一份正文，其他页面链接到对应章节。

### 在什么阶段审阅文档

按改动影响安排相应角色，主笔负责采纳意见和统一全文。简单措辞修改可直接校读，新增模块说明和跨项目调整需要核对概念、责任与使用路径。

| 时机 | 审阅视角 | 需要确认的内容 |
| --- | --- | --- |
| 确定主题和目录时 | 模块负责人、信息架构审阅者 | 服务对象、能力边界、概念关系、正文归属与重复内容 |
| 概念和流程成稿时 | 熟悉模块设计的独立审阅者 | 输入与结果、关键抽象、执行过程、应用与框架的职责，是否把接口误写成完整实现 |
| 配置和示例补齐时 | 源码核对者、接入开发者 | 当前版本、默认值、装配条件、示例文件位置、必要前提及可观察结果 |
| 准备交付时 | 首次使用者、编辑校读者 | 阅读顺序、术语解释、可读性、标题与排版、导航链接、遗留限制及各页一致性 |

意见应落到具体章节及读者会遇到的问题。修改后复核受影响的章节和引用，新示例按需要编译或运行。使用者提供纠正时，先判断它影响的是目标、结构还是局部细节，再调整相应内容。

### 概念说明、教程和参考资料

概念说明帮助读者理解为什么采用某种设计，以及组成部分如何协作。教程带读者完成一个有明确结果的任务。配置和 API 参考便于已有经验的开发者查询精确信息。同一模块可以包含这几类内容，长篇文档按主题拆分并相互链接。

以下开源文档提供了可借鉴的写法。

| 文档 | 可借鉴的做法 | 在 Wind 文档中的用途 |
| --- | --- | --- |
| [Spring Security 架构说明](https://docs.spring.io/spring-security/reference/servlet/architecture.html) | 沿一次请求的处理过程解释组件关系，再引入具体实现 | 解释 Filter、Controller 增强、认证与授权各在什么位置参与调用 |
| [Dubbo 概念与架构](https://dubbo.apache.org/en/overview/what/overview/) | 用核心角色和协作关系建立全局认识，概念、用户指南和参考资料各有入口 | 说明 Wind 三项目的分工及模块怎样进入业务应用 |
| [OpenTelemetry 上下文传播](https://opentelemetry.io/docs/concepts/context-propagation/) | 先拆清容易混淆的概念，用一个跨服务场景持续解释它们的作用 | 说明上下文与传播、身份与云资源、指标原始量与派生值等关系 |
| [Spring Boot 首个应用](https://docs.spring.io/spring-boot/tutorial/first-application/index.html) | 交代环境、文件位置、代码、运行命令和可观察输出 | 检查入门步骤是否完整，是否遗漏必须由应用提供的组件 |

这些资料用于参考文档组织。Wind 的配置、行为和版本要求依据自己的源码核对。概念篇中的例子应解释关系，教程示例应交代可执行的前提和结果，参数参考应写明默认值、生效条件和使用限制。外部项目的具体版本、协议和实现保证应在采用时单独核实。

## 整理语雀资料

先按原文主题确定所属项目，再核对当前源码。正文应保留概念、配置默认值、命名规则和使用示例；版本差异写在受影响的步骤旁。语雀代码块会延迟加载，读取时逐段展开，确认代码、表格和示例都已显示。

跨项目的接入场景在使用入口说明组合关系，参数和实现细节由所属项目维护。项目分工和语雀主题对应位置见 [Wind 项目与文档导航](reference/wind-projects.md)。

<a id="source-materials"></a>

## 语雀资料与当前手册

| 语雀资料 | 当前文档中的位置 |
| --- | --- |
| [Wind 一个企业级开发框架](https://www.yuque.com/suiyuerufeng-akjad/wind/uo9kf5s1277vi3cg) | [项目分工](reference/wind-projects.md)、[模块参考](reference/modules.md)、[服务端接入](guides/web-server.md)，认证和外部服务主题分别归 Security、Integration |
| [Features](https://www.yuque.com/suiyuerufeng-akjad/wind/frg18n25vz07swqu) | [模块参考](reference/modules.md)与[服务端接入](guides/web-server.md)，使用当前源码中的模块名和类型名 |
| [Quick Start](https://www.yuque.com/suiyuerufeng-akjad/wind/wua5a6g571qpmk9m) | [创建应用](getting-started/quickstart.md)、[Nacos 配置](guides/nacos-config.md)、[Kafka 日志](guides/kafka-logging.md)，认证接入归 Security |
| [从配置中心加载配置启动应用](https://www.yuque.com/suiyuerufeng-akjad/wind/lb2kacr9ch1l70td) | [Nacos 配置](guides/nacos-config.md)，包含分组、命名、参数默认值、共享、Sentinel 规则与凭据表达式 |
| [Wind-Tracer](https://www.yuque.com/suiyuerufeng-akjad/wind/mrzvfd5pz4e8fgd3) | [请求追踪](guides/request-tracing.md)，包含父子作用域、API、变量和异步传播 |
| [SpringBoot 国际化支持](https://www.yuque.com/suiyuerufeng-akjad/wind/vzoygfi6ehphzhvh) | [国际化](guides/i18n.md)，包含资源包、中文原句、占位符、异常与字段翻译 |

语雀的早期页面包含旧仓库名、依赖坐标和类名。当前文档按本分支的 POM、配置类和实现整理。使用其他版本时，应打开对应源码版本的文档。

## 上游来源

Nacos 配置模块基于 Spring Cloud Alibaba 的 Nacos Config 实现整理。[Spring Cloud Alibaba Nacos Config](https://github.com/alibaba/spring-cloud-alibaba/tree/2022.x/spring-cloud-alibaba-starters/spring-cloud-starter-alibaba-nacos-config)

Logback Kafka Appender 的上游来源和当前用法见 [Kafka 日志指南](guides/kafka-logging.md)。
