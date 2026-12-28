# Spring MVC 服务端

一个 HTTP 接口除了执行业务逻辑，还需要读取调用上下文、限制请求、转换错误和组织响应。`wind-server` 将这些处理接入 Spring MVC 的 Filter、Interceptor、Controller AOP 和响应 Advice。应用通过约定的接口提供账号、密钥、审计存储、幂等存储等业务相关信息。

`wind-web` 定义 Web 层共用的类型和工具，包括 `ApiResp`、响应工厂、Trace 过滤器及 HTTP 工具。`wind-server` 在它之上组织 Spring Boot 组件和启动流程。只使用响应类型或 HTTP 工具的项目，可以直接依赖 `wind-web`。需要本文所述服务端装配时，引入 `wind-server`。

[装配组件](#接入与组件装配) · [响应与异常](#响应与错误的约定) · [参数与审计](#控制器调用中的上下文与审计) · [过滤器](#在业务执行前控制请求) · [HTTP 幂等](#http-幂等过滤器的接入条件) · [上传校验](#校验上传文件类型与后缀) · [响应脱敏](#响应写出前处理敏感字段) · [启动与停机](#启动初始化与服务运行) · [配置参考](#配置参考)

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

本文使用 JDK 25 和 Wind `4.1.0-SNAPSHOT`。先导入 Wind BOM，在服务的启动模块添加依赖。若应用使用数据库事务或调用 `SpringProgrammaticTransactions`，需在容器中提供匹配的 `PlatformTransactionManager`（无事务资源的纯 Web 服务可直接启动）。[依赖管理](../getting-started/existing-project.md) · [事务管理器装配](../faq.md#transaction-manager)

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

接口用 `ApiResp<T>` 同时携带业务结果和 HTTP 状态。`data` 保存业务数据，`success`、`errorCode` 和 `errorMessage` 表示业务结果，`traceId` 取自当前 Trace 上下文。控制器调用 `RestfulApiRespFactory` 创建返回值，响应 Advice 负责把内部状态写入 HTTP 响应。下面的类放在应用已扫描的业务包中。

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

向 `/greeting?name=Wind` 发送请求，响应的 `data` 为 `Hello Wind`，`success` 为 `true`，`errorCode` 为 `0`。启用 [`TraceFilter`](request-tracing.md#接入-spring-mvc-服务) 后，本例响应体的 `traceId` 与响应头 `Wind-Trace-Id` 一致。

示例方法本身没有写日志。要按这个 ID 查找服务日志，需显式引入与 `wind-server` 同批的 `wind-logging`，在 [Logback 输出格式](request-tracing.md#在日志里显示-traceid)中加入 `%X{__traceId__}`，并在请求的 Trace 作用域内写出日志。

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

控制器需要知道“谁在操作”，审计需要留下“做了什么、结果怎样”。参数注入器把应用已建立的可信上下文写入参数，审计记录器在调用后用参数与结果生成操作记录。它们共用控制器 AOP，但身份来源和记录去向由应用提供；注解本身不认证用户，也不保存审计记录。

### 启用控制器增强

在应用配置中指定切点，例如控制器位于 `com.example.demo.web` 及其子包时：

```properties
wind.server.controller-method-aspect.expression=execution(* com.example.demo.web..*.*(..))
```

实际切点还要求目标类有 `@Controller` 或 `@RestController`，方法带有 `@RequestMapping`、`@GetMapping`、`@PostMapping`、`@PutMapping`、`@PatchMapping` 或 `@DeleteMapping`。`controller-method-aspect.enabled` 默认开启拦截器，但 Advisor 还需要上面的 `expression`。保留方法参数名的编译选项 `-parameters`，让审计表达式能按 Java 参数名取值。

执行顺序为：所有 `MethodParameterInjector` 注入参数 → 控制器方法 → 审计记录 → 把返回值保存到当前请求属性，供 HTTP 幂等过滤器使用。控制器异常会被记录并继续向外抛出。注入在这段异常捕获之前执行，注入失败不会调用控制器，也不会进入这里的审计逻辑。[控制器拦截器](../../wind-server/src/main/java/com/wind/server/aop/WindControllerMethodInterceptor.java)

### 从可信上下文生成一次提交预览

下面用一个只返回预览文本的接口演示，不执行订单变更。应用已经完成认证，`HttpServletRequest.getUserPrincipal()` 返回当前主体；客户端提交的操作者字段不能替代它。已有 `ContextVariableProvider` 时，在现有提供者中补充变量，不再重复创建同类 Bean。

在应用的 `src/main/java/com/example/demo/web/ControllerContextConfiguration.java` 中注册变量提供者、注入器与审计记录器。示例日志只记录操作名和记录器是否收到异常。正文和备注可能含用户名或异常消息，留在本地调试时查看。需要持久保存审计记录时，应用可用数据库或其他存储实现 `AuditLogRecorder.write(...)`。[日志脱敏约定](../development/logging.md#脱敏覆盖实际输出不只覆盖模板)

```java
package com.example.demo.web;

import com.wind.common.exception.BaseException;
import com.wind.context.injection.ContextAnnotationMethodParameterInjector;
import com.wind.context.injection.ContextVariableProvider;
import com.wind.context.injection.MethodParameterInjector;
import com.wind.script.auditlog.AuditLogRecorder;
import com.wind.web.util.HttpServletRequestUtils;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;
import java.util.Set;

@Configuration(proxyBeanMethods = false)
public class ControllerContextConfiguration {
    @Bean
    ContextVariableProvider currentOperatorVariables() {
        return () -> {
            var principal = HttpServletRequestUtils.requireContextRequest().getUserPrincipal();
            if (principal == null) {
                throw BaseException.common("缺少已认证主体");
            }
            return Map.of("operatorName", principal.getName());
        };
    }

    @Bean
    MethodParameterInjector requestParameterInjector(ContextVariableProvider provider) {
        return new ContextAnnotationMethodParameterInjector(provider, Set.of("com.example.demo.web"));
    }

    @Bean
    AuditLogRecorder auditLogRecorder() {
        var logger = LoggerFactory.getLogger("example.audit");
        return (content, throwable) -> logger.info("审计 operation = {}, hasException = {}",
                content.getOperation(), throwable != null);
    }
}
```

同目录创建 `ContextPreviewController.java`：

```java
package com.example.demo.web;

import com.wind.context.variable.annotations.ContextVariable;
import com.wind.script.auditlog.AuditLog;
import com.wind.server.web.restful.RestfulApiRespFactory;
import com.wind.server.web.supports.ApiResp;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ContextPreviewController {
    @PostMapping("/api/context-preview")
    @AuditLog(value = "预览订单 {#request.orderNo}，操作者 {#request.operatorName}",
            group = "EXAMPLE", operation = "PREVIEW", resourceType = "ORDER",
            resourceId = "#request.orderNo", remark = "显示名称 {#request.displayName}")
    public ApiResp<String> preview(@RequestBody PreviewRequest request) {
        return RestfulApiRespFactory.ok(request.getOperatorName() + ":" + request.getOrderNo());
    }

    public static class PreviewRequest {
        private String orderNo;
        @ContextVariable(name = "operatorName")
        private String operatorName;
        @ContextVariable(expression = "#operatorName", override = false)
        private String displayName;

        public String getOrderNo() { return orderNo; }
        public void setOrderNo(String orderNo) { this.orderNo = orderNo; }
        public String getOperatorName() { return operatorName; }
        public void setOperatorName(String operatorName) { this.operatorName = operatorName; }
        public String getDisplayName() { return displayName; }
        public void setDisplayName(String displayName) { this.displayName = displayName; }
    }
}
```

带着应用已经取得的登录凭证，向 `POST /api/context-preview` 提交以下 JSON：

```json
{"orderNo":"A-17","operatorName":"client-value","displayName":"页面显示名"}
```

假设已认证主体是 `alice`，响应的 `data` 应为 `alice:A-17`。示例记录器输出 `审计 operation = PREVIEW, hasException = false`。业务方法返回后，[审计写入也可能失败](#审计记录如何形成和保存)，因此不能仅凭 `hasException` 判断业务结果。

在本地记录器的 `logger.info` 处打断点，查看 `content.getLog()` 和 `content.getRemark()`。按上面的 JSON 提交时，正文应为“预览订单 A-17，操作者 alice”，备注应为“显示名称 页面显示名”。去掉 `displayName` 再提交，正文不变，备注应为“显示名称 alice”。`override = false` 保留客户端提供的显示名，操作者始终取自登录身份。

本例在 Spring MVC 完成参数绑定后进入 AOP。需要注入的字段不能依赖此前的 `@Valid` 或 `@Validated` 先验证出可信值；认证和上下文缺失由提供者处理，注入后的业务约束在实际使用处检查。

### 注解与可注入范围

注解也可以直接放在简单类型的方法参数上，不必先创建 DTO。将下面的方法放进前面的 Controller，并导入 `org.springframework.web.bind.annotation.RequestParam`。Spring 先接收可选请求参数，随后注入器用已认证主体覆盖它。

```java
@PostMapping("/api/operator-preview")
public ApiResp<String> operatorPreview(
        @RequestParam(name = "operatorName", required = false)
        @ContextVariable(name = "operatorName") String operatorName) {
    return RestfulApiRespFactory.ok(operatorName);
}
```

| 声明 | 取值与默认行为 |
| --- | --- |
| `@ContextVariable(name="operatorName")` | 从提供者 Map 按名称读取；同时设置 name 与 expression 时优先 name |
| `@ContextVariable(expression="#age > 22")` | 执行表达式，结果类型须与目标字段一致；这里需要 Boolean/boolean |
| `override=true` | 默认覆盖原值；来源没有该变量时也可能写入 null |
| `override=false` | 只有原值为 null 才写入，空字符串或已有默认值都会保留 |
| `@ContextUserId`、`@ContextTenantId`、`@ContextUserNme` | 分别使用 `ContextVariableNames.USER_ID`、`TENANT_ID`、`USER_NAME`，默认覆盖；用户名注解当前拼写为 `ContextUserNme` |
| `@ContextRequestIp` | 使用 `ContextVariableNames.REQUEST_IP`，默认 `override=false`；来源 IP 仍须经过可信代理处理 |

组合注解只是预先指定 Map 键和覆盖方式，提供者仍需放入对应常量键的值。普通 DTO 参数按配置的类名前缀匹配，直接注入其带注解的成员字段；支持简单类型参数、对象数组和带具体元素类型的 Collection 参数，但不递归填充任意嵌套对象。数组和集合元素当前没有经过同样的包前缀判断，不能把这个匹配器当作所有输入的隔离边界。

注入器不自动创建 null 的 DTO 或集合元素，也不做字符串到数字等类型转换。使用可写字段和匹配类型的值，避免对未初始化对象或不可变数据结构期待自动补齐。字段赋值仍由反射执行，失败会终止本次调用。[注解与注入实现](../../context-variable/injection/src/main/java/com/wind/context/injection/ContextAnnotationMethodParameterInjector.java)

### 审计记录如何形成和保存

审计用于追查操作轨迹；可检索的历史、管理界面和数据恢复能力还需要应用自己的存储及业务实现。容器中有 `AuditLogRecorder` Bean、且没有自定义 `ScriptAuditLogRecorder` 时，Wind 创建 `WebAuditLogRecorder`，处理命中切点的方法上的 `@AuditLog`。

| 注解项 | 内容与表达式方式 |
| --- | --- |
| `value` | 操作正文，不能为空；模板片段写为 `{#request.orderNo}` |
| `remark` | 同样使用模板语法；留空时取上下文的 `AUDIT_LOG_REMARK` |
| `group` | 分组，默认 `default` |
| `operation` | 操作名称，如 `CREATE` 或 `PREVIEW` |
| `resourceType` | 资源种类，如 `ORDER`；当前生成器写入 `AuditLogContent.type`，`resourceType` 字段没有填入，存储端应按实际字段读取 |
| `resourceId` | 直接 SpEL，如 `#request.orderNo` 或 `#resolveResult.id`，不加模板大括号；结果需实际具有对应字段 |

模板可读取方法参数名、`#args` 参数数组、`#result` 原始返回值、`#resolveResult` 解析后的业务结果，以及请求属性。对于 `ApiResp<T>`，`#result` 是包装对象，`#resolveResult` 是它的 `data`；返回 `ApiResp<Void>` 时不能读取不存在的业务 ID。Web 记录器复制请求属性并加入 `User-Agent`，不会自动合并全部 Trace 变量；也不要据此假定 `AuditLogContent.getRequestUserAgent()` 一定有值，它读取的键是 `userAgent`。

当前无参数方法不会加入 `args/result/resolveResult` 这些表达式变量；返回 null 时不加入结果变量。方法参数名与请求属性重名时，参数值覆盖请求属性。按参数名引用参数需要 `-parameters`；本例的 `#request` 因此与编译选项有关。

成功路径的模板求值失败会记录错误并得到空正文；资源 ID 求值失败得到 null。异常路径的正文及显式备注使用异常消息，缺少消息时为 `Unknown Error`，不会继续按成功模板解释。

`AuditLogRecorder.write` 在当前线程同步调用。存储抛错可能发生在业务方法已经完成之后，使调用转入异常路径并再次尝试记录；它不保证与业务事务一起提交。记录器需要明确自己的事务和失败处理，若自行异步化，还要处理参数与结果对象的引用和生命周期，当前内容对象不提供深拷贝快照。[审计内容生成](../../wind-script/src/main/java/com/wind/script/auditlog/ScriptAuditLogRecorder.java) · [Web 审计适配](../../wind-server/src/main/java/com/wind/server/logging/WebAuditLogRecorder.java)

## 在业务执行前控制请求

进入业务方法前，过滤器可以直接拒绝请求、返回已有的幂等结果，或继续交给 MVC。请求上下文先于 Trace，验签、IP 访问控制和幂等逻辑可使用前面建立的请求信息。下表列出各项处理的接入条件。

| 过滤器 | 默认与接入条件 | 主要作用 |
| --- | --- | --- |
| 请求上下文、`TraceFilter` | 加载配置类后默认开启，随 `trace-filter.enabled` 一起控制 | 绑定请求上下文、生成或沿用 traceId |
| `IndexHtmlResourcesFilter` | `index-html-filter.enabled=true`，并提供名为 `webIndexHtmlStaticResourceLoader` 的 `Function<String, byte[]>` Bean | 从指定加载器读取 `/index.html` 和静态资源，默认处理 `/web/` 前缀的前端路由 |
| `HttpRequestIdempotentFilter` | `request-idempotent-filter.enabled=false` 且有 `WindIdempotentKeyStorage` Bean 时注册 | 命中后跳过后续过滤链。启用前确认已完成授权、键隔离与结果捕获，见[HTTP 回放条件](#http-幂等过滤器的接入条件) |
| `RequestSignFilter` | 由应用手工创建并注册 | 按请求头验签，从应用提供者加载密钥账户 |
| `IpAccessControlFilter` | 由应用手工创建并注册 | 按应用提供的白名单、黑名单和来源 IP 决定是否放行 |

### 重试请求与已完成结果的复用

重复提交、消息重复投递和超时重试都可能再次触发同一项业务操作。`wind-idempotent` 提供“查执行记录 → 未完成则执行 → 保存结果；已完成则返回历史结果”的通用包装。它可以在业务方法中使用，HTTP 过滤器只是其中一个调用入口。

独立使用时添加 `com.wind.middleware:wind-idempotent`。应用先实现 `WindIdempotentKeyStorage`，再在启动阶段调用 `WindIdempotentExecuteUtils.configureStorage(storage)`。Web 应用的启动监听器会查找这个存储 Bean 并配置工具；未找到时不会初始化存储，直接调用工具会报 `WindIdempotentKeyStorage uninitialized`。

| 存储操作 | 需要保证的语义 |
| --- | --- |
| `save(key, value)` | 保存已完成标记及结果；void 操作也需要保存，结果可以为 null |
| `checkExistsAndGetValue(key)` | 尚未完成时返回 null；已经完成时返回 `WindIdempotentValueWrapper`，即使包装中的结果为 null |
| `exists(key)` | 表示该操作已经完成，供 Runnable 路径判断 |

`WindIdempotentValueWrapper.empty()` 可表示已经完成但没有返回值。需要序列化结果时，可选 `KryoWindIdempotentValueWrapper.asText()` 与 `of(...)`，由存储实现负责保存和恢复；它们不提供过期、跨节点共享或事务控制。内存 Map 适合本地说明调用过程，不能作为重启、多实例或并发完成的证明。

下面是可独立运行的完整示例，保存为 `src/test/java/com/example/demo/web/IdempotentExample.java`。本地 Map 仅演示单进程中的顺序调用，不用于并发、进程重启或多实例。Web 应用已有存储 Bean 和启动初始化时，不要再照此例替换全局存储。

```java
package com.example.demo.web;

import com.wind.middleware.idempotent.KryoWindIdempotentValueWrapper;
import com.wind.middleware.idempotent.WindIdempotentExecuteUtils;
import com.wind.middleware.idempotent.WindIdempotentKeyStorage;
import com.wind.middleware.idempotent.WindIdempotentMethodInvoker;
import com.wind.middleware.idempotent.WindIdempotentValueWrapper;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

public class IdempotentExample {
    public static void main(String[] args) {
        var storage = new LocalStorage();
        WindIdempotentExecuteUtils.configureStorage(storage);
        int[] calls = new int[2];
        Supplier<String> operation = () -> "result-" + ++calls[0];
        String first = WindIdempotentExecuteUtils.execute("preview:alice:A-17", operation);
        String repeated = WindIdempotentExecuteUtils.execute("preview:alice:A-17", operation);

        Runnable action = () -> { calls[1]++; };
        WindIdempotentExecuteUtils.execute("notice:alice:A-17", action);
        WindIdempotentExecuteUtils.execute("notice:alice:A-17", action);
        var completedVoid = storage.checkExistsAndGetValue("notice:alice:A-17");

        WindIdempotentMethodInvoker.Idempotent1Invoker<String, String> normalize = String::strip;
        var wrapped = WindIdempotentMethodInvoker.key(() -> "label:alice:A-17").wrapper(normalize);
        String label = wrapped.invoke(" ready ");
        String repeatedLabel = wrapped.invoke(" changed ");

        if (calls[0] != 1 || calls[1] != 1 || !first.equals(repeated)
                || completedVoid == null || completedVoid.getValue() != null
                || !label.equals(repeatedLabel)) {
            throw new AssertionError("顺序重试没有复用执行结果");
        }
        System.out.println("result=" + repeated + ", supplierCalls=" + calls[0] + ", runnableCalls=" + calls[1]);
        System.out.println("completedNull=true, repeatedLabel=" + repeatedLabel);
    }

    private static class LocalStorage implements WindIdempotentKeyStorage {
        private final Map<String, WindIdempotentValueWrapper> values = new HashMap<>();

        @Override
        public void save(String key, Object value) {
            values.put(key, value == null ? WindIdempotentValueWrapper.empty() : new KryoWindIdempotentValueWrapper(value));
        }

        @Override
        public WindIdempotentValueWrapper checkExistsAndGetValue(String key) {
            return values.get(key);
        }

        @Override
        public boolean exists(String key) {
            return values.containsKey(key);
        }
    }
}
```

预期输出 `result=result-1, supplierCalls=1, runnableCalls=1` 和 `completedNull=true, repeatedLabel=ready`。两个不同业务操作使用各自的键；第二次 Supplier 返回历史结果，第二次 Runnable 不再执行，完成的 void 操作仍能查到非空包装。

示例也展示了已有方法引用的包装：同一个 `wrapped` 用不同参数再次调用，仍复用同一键的结果。`WindIdempotentMethodInvoker` 支持一至六个参数的返回值或 void 方法；重载不明确时，先用对应函数接口声明方法引用。需要受检异常或命中回调时，使用 `executeWithThrows` 的相应重载。

同一操作的重试复用同一个键；新的业务操作使用新键。键还要包含操作类型、业务身份及必要的主体范围，不能用每次生成的随机值来识别同一重试，也不能让不同用户或接口共用含义不明的键。包装器不比较两次调用的参数，方法包装器也不会自动把参数编码进键。

执行和保存之间没有原子占用，并发同键调用可能同时执行业务；业务已完成而保存失败时，调用方会收到异常，后续重试也可能再次执行。Supplier 路径会包装执行或保存异常，Runnable 路径在执行后保存，存储异常仍可能直接传播。数据库唯一约束、条件更新、事务和外部操作确认等业务不变量仍由应用维护。[通用幂等执行](../../wind-idempotent/src/main/java/com/wind/middleware/idempotent/WindIdempotentExecuteUtils.java)

### HTTP 幂等过滤器的接入条件

请求使用 `Wind-Idempotent-Key` 携带键。上表中的过滤器开关位于 `wind.server.filter` 前缀下；当前幂等注册条件确实是 `request-idempotent-filter.enabled=false` 且存在存储 Bean，设置 true 或省略都不会注册。过滤器还依赖初始化后的存储和控制器拦截器捕获的结果，不能只加请求头就视为接通。[过滤器装配](../../wind-server/src/main/java/com/wind/server/configuration/WebFilterConfiguration.java)

过滤器把固定前缀和头值直接组成存储键，未区分用户、接口和请求内容；命中后跳过后续过滤链。应用必须先完成身份认证和本次访问权限校验，由受信入口隔离键并核对同键内容一致性。当前自动注册不完成这些步骤，未满足条件时保持不注册，避免跨用户或接口回放结果。

当前保存的是控制器返回对象，不是完整 HTTP 状态、头与响应字节。若下游将错误转换为响应但没有写入捕获属性，过滤链正常返回后仍可能保存 null；再次请求会把这个 null 回放成成功响应。没有命中控制器切点、返回文件或使用自行写响应的接口，都不能直接套用这种结果捕获方式。

启用前至少核验：同键第二次是否跳过业务且返回相同的业务结果，失败是否被错误保存，HTTP 状态与必要响应头是否保持，以及存储失败、并发和服务重启后的行为。该过滤器不能代替业务状态上的幂等保证。[HTTP 回放实现](../../wind-server/src/main/java/com/wind/server/web/filters/HttpRequestIdempotentFilter.java)

### 验签与来源 IP 检查

验签过滤器的 `ApiSecretAccountProvider` 根据 accessId 和 secretVersion 返回密钥账户，过滤器使用其中的算法和密钥校验请求。默认时间戳窗口为五分钟，OPTIONS 请求和显式配置的忽略路径直接放行。应用通过 `FilterRegistrationBean` 或自己的 Spring Security 过滤器链注册实例时，应确定 URL 范围和顺序。`wind.server.api-signature` 中的属性不会自行创建这个过滤器。两端接线、签名文本以及编码和重放限制见[请求加签与验签](request-signing.md)。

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
                        .appName("winddemo")
                        .build());
        registry.addInterceptor(interceptor).addPathPatterns("/api/orders/**");
    }
}
```

拦截器在请求前创建 Sentinel Entry，请求结束后退出 Entry 和 Context。被规则阻断时，默认返回 HTTP 429 和 `ApiResp` 结构。可通过 `SentinelBlockExceptionHandler` 自定义响应。上例将 `/api/orders/**` 下的请求计入 `orders-api`，规则中的 `resource` 必须使用同一名称。按[配置中心的限流示例](nacos-config.md#sentinel-规则的存放和加载)发布规则并注册数据源后，阈值才会参与判断。[HTTP 拦截器](../../wind-server/src/main/java/com/wind/server/flow/SentinelWebInterceptor.java) · [规则订阅](../../wind-sentinel/src/main/java/com/wind/sentinel/ConfigCenterSentinelDataSource.java)

需要按路由区分资源、从数据库刷新规则或观察流控指标时，参见[流量控制与规则更新](flow-control.md)。其中也说明了来源与认证身份的区别，以及当前异常统计和异步请求的适用限制。

## 校验上传文件类型与后缀

客户端提交的 `MultipartFile.getContentType()` 和文件扩展名都可以伪造。`wind-web` 的 `MultipartFileUploadUtils` 将上传内容写入本地临时文件，调用 `wind-common` 的 `FileMimeTypeDetectUtils.detectContent(Path)` 按真实字节头及容器结构（如 OOXML、OLE2 Office 文档与带 `ftyp` 品牌的 MP4）识别媒体类型，核对允许的 MIME 白名单与文件名后缀一致性，并在同步回调结束时自动删除临时文件。

| 后缀模式（`MultipartFileUploadUtils.Mode`） | 文件名与后缀规则 | 传给回调的第三个参数（`extension`） |
| --- | --- | --- |
| `REQUIRE_EXTENSION`（三参 `withCheckedFile` 默认） | 文件名必须包含仅由字母或数字组成的后缀，且后缀映射类型与检测到的内容 MIME 一致 | 转为小写的后缀（不带点，如 `"pdf"`） |
| `KEEP_ORIGINAL` | 带后缀时仍须为字母数字且与真实内容匹配；允许文件名无后缀 | 保留原始大小写的后缀，无后缀时为 `null` |
| `INFER_MISSING_EXTENSION` | 带后缀时校验与内容一致；无后缀时按已通过白名单的 MIME 从 `WindFileMediaType` 反推标准后缀 | 小写后缀、推断出的标准后缀，无法映射时为 `null` |

下面的控制器示例只接受 PNG 图片和 PDF 文档，校验通过后在同步回调中把真实 `mimeType` 交给对象存储客户端：

```java
import com.wind.server.web.restful.RestfulApiRespFactory;
import com.wind.server.web.supports.ApiResp;
import com.wind.web.util.MultipartFileUploadUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Set;
import java.util.UUID;

@RestController
class AttachmentUploadController {
    private static final Set<String> ALLOWED_TYPES = Set.of("image/png", "application/pdf");

    @PostMapping("/api/attachments")
    public ApiResp<String> upload(@RequestPart("file") MultipartFile file) throws IOException {
        String objectKey = MultipartFileUploadUtils.withCheckedFile(file, ALLOWED_TYPES,
                (tempPath, mimeType, extension) -> {
                    long size = Files.size(tempPath);
                    String key = "attachments/" + UUID.randomUUID() + "." + extension;
                    // 在此同步打开 Files.newInputStream(tempPath)，连同已核实的 mimeType 上传至对象存储
                    return key + " (" + mimeType + ", " + size + "B)";
                });
        return RestfulApiRespFactory.ok(objectKey);
    }
}
```

接入时注意以下执行与安全边界：

- **白名单完整传入**：`allowedMimeTypes` 不附带任何默认类型。无法细分为单一 Office 文档的压缩包或复合文档保留为 `application/zip` 或 `application/x-tika-msoffice`（密码加密的 Office 文档同样识别为 `application/x-tika-msoffice`）；压缩包条目数超出 `ZipSecureFile` 限制时会直接报错。
- **回调必须同步消费临时文件**：`withCheckedFile` 在 `finally` 块中立即执行 `Files.deleteIfExists(temporaryFile)`，不能将 `tempPath` 交给异步线程池或延迟任务读取。连接 Wind Integration（阁道）的 `WindOssClient` 时，在回调内同步调用带显式 `contentType` 的 `uploadFile(bucket, key, inputStream, mimeType, metadata)`。[OSS 显式 Content-Type 上传](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/alibabacloud/oss.md#读写对象存储)
- **类型检测不代替恶意载荷扫描**：内容识别只判断容器和文件头归属，不验证业务文档可完整解析，也不查杀嵌入脚本、Office 宏或恶意对象。上传大小上限仍由 Spring Boot 的 `spring.servlet.multipart.max-file-size` 和网关层共同限制。[上传校验实现](../../wind-web/src/main/java/com/wind/web/util/MultipartFileUploadUtils.java) · [内容类型识别](../../wind-common/src/main/java/com/wind/common/util/FileMimeTypeDetectUtils.java)

### 在存储或转发前检查文件内容

需要扫描附件时，把宿主的检查方法放在处理回调之前。下面的 `scanner` 和 `storage` 分别代表应用已有的扫描服务和存储适配器。

```java
String objectKey = MultipartFileUploadUtils.withCheckedFile(
        file, ALLOWED_TYPES, scanner::isAccepted, storage::put);
```

文件名、实际 MIME、白名单和后缀全部校验通过后，`scanner.isAccepted(InputStream input, String mimeType)` 才会收到只读流和检测到的 MIME。检查流在回调前关闭，`storage.put(Path path, String mimeType, String extension)` 可从头读取同一份临时文件。需要补全后缀时，改用 `Mode.INFER_MISSING_EXTENSION.withCheckedFile`，检查顺序相同。

| 检查方法的结果 | 处理方式 |
| --- | --- |
| `true` | 调用存储回调一次 |
| `false` | 抛出 `BaseException`，不调用存储回调 |
| `null` | 无法得出结论，抛出 `IOException`，不调用存储回调 |
| 抛出异常 | 原样传播，不调用存储回调 |

三参调用和旧的布尔参数重载仅做格式校验。Wind 不内置查杀引擎。应用负责选择扫描服务、限制检查时长，并且只在完整检查通过后返回 `true`。异步扫描的任务受理回执不能作为通过结论。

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

响应 `ApiResp<CustomerView>` 中的 `phone` 应为 `138****5678`。应用已经扫描或导入该 Advice 时，只需在初始化阶段注册规则，保持一个响应脱敏 Advice 实例。也可以用 `@Sensitive` 声明规则，但须明确指定脱敏器；裸注解默认保留原值。自定义注解脱敏器需要可访问的无参构造方法。

当前 Advice 会原地修改返回对象。将对象放进响应前，需要考虑它是否还被缓存或其他业务逻辑持有。字段规则、JSON／Map 路径及容器处理范围见[按字段规则隐藏敏感内容](data-masking.md)；HTTP Advice 在响应输出时调用该通用能力。[响应脱敏实现](../../wind-server/src/main/java/com/wind/server/web/security/ObjectMaskingResponseBodyAdvice.java) · [对象脱敏实现](../../object-mask/src/main/java/com/wind/mask/ObjectDataMasker.java)

## 启动初始化与服务运行

需要在服务启动后加载业务字典或初始化数据时，将 `SystemInitializer` 实现注册为 Spring Bean。`shouldInitialize()` 决定本次是否执行，默认返回 `true`。`getOrder()` 决定执行顺序，默认是 `0`，值小的先执行。

`WindServerApplicationStartedEventListener` 在 Web 应用的 `ApplicationStartedEvent` 中先初始化国际化辅助类和幂等存储，再进入系统初始化。若容器中存在唯一（或标有 `@Primary`）的 `PlatformTransactionManager`，监听器会将其配置到 `SpringProgrammaticTransactions`；未配置数据源或候选不唯一时跳过该注入并记录日志，随后继续按顺序调用各个 `SystemInitializer`，不会中断 Web 启动。

单个初始化器的 `initialize()` 抛出异常时，监听器会记录异常并继续后续初始化器。`shouldInitialize()` 抛出异常时会终止这一轮初始化循环，并由外层记录错误。当前执行入口由进程内静态标记控制一次，因此初始化器应自行根据持久化状态判断要完成的工作。需要原子提交的初始化逻辑，应在应用已配置事务管理器的前提下于实现中定义业务事务。[初始化接口](../../wind-server/src/main/java/com/wind/server/initialization/SystemInitializer.java) · [启动执行顺序](../../wind-server/src/main/java/com/wind/server/configuration/WindServerApplicationStartedEventListener.java)

### 查询实际运行的构件

需要排查某个服务实际部署了哪版 Wind 构件时，加载 `JarGitInfosEndpoint`。已有应用可以在配置类上加 `@Import(JarGitInfosEndpoint.class)`，类型的全名为 `com.wind.server.endpoint.JarGitInfosEndpoint`。然后把 `gitinfos` 加到现有 Actuator Web 暴露列表中，例如 `management.endpoints.web.exposure.include=health,info,gitinfos`。若已限制端点 access，还需允许该端点的读取操作，完整条件见[运行监控指南](../operations/observability.md#核对正在运行的构件)。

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
| `wind.server.filter.request-idempotent-filter.enabled` | Boolean，未设置时不注册 | 仅 `false` 且存在存储 Bean 时注册。先核对[授权、键隔离与结果捕获](#http-幂等过滤器的接入条件) |
| `wind.server.health.graceful-shutdown.enabled` | Boolean，默认关闭 | 创建停机标记健康指标 |
| `wind.server.tomcat.http1-nio2.enabled` | 开关，未设置时关闭 | 加载 `WindWebServerFactoryCustomizer` 后选择 Tomcat NIO2 协议 |

`WindServerProperties` 还定义了 `wind.server.api-signature` 属性组。创建该组后，`header-prefix` 默认是 `Wind`，`ignore-patterns` 是空的 String 集合，`access-id`、`secret-key`、`secret-version` 和 `signer` 均没有默认值。其中 `signer` 的 Java 类型是 `ApiSignAlgorithm`。这些值供应用装配签名组件时使用。[属性定义](../../wind-server/src/main/java/com/wind/server/configuration/WindServerProperties.java)

配置中心、国际化和日志各自的完整设置见 [Nacos](nacos-config.md)、[接口国际化](i18n.md)、[请求追踪](request-tracing.md)和 [Kafka 日志](kafka-logging.md)。框架概念与能力关系见[设计与应用组成](../overview.md)，跨项目正文入口见[项目全景与文档导航](../reference/wind-projects.md)。
