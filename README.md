# Wind Middleware

![Wind](docs/logo.svg)

Wind Middleware 提供 Java 后端服务开发与运行中的公共机制，包括配置加载、HTTP 请求与响应处理、调用上下文、国际化、日志、序号和幂等调用。它将这些工作组织为可复用的模型、执行组件及中间件适配，业务应用按需组合，并提供自己的业务逻辑、运行资源和策略。

例如，配置加载使用配置描述和仓库接口，Nacos 实现负责实际读取；HTTP 处理围绕请求上下文、Controller 和统一响应协作；后台任务通过 Trace 作用域把日志与发起方关联。组件的概念、设计关系和应用责任见[设计与应用组成](docs/overview.md)。

Wind Security 负责身份验证、认证状态和访问控制。Wind Integration 提供共享应用能力与外部系统接入，包括 OSS、KMS、消息、持久层扩展、指标和流程等模块。[三个项目的职责](docs/reference/wind-projects.md)

## 文档

- [快速开始：运行服务并组合认证、资源与支付能力](docs/getting-started/quickstart.md)
- [本地启动与调试：IDEA、配置来源与组件前提](docs/getting-started/local-development.md)
- [开发者 Wiki](docs/README.md)
- [设计与应用组成](docs/overview.md)
- [Maven 依赖与版本管理](docs/getting-started/existing-project.md)
- [模块用途与 Maven 坐标](docs/reference/modules.md)
- [常见问题](docs/faq.md)

## 版本要求

本分支版本为 `4.1.0-SNAPSHOT`，使用 JDK 25，基于 Spring Boot 4.1.3。接入 Spring Boot 服务前，先核对应用使用的版本。Wind 模块版本由 `wind-dependencies` BOM 统一管理。[构建配置](pom.xml) · [依赖管理](wind-dependencies/pom.xml)

源码构建、测试与模板发布见[开发与维护](docs/contributing.md)。组件选择和跨项目接入见 [Wind 项目与文档导航](docs/reference/wind-projects.md)。
