# Wind Middleware 开发者 Wiki

准备创建服务，从[快速开始](getting-started/quickstart.md)进入；已有项目按[Maven 接入](getting-started/existing-project.md)选择依赖。需要先理解框架时，阅读[设计与应用组成](overview.md)和[项目分工](reference/wind-projects.md)。

## 入门

- [快速开始](getting-started/quickstart.md) — 生成工程、配置启动环境，接入 Nacos 和日志，再按需组合其他 Wind 项目。
- [Maven 依赖与版本管理](getting-started/existing-project.md) — 在现有项目中导入 BOM、添加组件依赖并调用 API。

## 功能指南

| 功能 | 内容 |
| --- | --- |
| [服务端接入](guides/web-server.md) | 一次 HTTP 请求的处理流程、响应契约、控制器增强与扩展职责 |
| [从配置中心加载配置启动应用](guides/nacos-config.md) | 配置模型、提供方选择、命名与共享、加载顺序、订阅与凭据 |
| [请求追踪](guides/request-tracing.md) | HTTP 请求头、日志中的 traceId、线程池传播与下游调用 |
| [国际化](guides/i18n.md) | 按请求语言查找消息，使用本地资源包或 Nacos 译文 |
| [Kafka 日志](guides/kafka-logging.md) | 配置 Logback，将日志写入文件和 Kafka topic |
| [支付渠道接入](guides/payment-plugin.md) | 组合 Payment Plugin，选择商户与场景，接通支付请求和结果处理 |

## 查询与维护

- [常见问题](faq.md) — 启动失败、配置未加载、追踪头缺失及译文异常的排查。
- [模块参考](reference/modules.md) — 按用途查找 Maven 依赖和源码。
- [开发与维护](contributing.md) — 从源码构建、运行测试、发布模板和维护文档。
- [源码加载工具](contributing.md#source-code-loading) — 为代码生成读取 Java 语法树。
- [镜像与 Kubernetes 示例](contributing.md#container-deployment) — 查找部署模板和基础镜像要求。
