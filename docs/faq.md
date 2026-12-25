# Wind 接入常见问题

<a id="transaction-manager"></a>

## 调用编程式事务时提示 `PlatformTransactionManager has not been initialized` 怎么办？

`wind-server` 在 Web 容器启动完成时会自动查找唯一（或标有 `@Primary`）的 `PlatformTransactionManager` 并注入 `SpringProgrammaticTransactions`；没有数据源的纯 HTTP 服务会跳过该步骤正常启动。

若业务代码调用了 `SpringProgrammaticTransactions.required(...)` 或 `requiresNew(...)` 却遇到该错误，请检查启动模块是否已引入 JDBC / ORM 依赖并成功注册了 `PlatformTransactionManager`；存在多个事务管理器时，需为默认管理器标记 `@Primary`。[启动监听器](../wind-server/src/main/java/com/wind/server/configuration/WindServerApplicationStartedEventListener.java)

<a id="generated-readme"></a>

## 为什么新建工程 README 里的链接打不开？

旧版 Maven Archetype 曾将模板的 README 复制到业务工程，其中部分版本保留了指向 `../docs/getting-started/new-service.md` 和 `archetype.properties` 的相对链接。它们指向 Wind 源仓库，复制到业务工程后无法解析。当前创建与启动步骤已合并到[快速开始](getting-started/quickstart.md)，模板版本见 `wind-archetype/archetype.properties`。[Wind Middleware 源仓库](https://github.com/fengwuxp/wind-middleware)

<a id="trace-filter"></a>

## 已经打开追踪开关，为什么响应里没有 Wind-Trace-Id？

先检查容器中是否有名为 `traceFilter` 的 Bean。Wind 模板会扫描 `com.wind` 下的配置类。已有服务只扫描业务包时，需要显式导入 `WebFilterConfiguration`，具体配置见[HTTP 追踪接入](guides/request-tracing.md)。开关 `wind.server.filter.trace-filter.enabled` 在加载该配置类后才起作用。

重启后，给现有接口发送带 `Wind-Trace-Id: demo-42` 的请求，用 `curl -i` 查看响应头，应该能看到相同的值。[过滤器注册](../wind-server/src/main/java/com/wind/server/configuration/WebFilterConfiguration.java)

<a id="nacos-credentials"></a>

## 配置了 Nacos 用户名和密码，为什么启动器还是读不到？

Nacos 客户端在 `ApplicationEnvironmentPreparedEvent` 早期（读取本地 `bootstrap.properties` 之前）初始化，因此将 `spring.cloud.nacos.config.username` 和 `password` 只写在应用配置文件里可能晚于客户端创建。请通过进程环境变量 `SPRING_CLOUD_NACOS_CONFIG_USERNAME` / `SPRING_CLOUD_NACOS_CONFIG_PASSWORD`，或通过 JVM 系统属性（及仅服务账号可读的 Java `@argfile` 参数文件）在启动时传入：

```text
-Dspring.cloud.nacos.config.username=<用户名>
-Dspring.cloud.nacos.config.password=<密码>
```

使用参数文件时，把 `@/run/secrets/nacos-jvm.args` 放在 `java` 命令的 `-jar` 之前，地址和命名空间参数照常保留。绑定通过后，用目标命名空间中的已知配置值检验账号是否有读取权限。[启动器的属性绑定](../wind-config-center/nacos/src/main/java/com/wind/nacos/WindNacosBootstrapRegistryInitializer.java)

<a id="infrastructure-config"></a>

## 阿里云配置已经发布，为什么应用没有读到？

先看启动日志中的 `providers`、`groups`，确认选择了 `ALIBABA_CLOUD`。提供方名称未设置、为空或全空白时会自动探测；当前条件是存在 `com.aliyuncs.IAcsClient`，或进程环境变量 `ALIBABA_CLOUD_ROLE_ARN` 非空白。也可以在启动配置中显式设置 `wind.infrastructure.provider.name=ALIBABA_CLOUD`。

再核对 Data ID：不设置分组时读取 `GLOBAL / wind-alibaba_cloud.properties`；显式设置 `group=GLOBAL` 时读取 `GLOBAL / alibaba_cloud.properties`；设置 `group=APP` 时读取 `APP / {公共前缀}-alibaba_cloud.properties`。公共前缀只读取 `wind.app.infrastructure.config.name`，未设置时取应用名；旧键 `wind.server.middleware.share.name` 已停止读取，需迁移到新键。打开加载器的 DEBUG 日志可以看到具体的 `id` 和 `group`，再与 Nacos 命名空间内已发布的文件核对。[完整选择规则与示例](guides/nacos-config.md#infrastructure-provider)

文件读到了但值不符时，还要检查后续的中间件、APP、APP_SHARE 和扩展配置是否提供了同名属性。不同分组使用相同 Data ID 时，当前 Nacos 属性源可能发生整份替换，前一份独有的属性也可能丢失；需要逐键覆盖时使用不同 Data ID。[覆盖顺序与限制](guides/nacos-config.md#同名属性的覆盖顺序)

<a id="locale-fallback"></a>

## 请求指定了 zh-CN，为什么仍返回英文？

如果中文只写在基础文件 `messages.properties`，而 JVM 默认语言为 `en_US`，Spring 找不到专门的中文资源包时可能先选中 `messages_en_US.properties`。希望基础文件承担默认中文时，设置 `spring.messages.fallback-to-system-locale=false` 后重启。另一种做法是提供 `messages_zh_CN.properties`。再次发送 `Wind-Language: zh-CN`，订单示例应返回 `订单 A-17 已关闭`。[本地资源包示例](guides/i18n.md)

<a id="remote-translation"></a>

## 接口已经能返回英文，怎样确认读到了 Nacos 的译文？

本地与远程使用相同的消息键和译文时，响应内容无法说明消息来源。可以先在测试命名空间设置一条有区别的远程译文，重启后请求，确认响应使用了新内容。[具体示例](guides/i18n.md#remote-messages)

如果仍是本地文案，先查应用连接的命名空间、Data ID，以及容器中是否有 `WindI18nMessageSource`。带参数的查询，以及开启 `always-use-message-format=true` 后的无参数查询，都会使用模板缓存；配置更新不清除已有模板，重启后再测可以避开缓存影响。
