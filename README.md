# Wind Middleware · 天枢

<img src="docs/logo.svg" width="96" height="96" alt="Wind · 青龙环枢">

> 风起箕宿，象列周天；律度相契，文明以止。

Wind Middleware（中文名**天枢**，取北斗第一星、诸组件运行枢机之意）提供 Java 后端服务开发与运行中的公共机制，包括配置加载、HTTP 请求与响应处理、调用上下文、国际化、日志、脱敏、序号和幂等调用。它将这些工作组织为可复用的模型、执行组件及中间件适配，业务应用按需组合，并提供自己的业务逻辑、运行资源和策略。

例如，配置加载使用配置描述和仓库接口，Nacos 实现负责实际读取；HTTP 处理围绕请求上下文、Controller 和统一响应协作；后台任务通过 Trace 作用域把日志与发起方关联。组件的概念、设计关系和应用责任见[设计与应用组成](docs/overview.md)。

在 Wind「周天」项目体系中，**天关**（Wind Security）负责认证与访问控制，**阁道**（Wind Integration）提供外部系统接入与共享业务组件，**璇玑**（Wind Job）负责无注册中心分布式任务调度，**玉衡**（Wind Funds）提供账户与复式记账资金底座，**河鼓**（Wind Socket.IO）提供实时连接路由与 IM 能力，**市楼**（Wind Payment Plugin）适配第三方支付渠道。各项目边界与代际选型路标见 [Wind 项目全景与文档导航](docs/reference/wind-projects.md)。

## 文档

- [快速开始：生成并启动服务，按需组合 Wind 能力](docs/getting-started/quickstart.md)
- [本地启动与调试：IDEA、配置来源与组件前提](docs/getting-started/local-development.md)
- [开发者 Wiki](docs/README.md)
- [设计与应用组成](docs/overview.md)
- [Maven 依赖与版本管理](docs/getting-started/existing-project.md)
- [模块用途与 Maven 坐标](docs/reference/modules.md)
- [常见问题](docs/faq.md)

## 版本要求

本分支版本为 `4.1.0-SNAPSHOT`，使用 JDK 25，基于 Spring Boot 4.1.3。接入 Spring Boot 服务前，先核对应用使用的版本。Wind 模块版本由 `wind-dependencies` BOM 统一管理。[构建配置](pom.xml) · [依赖管理](wind-dependencies/pom.xml)

源码构建、测试与模板发布见[开发与维护](docs/contributing.md)。跨项目组件选择与新旧模块演进路标见 [Wind 项目全景与文档导航](docs/reference/wind-projects.md)。
