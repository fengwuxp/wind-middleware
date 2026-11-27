# Spring MVC 服务端

一个 HTTP 接口除了执行业务逻辑，还需要读取调用上下文、限制请求、转换错误和组织响应。`wind-server` 将这些处理接入 Spring MVC 的 Filter、Interceptor、Controller AOP 和响应 Advice。应用通过约定的接口提供账号、密钥、审计存储、幂等存储等业务相关信息。

`wind-web` 定义 Web 层共用的类型和工具，包括 `ApiResp`、响应工厂、Trace 过滤器及 HTTP 工具。`wind-server` 在它之上组织 Spring Boot 组件和启动流程。只使用响应类型或 HTTP 工具的项目，可以直接依赖 `wind-web`。需要本文所述服务端装配时，引入 `wind-server`。

## 一次请求的处理过程

请求进入服务后，依次经过 Servlet 过滤器链、Spring MVC 拦截器和控制器。控制器上的方法增强在业务方法调用前后执行，响应 Advice 在返回值写入 HTTP 响应时执行。应用根据需要选择其中的处理。

| 所在阶段 | Wind 在这里处理什么 | 应用提供什么 |
| --- | --- | --- |
| 进入 Servlet 过滤器链 | 绑定请求和 Trace 上下文，执行可选验签、IP 检查或幂等处理 | 哪些路径受保护、可信来源、密钥账户和幂等存储 |
| MVC 定位控制器后 | 可选的 Sentinel 资源检查 | 资源划分、规则和阻断响应 |
| 调用控制器前后 | 向参数注入上下文值，调用业务方法，记录审计内容和幂等结果 | 参数值来源、业务实现、审计存储 |
| 写出返回值 | 同步 HTTP 状态，按规则翻译或脱敏响应字段 | 响应契约、消息资源和字段规则 |
| 发生异常 | 根据异常所在位置生成错误响应并记录日志 | 业务错误码、对外提示和异常处理策略 |

这些阶段使用不同的 Spring 扩展点。配置请求过滤器不会自动启用控制器切点，注册审计存储也不会自动选择要记录的方法。接入时需要同时确定处理范围、数据来源和执行位置。

## 接入与组件装配

本文使用 JDK 25 和 Wind `4.1.0-SNAPSHOT`。先导入 Wind BOM，在服务的启动模块添加依赖。当前版本启动 Web 服务时会查找 `PlatformTransactionManager`，应用需要提供与实际事务资源匹配的事务管理器。[依赖管理](../getting-started/existing-project.md) · [事务管理器要求](../faq.md#transaction-manager)

```xml
<dependency>
    <groupId>com.wind.middleware</groupId>
    <artifactId>wind-server</artifactId>
</dependency>
```

Spring Boot 的自动配置清单只登记了 `WindServerAutoConfiguration` 和 `I18nMessageSourceAutoConfiguration`。前者提供错误属性适配、控制器 AOP 拦截器及部分条件 Bean，后者负责远程国际化消息源。过滤器、异常处理 Advice、响应 Advice 等组件还需要通过组件扫描或 `@Import` 加载。

Wind 模板的启动类会扫描 `com.wind` 包。已有应用可以保留自己的扫描范围，在业务配置包中明确导入需要的组件。例如下面的配置启用请求追踪、Wind 异常处理和响应 HTTP 状态同步。

```java
import com.wind.server.configuration.WebFilterConfiguration;
import com.wind.server.web.exception.DefaultGlobalExceptionHandler;
import com.wind.server.web.restful.HttpResponseStatusAdvice;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@Import({
        WebFilterConfiguration.class,
        DefaultGlobalExceptionHandler.class,
        HttpResponseStatusAdvice.class
})
class WindWebConfiguration {
}
```

应用已有全局异常处理时，可按实际响应约定选择保留自己的处理器，或导入 Wind 的处理器。`WebFilterConfiguration` 使用 Spring MVC 的 `OrderedRequestContextFilter`，适用于 Spring Boot 默认的 MVC 装配。组件的开关在对应配置类已经加载后生效。[自动配置清单](../../wind-server/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports) · [模板启动类](../../wind-archetype/bootstrap/src/main/java/com/wind/archetype/bootstrap/AppApplication.java)

`spring.factories` 还登记了启动事件监听器、配置中心属性加载器和环境处理器。这些入口独立于上述 Advice 的扫描。`wind.server.enabled=false` 只控制 `WindServerAutoConfiguration`，不能关闭所有 Wind 启动行为。[启动入口](../../wind-server/src/main/resources/META-INF/spring.factories)

## 响应与错误的约定

接口用 `ApiResp<T>` 同时携带业务结果和 HTTP 状态。`data` 保存业务数据，`success`、`errorCode` 和 `errorMessage` 表示业务结果，`traceId` 关联这次处理的日志。控制器调用 `RestfulApiRespFactory` 创建返回值，响应 Advice 负责把内部状态写入 HTTP 响应。下面的类放在应用已扫描的业务包中。

```java
import com.wind.server.web.restful.RestfulApiRespFactory;
import com.wind.server.web.supports.ApiResp;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class GreetingController {
    @GetMapping("/greeting")
    public ApiResp<String> greeting(@RequestParam(name = "name", defaultValue = "World") String name) {
        return RestfulApiRespFactory.ok("Hello " + name);
    }
}
```

向 `/greeting?name=Wind` 发送请求，响应的 `data` 为 `Hello Wind`，`success` 为 `true`，`errorCode` 为 `0`。响应还有 `errorMessage` 和 `traceId`，后者取自当前 Trace 上下文。接入请求追踪后可以用同一个 ID 检索服务日志。[请求追踪](request-tracing.md)

| 返回场景 | 工厂方法 | 响应携带的 HTTP 状态 |
| --- | --- | --- |
| 成功 | `ok(data)`、`ok()`、`pagination(page)` | 200 |
| 参数无效 | `badRequest(message)` | 400 |
| 未登录 | `unAuthorized(message)` | 401 |
| 无权访问 | `forBidden(message)` | 403 |
| 资源不存在 | `notFound(message)` | 404 |
| 请求体过大 | `payloadToLarge(message)` | 413 |
| 请求过于频繁 | `toManyRequests(message)` | 429 |
| 业务或系统错误 | `error(message)`、`error(code, message)` | 500 |

表中方法名保持当前 API 的实际拼写。`ApiResp` 内部携带 `HttpStatus`，`HttpResponseStatusAdvice` 在 MVC 写出响应时将它同步到真实 HTTP 状态。直接返回工厂对象时，应一并加载该 Advice，并让方法声明返回 `ApiResp<T>`。方法返回类型会参与 Advice 的匹配。[响应工厂](../../wind-web/src/main/java/com/wind/server/web/restful/RestfulApiRespFactory.java) · [状态同步](../../wind-server/src/main/java/com/wind/server/web/restful/HttpResponseStatusAdvice.java)

### 异常怎样转成响应

`DefaultGlobalExceptionHandler` 处理参数校验和绑定失败、上传失败、资源不存在、数据库访问异常、`BaseException` 及兜底异常。校验错误返回 400，上传超过限制返回 413，资源不存在返回 404。数据库重复键和访问异常使用可国际化的友好消息，响应状态为 500。[消息国际化](i18n.md)

`RestfulApiRespFactory.withThrowable` 会识别认证异常以及 `BaseException`。后者携带 `DefaultExceptionCode` 时，工厂将对应数字代码映射为 HTTP 状态。使用业务自定义 `ExceptionCode` 时，保留业务错误码并返回 HTTP 500。转换其他异常时，错误消息由 `FriendlyExceptionMessageConverter` 处理，应用可通过 `configureFriendlyExceptionMessageConverter` 设置自己的转换器。

Spring Boot 的 `/error` 路径由 `RestfulErrorAttributes` 把错误属性包装成 `ApiResp` 结构。它由 `WindServerAutoConfiguration` 创建。MVC 异常 Advice、过滤器内的异常处理和 `/error` 各有自己的触发位置，排查时应同时观察 HTTP 状态、响应中的 `errorCode` 和 `traceId`。[异常处理器](../../wind-server/src/main/java/com/wind/server/web/exception/DefaultGlobalExceptionHandler.java) · [错误属性适配](../../wind-server/src/main/java/com/wind/server/web/exception/RestfulErrorAttributes.java)

## 控制器调用中的上下文与审计

当控制器需要使用当前账号或其他调用上下文时，参数注入器在方法调用前填充值。方法返回后，审计记录器可以读取参数和业务结果，幂等过滤器也可以复用保存的结果。这些能力共用一次控制器拦截，应用通过接口分别提供具体实现。

需要在应用配置中指定切点范围，例如应用的控制器位于 `com.example.demo.web` 及其子包时，设置下面的属性。

```properties
wind.server.controller-method-aspect.expression=execution(* com.example.demo.web..*.*(..))
```

实际切点还要求目标类有 `@Controller` 或 `@RestController`，方法带有 `@RequestMapping`、`@GetMapping`、`@PostMapping`、`@PutMapping`、`@PatchMapping` 或 `@DeleteMapping`。仅有 `controller-method-aspect.enabled=true` 时会创建拦截器，Advisor 还需要上面的 `expression`。

调用顺序是先执行所有 `MethodParameterInjector`，再调用控制器，随后尝试记录审计日志并把成功结果放入当前请求属性，供 HTTP 幂等过滤器保存。发生异常时，拦截器记录异常、标记已经输出的错误日志，再把异常向上抛出。[拦截器实现](../../wind-server/src/main/java/com/wind/server/aop/WindControllerMethodInterceptor.java)

### 从应用上下文注入参数

应用提供一个 `ContextVariableProvider` Bean，返回当前调用可用的变量。注册 `ContextAnnotationMethodParameterInjector` 后，Controller 参数或请求对象字段上的 `@ContextVariable` 才会被处理。下面的方法放在应用配置类中，包名改成实际请求对象所在包。

```java
import com.wind.context.injection.ContextAnnotationMethodParameterInjector;
import com.wind.context.injection.ContextVariableProvider;
import com.wind.context.injection.MethodParameterInjector;
import org.springframework.context.annotation.Bean;
import java.util.Set;

@Bean
MethodParameterInjector requestParameterInjector(ContextVariableProvider provider) {
    return new ContextAnnotationMethodParameterInjector(
            provider, Set.of("com.example.demo"));
}
```

`@ContextVariable(name = "operatorId")` 从提供者返回的 Map 中取值，`expression` 可以使用表达式计算值。`override` 默认是 `true`，会覆盖原有值。设成 `false` 时只填充空值。提供者的数据来自应用选定的上下文。登录用户、租户、权限等信息由认证和业务模块建立，再通过这一接口接入。[参数注入实现](../../context-variable/injection/src/main/java/com/wind/context/injection/ContextAnnotationMethodParameterInjector.java) · [注解定义](../../context-variable/annotations/src/main/java/com/wind/context/variable/annotations/ContextVariable.java)

### 接入审计记录

应用实现并注册 `AuditLogRecorder`，其 `write(AuditLogContent, Throwable)` 决定日志写到哪里。容器里有该 Bean 且没有自定义 `ScriptAuditLogRecorder` 时，Wind 会创建 `WebAuditLogRecorder`。在命中上述切点的控制器方法上添加 `@AuditLog`，`value` 填写操作描述。它还可以保存 `group`、`operation`、`resourceType`、`resourceId` 和 `remark`。

审计表达式可以访问方法参数、返回值和请求属性。Web 记录器将 `ApiResp` 的 `data` 作为解析后的业务返回值。成功和异常路径都会尝试记录，最终持久化、失败处理以及业务操作与记录之间的事务关系由 `AuditLogRecorder` 实现决定。[审计注解](../../wind-script/src/main/java/com/wind/script/auditlog/AuditLog.java) · [Web 审计适配](../../wind-server/src/main/java/com/wind/server/logging/WebAuditLogRecorder.java)

## 在业务执行前控制请求

进入业务方法前，过滤器可以直接拒绝请求、返回已有的幂等结果，或继续交给 MVC。请求上下文先于 Trace，验签、IP 访问控制和幂等逻辑可使用前面建立的请求信息。下表列出各项处理的接入条件。

| 过滤器 | 默认与接入条件 | 主要作用 |
| --- | --- | --- |
| 请求上下文、`TraceFilter` | 加载配置类后默认开启，随 `trace-filter.enabled` 一起控制 | 绑定请求上下文、生成或沿用 traceId |
| `IndexHtmlResourcesFilter` | `index-html-filter.enabled=true`，并提供名为 `webIndexHtmlStaticResourceLoader` 的 `Function<String, byte[]>` Bean | 从指定加载器读取 `/index.html` 和静态资源，默认处理 `/web/` 前缀的前端路由 |
| `HttpRequestIdempotentFilter` | 当前注册条件为 `request-idempotent-filter.enabled=false`，且有 `WindIdempotentKeyStorage` Bean | 按 `Wind-Idempotent-Key` 回放已保存的响应，使用条件见下文 |
| `RequestSignFilter` | 由应用手工创建并注册 | 按请求头验签，从应用提供者加载密钥账户 |
| `IpAccessControlFilter` | 由应用手工创建并注册 | 按应用提供的白名单、黑名单和来源 IP 决定是否放行 |

表中的开关都位于 `wind.server.filter` 前缀下。幂等过滤器当前确实使用 `havingValue=false`，配置 `true` 或省略该项都不会触发这条注册逻辑。它还依赖已经初始化的 `WindIdempotentKeyStorage`，以及控制器拦截器保存的响应结果。[过滤器装配与顺序](../../wind-server/src/main/java/com/wind/server/configuration/WebFilterConfiguration.java) · [幂等过滤器](../../wind-server/src/main/java/com/wind/server/web/filters/HttpRequestIdempotentFilter.java)

幂等过滤器直接用请求头值加固定前缀作为存储键，未区分用户、接口和请求内容；命中后会跳过后续过滤链。接入时，应先完成身份认证和本次访问权限校验，再由受信入口按主体、接口生成隔离的键，并检查同键请求的内容是否一致。当前自动注册不会完成这些步骤，未满足条件时应保持未注册状态，避免跨用户或接口回放结果。

执行过程为“检查记录 → 执行业务 → 保存结果”，自身没有原子占用，并发同键请求可能同时进入业务。下单、支付等操作仍需用业务唯一约束、条件更新和事务保护状态；结果存储还需按应用要求处理有效期、故障和多实例共享。[幂等执行实现](../../wind-idempotent/src/main/java/com/wind/middleware/idempotent/WindIdempotentExecuteUtils.java)

验签过滤器的 `ApiSecretAccountProvider` 根据 accessId 和 secretVersion 返回密钥账户，过滤器使用其中的算法和密钥校验请求。默认时间戳窗口为五分钟，OPTIONS 请求和显式配置的忽略路径直接放行。应用通过 `FilterRegistrationBean` 或自己的 Spring Security 过滤器链注册实例时，应确定 URL 范围和顺序。`wind.server.api-signature` 中的属性不会自行创建这个过滤器。[验签过滤器](../../wind-server/src/main/java/com/wind/server/web/security/RequestSignFilter.java)

IP 过滤器读取前置过滤器写入的 `requestSourceIp` 请求属性，可以接收固定配置或按请求返回配置的函数。默认非严格模式下，来源 IP 缺失时放行。严格模式会拒绝缺失或非法的 IP，但不校验地址来源是否可信。注册时应排在来源 IP 写入之后。当前实现配置了名单后会检查黑名单，再要求匹配白名单。[IP 访问控制实现](../../wind-server/src/main/java/com/wind/server/web/security/IpAccessControlFilter.java)

默认 `TraceFilter` 优先读取 `X-Envoy-External-Address`、`X-Forwarded-For` 等代理头，再取连接地址。用于 IP 访问控制时，可信代理须清洗并重写这些头，服务入口也须限制绕过代理的直连请求，否则客户端可以伪造白名单地址。[来源地址解析](../../wind-web/src/main/java/com/wind/web/trace/TraceFilter.java)

账号认证、登录态和访问权限规则由应用接入的 Security 模块配置。这里提供的过滤器和上下文接口由相应模块组合使用，密钥、对象存储等外部服务的 provider 由 Integration 模块或应用实现提供。

### 根据接口资源限流

`wind-server` 对 `wind-sentinel` 的依赖是 optional。使用 `SentinelWebInterceptor` 时，在应用中显式引入 `com.wind.middleware:wind-sentinel`，再通过 `WebMvcConfigurer` 注册拦截器。

下面把 `/api/orders/**` 下的请求归到 `orders-api` 这个 Sentinel 资源。规则中的资源名称需要与它一致，`appName` 按实际应用设置。

```java
import com.wind.sentinel.SentinelResourceBuilder;
import com.wind.server.flow.SentinelWebInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
class OrderFlowConfiguration implements WebMvcConfigurer {
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        var interceptor = SentinelWebInterceptor.defaults(request ->
                SentinelResourceBuilder.httpApi()
                        .urlPattern("orders-api")
                        .appName("wind-demo")
                        .build());
        registry.addInterceptor(interceptor).addPathPatterns("/api/orders/**");
    }
}
```

拦截器在请求前创建 Sentinel Entry，请求结束后退出 Entry 和 Context。被规则阻断时，默认返回 HTTP 429 和 `ApiResp` 结构。可通过 `SentinelBlockExceptionHandler` 自定义响应。上例将 `/api/orders/**` 下的请求计入 `orders-api`，规则中的 `resource` 必须使用同一名称。按[配置中心的限流示例](nacos-config.md#sentinel-规则的存放和加载)发布规则并注册数据源后，阈值才会参与判断。[HTTP 拦截器](../../wind-server/src/main/java/com/wind/server/flow/SentinelWebInterceptor.java) · [规则订阅](../../wind-sentinel/src/main/java/com/wind/sentinel/ConfigCenterSentinelDataSource.java)

## 响应写出前处理敏感字段

需要在返回给客户端前隐藏部分字段时，加载 `ObjectMaskingResponseBodyAdvice`，并注册相应的脱敏规则。它处理 `ApiResp.data`，也可以处理已注册规则的直接返回对象。下面的示例规则将手机号的第 4 到第 7 位替换为星号。

```java
import com.wind.mask.MaskRuleGroup;
import com.wind.mask.masker.StringRangMasker;
import com.wind.server.web.security.ObjectMaskingResponseBodyAdvice;
import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@Import(ObjectMaskingResponseBodyAdvice.class)
class ResponseMaskConfiguration {
    @PostConstruct
    void registerMaskRules() {
        var rule = MaskRuleGroup.builder()
                .form(CustomerView.class)
                .of("phone", StringRangMasker.phone())
                .last();
        ObjectMaskingResponseBodyAdvice.RESPONSE_BODY_REGISTRY.registerRule(rule);
    }
}

class CustomerView {
    public String phone = "13812345678";
}
```

响应 `ApiResp<CustomerView>` 中的 `phone` 应为 `138****5678`。应用已经扫描或导入该 Advice 时，只需在初始化阶段注册规则，保持一个响应脱敏 Advice 实例。也可以用 `@Sensitive` 标记类型和字段，并提供具有公开无参构造方法的 `WindMasker` 实现。

当前 Advice 会原地修改返回对象。将对象放进响应前，需要考虑它是否还被缓存或其他业务逻辑持有。注解、规则注册和 JSON 文本的脱敏能力位于 `object-mask` 模块，HTTP Advice 在响应输出时调用它。[响应脱敏实现](../../wind-server/src/main/java/com/wind/server/web/security/ObjectMaskingResponseBodyAdvice.java) · [对象脱敏实现](../../object-mask/src/main/java/com/wind/mask/ObjectDataMasker.java)

## 启动初始化与服务运行

需要在服务启动后加载业务字典或初始化数据时，将 `SystemInitializer` 实现注册为 Spring Bean。`shouldInitialize()` 决定本次是否执行，默认返回 `true`。`getOrder()` 决定执行顺序，默认是 `0`，值小的先执行。

`WindServerApplicationStartedEventListener` 在 Web 应用的 `ApplicationStartedEvent` 中先初始化国际化辅助类和幂等存储，再进入系统初始化。它先通过容器取得 `PlatformTransactionManager`，配置编程式事务工具，然后按顺序调用各个 `SystemInitializer`。

事务管理器查找失败会中断启动。单个初始化器的 `initialize()` 抛出异常时，监听器会记录异常并继续后续初始化器。`shouldInitialize()` 抛出异常时会终止这一轮初始化循环，并由外层记录错误。当前执行入口由进程内静态标记控制一次，因此初始化器应自行根据持久化状态判断要完成的工作。需要原子提交的初始化逻辑，应在实现中定义业务事务。[初始化接口](../../wind-server/src/main/java/com/wind/server/initialization/SystemInitializer.java) · [启动执行顺序](../../wind-server/src/main/java/com/wind/server/configuration/WindServerApplicationStartedEventListener.java)

### 查询实际运行的构件

需要排查某个服务实际部署了哪版 Wind 构件时，加载 `JarGitInfosEndpoint`。已有应用可以在配置类上加 `@Import(JarGitInfosEndpoint.class)`，类型的全名为 `com.wind.server.endpoint.JarGitInfosEndpoint`。然后把 `gitinfos` 加到现有 Actuator Web 暴露列表中，例如 `management.endpoints.web.exposure.include=health,info,gitinfos`。

使用默认 Actuator 路径时，请求 `/actuator/gitinfos/wind-server` 会读取 classpath 中的 `META-INF/wind-server/git.properties`。响应包含构建时写入的 Git 分支、提交和版本属性。Wind 的 `发布版本` Maven profile 会生成这些文件。用其他方式构建的 JAR，需要确认包内实际包含该资源。端点的访问权限由应用的管理端口和 Security 配置控制。[构建信息端点](../../wind-server/src/main/java/com/wind/server/endpoint/JarGitInfosEndpoint.java) · [构建 profile](../../pom.xml)

### 参与停机与服务器配置

启用停机标记健康指标后，指标每三秒检查 `/tmp/8899` 是否存在，存在时报告 DOWN。仓库的 Kubernetes 模板使用 `/actuator/health/readiness` 探针，需将该指标加入 readiness 组：

```properties
wind.server.health.graceful-shutdown.enabled=true
management.endpoint.health.probes.enabled=true
management.endpoint.health.group.readiness.include=readinessState,gracefulShutdown
```

已有 readiness 成员时，在原列表中追加 `gracefulShutdown`。部署前在测试环境创建标记，确认实际探针返回 DOWN、实例退出就绪状态；删除标记后应恢复。停机流程还需预留指标检查、探针失败判定和路由更新的时间，再排空请求并退出进程。[健康指标](../../wind-server/src/main/java/com/wind/server/actuator/health/GracefulShutdownHealthIndicator.java) · [Kubernetes 探针](../../k8s/app.yaml)

需要选择 Tomcat NIO2 时，明确加载 `WindWebServerFactoryCustomizer` 并设置 `wind.server.tomcat.http1-nio2.enabled=true`。[Tomcat 配置](../../wind-server/src/main/java/com/wind/server/configuration/WindWebServerFactoryCustomizer.java)

## 配置参考

下面的默认值描述属性未设置时的条件行为。需要扫描或导入的类，仍须先完成装配。

| 配置键 | 类型与默认值 | 作用范围 |
| --- | --- | --- |
| `wind.server.enabled` | Boolean，默认 `true` | `WindServerAutoConfiguration` |
| `wind.server.enabled-global-exception` | Boolean，默认 `true` | `DefaultGlobalExceptionHandler` |
| `wind.server.http-status.advice.enabled` | Boolean，默认 `true` | `HttpResponseStatusAdvice` |
| `wind.server.object-mask.advice.enabled` | Boolean，默认 `true` | `ObjectMaskingResponseBodyAdvice` |
| `wind.server.controller-method-aspect.enabled` | Boolean，默认 `true` | 控制器方法拦截器 |
| `wind.server.controller-method-aspect.expression` | String，无默认值 | Controller 切点表达式，提供后创建 Advisor |
| `wind.server.filter.trace-filter.enabled` | Boolean，默认 `true` | 请求上下文和 Trace 过滤器 |
| `wind.server.filter.index-html-filter.enabled` | Boolean，默认关闭 | 配合资源加载器启用静态资源过滤器 |
| `wind.server.filter.request-idempotent-filter.enabled` | Boolean，未设置时不注册 | 当前实现仅 `false` 且存在存储 Bean 时注册 |
| `wind.server.health.graceful-shutdown.enabled` | Boolean，默认关闭 | 创建停机标记健康指标 |
| `wind.server.tomcat.http1-nio2.enabled` | 开关，未设置时关闭 | 加载 `WindWebServerFactoryCustomizer` 后选择 Tomcat NIO2 协议 |

`WindServerProperties` 还定义了 `wind.server.api-signature` 属性组。创建该组后，`header-prefix` 默认是 `Wind`，`ignore-patterns` 是空的 String 集合，`access-id`、`secret-key`、`secret-version` 和 `signer` 均没有默认值。其中 `signer` 的 Java 类型是 `ApiSignAlgorithm`。这些值供应用装配签名组件时使用。[属性定义](../../wind-server/src/main/java/com/wind/server/configuration/WindServerProperties.java)

配置中心、国际化和日志各自的完整设置见 [Nacos](nacos-config.md)、[接口国际化](i18n.md)、[请求追踪](request-tracing.md)和 [Kafka 日志](kafka-logging.md)。框架介绍见语雀 [Wind 一个企业级开发框架](https://www.yuque.com/suiyuerufeng-akjad/wind/uo9kf5s1277vi3cg)与 [Features](https://www.yuque.com/suiyuerufeng-akjad/wind/frg18n25vz07swqu)。
