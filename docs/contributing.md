# 开发与维护

修改 Wind 源码、在本地安装构件，或更新工程模板时，使用本页中的命令。运行前通过 `mvn -version` 确认 Maven 使用 JDK 25。以下路径均相对于 Wind Middleware 仓库根目录。

可直接跳到[安装本地构件](#local-install)、[运行测试](#运行测试)、[构建工程模板](#archetype)或[维护文档](#文档目录与命名)。

模块、命名、接口和数据库变更按[Java 与项目开发规范](development/conventions.md)核对。选择测试范围、装配上下文和检查执行结果时，参见[测试指南](development/testing.md)。

编写日志时参见[日志规范](development/logging.md)；组织提交、评审和发布记录时参见 [Git 协作流程](development/git-workflow.md)。

<a id="local-install"></a>

## 安装本地构件

例如，需要在本机项目中试用 `wind-jackson` 时，安装 BOM、JSON 模块及其依赖。

```sh
mvn -pl wind-dependencies,wind-jackson -am -P发布版本 -Dmaven.test.skip=true install
```

`-pl` 指定构建的模块，`-am` 同时构建它们依赖的仓内模块。`发布版本` profile 会解析 POM 中的版本占位符，使独立消费项目能够加载安装后的父 POM。安装其他模块时，替换 `-pl` 后面的模块路径。

## 运行测试

项目默认跳过测试，并允许忽略测试失败。下面显式开启测试，让失败反映在命令退出状态中。[WindJsonTests](../tests/src/test/java/com/wind/jackson/WindJsonTests.java) 验证 `wind-jackson`，测试类放在仓库根目录的 `tests` 模块。

```sh
mvn -pl tests -am -Dmaven.test.skip=false -DskipTests=false \
    -Dtest=WindJsonTests -Dsurefire.failIfNoSpecifiedTests=false \
    -Dtest.ignore.failure=false test
```

`-Dsurefire.failIfNoSpecifiedTests=false` 允许依赖模块没有这个测试类，选错模块也可能构建成功。确认本次生成或更新了 `tests/target/surefire-reports/TEST-com.wind.jackson.WindJsonTests.xml`，且 `tests - skipped > 0`，`failures`、`errors` 和 `skipped` 均为 0。[测试配置](../pom.xml)

<a id="archetype"></a>

## 构建和发布工程模板

在 Wind Middleware 根目录运行以下命令。先构建模板工程及其依赖，再生成 Archetype。`clean` 会清理所选模块的构建产物，避免误用上次生成的模板。

```sh
unset archetype_pom
(
  test -f wind-archetype/archetype.properties &&
  mvn -pl wind-archetype,wind-archetype/tests,wind-archetype/bootstrap -am \
      -P发布版本 -Dmaven.test.skip=true clean install &&
  cd ./wind-archetype &&
  mvn archetype:create-from-project -Darchetype.properties=./archetype.properties &&
  test -s target/generated-sources/archetype/pom.xml
) && archetype_pom="$PWD/wind-archetype/target/generated-sources/archetype/pom.xml"
```

任一步失败都会中止后续步骤。成功后在同一终端打开 `$archetype_pom` 指向的 POM，核对 `groupId`、`artifactId` 和 `version` 是否分别对应 `wind-archetype/archetype.properties` 中的 `archetype.groupId`、`archetype.artifactId` 和 `archetype.version`。确认后执行安装。

```sh
mvn -f "${archetype_pom:?请先成功生成并核对模板}" install
```

向团队仓库发布时，将仓库地址和 ID 配在生成工程的 `distributionManagement` 中。凭据放在 `~/.m2/settings.xml` 或由 CI 注入的 Maven settings 中，`server.id` 与仓库 ID 一致。核对发布目标后，对同一份 POM 执行 `mvn -f "${archetype_pom:?请先成功生成并核对模板}" deploy`。

按[快速开始](getting-started/quickstart.md)用本地模板创建应用，检查生成工程的父版本、目录和启动配置。

<a id="source-code-loading"></a>

## 为代码生成读取 Java 源码

`com.wind.tools:wind-codegen-sources-supports` 使用 JavaParser 将 `Class<?>` 对应的 Java 源文件解析为语法树。`SourceCodeProvider.getCompilationUnit(clazz)` 返回 `Optional<CompilationUnit>`，还可以查询类型、方法、字段、枚举和注解声明。

从 Maven 工程的 classes 目录加载类型时，提供者在所属模块的源码目录中查找源文件。从依赖 JAR 加载类型时，需要在同一目录提供对应的 `-sources.jar`。当前实现找不到源码包会记录警告并返回空结果，源码包由使用方提前下载到 Maven 本地仓库。[源码提供者](../tools/codegen-sources-supports/src/main/java/com/wind/tools/codegen/SourceCodeProvider.java) · [JavaParser](https://github.com/javaparser/javaparser)

<a id="container-deployment"></a>

## 镜像与 Kubernetes 示例

仓库的 `k8s/` 保存 [Dockerfile](../k8s/docker/Dockerfile)、[Deployment](../k8s/app.yaml) 和 [Service](../k8s/service.yaml) 模板。部署前需要替换应用名、镜像、命名空间和资源配置，并在基础镜像中提供启动及停机脚本。当前 Dockerfile 仍引用 `wind-java:21-jdk`，使用本分支 JDK 25 构件时应选用匹配的运行镜像。这些文件是需要按部署环境调整的模板，不能直接视为可上线的部署配置。

从可执行 JAR 到容器运行的步骤见[应用镜像指南](operations/container-images.md)；需要调整 JDK、运行用户、工具或网络出口时，参见[维护 Java 基础镜像](operations/java-base-images.md)。发布、探针与停机的配合见[滚动发布与优雅下线](operations/kubernetes.md)。

使用阿里云云效 Flow 的团队，可按[云效构建与部署指南](operations/aliyun-devops.md)配置流水线；其他 CI/CD 平台沿用前述构建和部署条件。

## 文档目录与命名

| 位置 | 内容 |
| --- | --- |
| 根 `README.md` | 项目用途、主要能力、版本要求和文档入口 |
| `docs/README.md` | Wiki 导航 |
| `docs/overview.md` | 设计思想、核心概念、能力关系及应用职责 |
| `docs/getting-started/` | 依赖接入和工程创建 |
| `docs/guides/` | 按模块主题解释概念、设计、流程、接入和扩展 |
| `docs/operations/` | 按运行任务说明部署、监控、诊断和恢复条件 |
| `docs/development/` | 开发约定、测试与团队协作实践 |
| `docs/reference/` | 模块坐标等供查询的信息 |
| `docs/faq.md` | 按故障现象查找原因及处理方式 |

文档按能力或使用主题组织，例如“请求追踪”“指标定义与查询”。Java 类型在说明抽象和调用示例时出现。文件名使用英文小写，多词用连字符。页面标题使用中文，保留 Java 类型、配置键和协议字段的原名。一个主题保留一份正文，其他页面用相对链接引用。

接入步骤应写出依赖、配置文件位置、调用方式和预期结果。源码链接供进一步阅读。修改示例后，核对配置键与当前实现，检查生成工程里的链接是否仍然有效。

### 正文归属

项目根 README 介绍项目并链接 Wiki，`docs/README.md` 作为 Wiki 首页。模块的概念、流程、参数和使用说明统一放在 `docs/` 中，模块目录通过源码、POM 和 Wiki 的模块参考相互关联。

各项目的组件专属说明在所属仓库的 `docs/` 中维护；跨项目的团队研发约定、部署流水线与配套前端实践集中在本项目 Wiki 的[附录区](README.md#团队工程与交付实践)维护，与框架组件接入指南分层展示。混合主题将通用原则与模块细节分别归位并互相引用；跨项目介绍仓库时链接仓库首页，说明具体任务时直接链接所属项目的对应指南。阅读完整内容后仍无法判断归属的主题，先向项目维护者确认。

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
| [Dubbo 概念与架构](https://dubbo.apache.org/en/overview/what/overview/) | 用核心角色和协作关系建立全局认识，概念、用户指南和参考资料各有入口 | 说明 Wind 各项目的分工及模块怎样进入业务应用 |
| [OpenTelemetry 上下文传播](https://opentelemetry.io/docs/concepts/context-propagation/) | 先拆清容易混淆的概念，用一个跨服务场景持续解释它们的作用 | 说明上下文与传播、身份与云资源、指标原始量与派生值等关系 |
| [Spring Boot 首个应用](https://docs.spring.io/spring-boot/tutorial/first-application/index.html) | 交代环境、文件位置、代码、运行命令和可观察输出 | 检查入门步骤是否完整，是否遗漏必须由应用提供的组件 |

这些资料用于参考文档组织。Wind 的配置、行为和版本要求依据自己的源码核对。概念篇中的例子应解释关系，教程示例应交代可执行的前提和结果，参数参考应写明默认值、生效条件和使用限制。外部项目的具体版本、协议和实现保证应在采用时单独核实。

## 维护可独立使用的文档

迁入已有说明时，先完整读取正文、代码、表格和图示，再核对当前源码。概念、前提、默认值、命名规则、步骤、示例及限制都应在 Wiki 中有明确位置；图中的流程和配置需要转为本地文字、代码或图表。不要用外部原文链接代替这些内容。

同一主题已有正文时，补入缺失的信息并更新导航。旧示例与当前实现不一致的地方，在受影响的步骤旁说明适用版本或替代方式。教程应让开发者仅凭本 Wiki 完成任务；源码和外部标准链接用于进一步查证，不承担省略的操作步骤。

跨项目场景在入口说明组合关系，参数和实现细节由所属项目维护，入口直接链接相应指南。项目分工见 [Wind 项目与文档导航](reference/wind-projects.md)，使用其他版本时，应打开对应源码版本的文档。

## 上游来源

Nacos 配置模块基于 Spring Cloud Alibaba 的 Nacos Config 实现整理。[Spring Cloud Alibaba Nacos Config](https://github.com/alibaba/spring-cloud-alibaba/tree/2022.x/spring-cloud-alibaba-starters/spring-cloud-starter-alibaba-nacos-config)

Logback Kafka Appender 的上游来源和当前用法见 [Kafka 日志指南](guides/kafka-logging.md)。
