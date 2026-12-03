# 调用下游 HTTP 服务

应用调用用户服务时，需要把查询条件发送出去，将响应还原成业务对象，并区分业务拒绝与通信失败。Spring HTTP Interface 用带 `@HttpExchange` 的 Java 接口描述请求，`RestClient` 负责同步 HTTP 调用；Wind 在这条链上补充查询对象展开、统一响应解包、错误转换、追踪和可选的签名与日志。

本文使用 Wind `4.1.0-SNAPSHOT`、Spring Boot 4.1、Spring Framework 7 和 JDK 25。应用已有可启动的 Spring Boot 工程；下游接口、访问权限和地址由接入方准备。[已有项目引入 Wind](../getting-started/existing-project.md)

## 一次调用如何取得结果

1. 业务代码调用声明式接口。Spring 代理根据路径、方法及参数注解构造请求。
2. `@SpringQueryMap` 参数由 Wind 的解析器展开为查询参数；`RestClient` 执行配置的拦截器并发送请求。
3. HTTP 错误先交给状态处理器。正常 HTTP 响应再按声明的 Java 返回类型选择转换器。
4. 下游采用 Wind 的 `ApiResponse<T>` 协议时，解包转换器检查业务结果，成功返回 `data`，失败抛出带远端错误码和 traceId 的异常。

Spring 的 `HttpServiceProxyFactory` 把接口连接到 HTTP 适配器；使用 `RestClient` 时适配器是 `RestClientAdapter`。下面通过 `@ImportHttpServices` 注册同组接口代理，再用组配置器装配客户端和代理工厂，不需要另写实现类。组名用于选择这组配置，不能替代服务地址或服务发现。

`wind-restful` 提供的是这些扩展组件。仅添加依赖不会自动注册查询解析器、解包器或拦截器，应用按下游协议显式选择。

## 接通一个返回分页结果的接口

假设下游提供 `GET /users`，接收 `keyword`、`queryPage`、`querySize`、`queryType`，返回如下 JSON。这里 `errorCode="0"` 表示成功，`data` 为页码分页结果。[服务端响应约定](web-server.md#响应与错误的约定)

```json
{
  "data": {
    "total": 1,
    "records": [{"id": 7, "name": "Alice"}],
    "queryPage": 1,
    "querySize": 20,
    "queryType": "QUERY_BOTH"
  },
  "errorCode": "0",
  "errorMessage": null,
  "traceId": "remote-42",
  "success": true
}
```

### 依赖与文件位置

应用已导入 Wind BOM。在放置客户端代码的模块 POM 中加入以下依赖；`wind-jackson` 提供响应接口和分页类型的 Jackson 3 映射。

```xml
<dependency>
    <groupId>com.wind.middleware</groupId>
    <artifactId>wind-restful</artifactId>
</dependency>
<dependency>
    <groupId>com.wind.middleware</groupId>
    <artifactId>wind-jackson</artifactId>
</dependency>
```

以下四个 Java 文件放在该模块的 `src/main/java/com/example/client/` 下。将配置类放入应用扫描范围；多模块项目由启动模块依赖此模块。配置类不在扫描范围时，显式导入 `UsersClientConfiguration`。

`UserDTO.java` 表示下游返回的一条记录。

```java
package com.example.client;

public record UserDTO(long id, String name) {
}
```

`UserQuery.java` 表示业务查询条件。解析器读取 JavaBean getter，因此这里使用带 `getKeyword()` 的类。

```java
package com.example.client;

public final class UserQuery {
    private final String keyword;

    public UserQuery(String keyword) {
        this.keyword = keyword;
    }

    public String getKeyword() {
        return keyword;
    }
}
```

`UsersClient.java` 声明 HTTP 接口。两个查询对象的属性共同组成查询参数，返回类型保留记录的 `UserDTO` 泛型。

```java
package com.example.client;

import com.wind.client.rest.annotation.SpringQueryMap;
import com.wind.common.query.WindPagination;
import com.wind.common.query.supports.DefaultPageQueryOptions;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

@HttpExchange(url = "/users", accept = "application/json")
public interface UsersClient {
    @GetExchange
    WindPagination<UserDTO> query(@SpringQueryMap UserQuery query,
                                  @SpringQueryMap DefaultPageQueryOptions page);
}
```

### 装配客户端组

在启动模块的 `src/main/resources/application.properties` 中提供下游地址。`app.users.base-url` 是示例应用自己定义的属性，替换为实际可访问的服务地址。

```properties
app.users.base-url=https://users.example.internal
```

`UsersClientConfiguration.java` 只配置 `users` 组。示例连接超时为 3 秒，JDK HTTP 请求超时为 10 秒；它们是本例选择的值，可按下游调用预算调整。

```java
package com.example.client;

import com.wind.client.rest.ApiResponseErrorHandler;
import com.wind.client.rest.ApiResponseUnwrappingConverter;
import com.wind.client.rest.HttpTraceRequestInterceptor;
import com.wind.client.rest.invoker.QueryMapArgumentResolver;
import com.wind.jackson.WindJacksonModules;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.web.client.support.RestClientHttpServiceGroupConfigurer;
import org.springframework.web.service.registry.ImportHttpServices;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration(proxyBeanMethods = false)
@ImportHttpServices(group = "users", types = UsersClient.class)
public class UsersClientConfiguration {
    @Bean
    RestClientHttpServiceGroupConfigurer usersClientConfigurer(
            @Value("${app.users.base-url}") String baseUrl) {
        var mapper = JsonMapper.builder().addModule(WindJacksonModules.apiModule()).build();
        var httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        var requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(10));

        return groups -> groups.filterByName("users").forEachGroup((group, client, proxy) -> {
            proxy.customArgumentResolver(new QueryMapArgumentResolver());
            client.baseUrl(baseUrl)
                    .requestFactory(requestFactory)
                    .requestInterceptor(new HttpTraceRequestInterceptor())
                    .defaultStatusHandler(new ApiResponseErrorHandler(mapper))
                    .configureMessageConverters(converters -> converters
                            .addCustomConverter(new ApiResponseUnwrappingConverter(mapper))
                            .withJsonConverter(new JacksonJsonHttpMessageConverter(mapper)));
        });
    }
}
```

`types` 精确指定本例的接口；多个接口可列在同一组，也可改用 `basePackages` 扫描应用约定的客户端包。新增其他组时，保持 `@ImportHttpServices` 中的组名与 `filterByName` 一致，并分别配置地址与协议。

这里的 `JsonMapper` 专供该客户端组使用。`WindJacksonModules.apiModule()` 提供 `ApiResponse` 到 `ImmutableApiResponse` 的映射，并保留分页记录的泛型。解包转换器放在默认转换器之前；普通 JSON 转换器仍用于请求正文和显式返回 `ApiResponse<T>` 的方法。[API 类型映射](../../wind-jackson/src/main/java/com/wind/jackson/WindJacksonModules.java)

### 调用与确认结果

在已有 Spring 服务中通过构造器注入 `UsersClient`，然后调用：

```java
var page = usersClient.query(new UserQuery("Alice Smith"), DefaultPageQueryOptions.defaults(1, 20));
UserDTO first = page.getRecords().getFirst();
```

这两行是业务方法片段，`DefaultPageQueryOptions` 的 import 与接口文件相同。对上面的示例响应，`page.getTotal()` 为 `1`，`first.id()` 为 `7`，`first.name()` 为 `Alice`。实际业务应按接口约定处理空结果，不能假设每次都有第一条记录。

请求应包含 `keyword=Alice%20Smith`、`queryPage=1`、`querySize=20`、`queryType=QUERY_BOTH`；参数顺序不作为服务契约。核验时同时检查请求字段、DTO 字段和失败响应，单纯拿到非空代理或非空分页对象还不能证明接通。

## 查询对象的适用范围

`QueryMapArgumentResolver` 按 JavaBean 可读属性名生成参数，跳过值为 null 的属性、getter 上的 `java.beans.Transient`，以及对象本类中标为 `transient` 的同名字段。`DefaultPageQueryOptions.defaults(1, 20)` 的 `offset`、`maxQuerySize` 等派生属性因此不会发出；未填写的排序字段也不会发出。[查询参数解析](../../wind-client/wind-restful/src/main/java/com/wind/client/rest/invoker/QueryMapArgumentResolver.java)

每个非空属性值调用 `toString()`，不是 JSON 序列化，也不递归展开嵌套对象。Java record 的 `keyword()` 不是本解析器使用的 getter；数组、集合、时间和嵌套条件也没有专门编码规则。尤其不要直接把设置了 `orderFields`、`orderTypes` 数组的分页对象当作已完成排序参数适配。需要重复参数时，按下游协议使用 Spring 的 `@RequestParam` 显式声明集合；复杂查询可单独定义 HTTP 请求契约。

同名字段来自多个查询对象时会追加多个值，不是后一对象覆盖前一对象。本例将业务条件与分页字段分开命名。当前解析器还会提前接收任意值为 null 的参数，因此同一接口中混用其他必填参数时，调用方不要依赖 Spring 参数解析器替它拒绝 null。

页码和游标的选择、前后翻页与总数语义，见[分页查询与游标翻页](pagination-and-cursors.md)。本页负责把约定好的请求和结果通过 HTTP 传递。

## 响应解包与失败处理

解包器适用于采用 Wind 统一 JSON 响应的接口。下游直接返回 DTO、文件或其他响应协议时，使用单独的客户端组及对应转换器。不要把本例配置作为所有下游服务的全局默认。

| 情况 | 本例的结果 |
| --- | --- |
| HTTP 成功，Wind `errorCode="0"` | 返回 `data`，可以是 null；分页中的记录按声明的 DTO 类型还原 |
| HTTP 成功，Wind 业务错误码 | `ApiResponseUnwrappingConverter` 抛出 `ApiClientException` |
| HTTP 状态码 ≥ 400，正文为 Wind 响应 | `ApiResponseErrorHandler` 先解析正文，再抛出 `ApiClientException` |
| HTTP 成功但正文为空 | Spring 不调用解包器，直接返回 null；不是包含零条记录的分页对象 |
| 正文损坏或不符合约定 | 解析或转换失败，不能当作成功的空分页 |
| 连接或超时失败 | 没有可用的远端业务结果；启用本例 Trace 拦截器时，受检 I/O 异常可能由 Trace 包装成 `BaseException`，原始异常保留在 cause 中 |

`ApiClientException.getErrorCode()` 和 `getTraceId()` 读取远端响应，`getResponse()` 可取得完整错误包装。HTTP 状态码是另一层信息，当前异常并不单独保存它。`ApiResponseErrorHandler` 只适合错误正文也采用 Wind 协议的下游；若网关返回 HTML 错误页，本例会解析失败。需要保留此类状态与正文时，由应用提供符合下游错误协议的状态处理器。[解包转换器](../../wind-client/wind-restful/src/main/java/com/wind/client/rest/ApiResponseUnwrappingConverter.java) · [HTTP 错误处理器](../../wind-client/wind-restful/src/main/java/com/wind/client/rest/ApiResponseErrorHandler.java)

方法显式返回 `ApiResponse<T>` 时，解包器会让普通 JSON 转换器处理，HTTP 200 下的业务成功判断由调用方完成。返回 `void` 时不读取业务正文，也不能依赖解包器检查其中的错误码。

本例使用 `wind-jackson` 的 API 模块。不要照旧示例手工注册 `com.wind.common.jackson.WindPaginationDeserializer`：这个 `wind-core` 中的同名实现按原始分页类读取，可能把记录还原为 Map，直到取用 DTO 时才出错。当前 `wind-jackson` 中的实现保留元素泛型，并识别页码和游标结果。[分页反序列化](../../wind-jackson/src/main/java/com/wind/jackson/deserializer/WindPaginationDeserializer.java)

以上组件没有为业务调用增加自动重试。查询可以按业务要求重试；有副作用的调用在超时后可能已被下游接受，应依据业务幂等标识和结果查询决定下一步。

## 按需增加追踪、签名与调用日志

本例已经加入 `HttpTraceRequestInterceptor`：存在 Trace 时延续当前 traceId，缺少时建立本次调用的 Trace，并在请求头没有 `Wind-Trace-Id` 时写入它。跨 HTTP 只传 traceId。嵌套作用域退出后恢复父 Trace；使用同批 wind-server 与显式 wind-logging 接入时，后续日志从恢复后的父级读取字段，原生 MDC 不被清空。仅使用 Tracer 不会自动安装日志读取，接入条件见[请求追踪指南](request-tracing.md#trace-上下文与日志-mdc)。

签名与日志按下游协议增加到组配置器的 `client` 上：

| 需要 | 装配与条件 |
| --- | --- |
| 请求签名 | 添加 `ApiSignatureRequestInterceptor`，由应用提供 `Function<HttpRequest, ApiSecretAccount>`，每次返回与目标服务匹配的访问标识、密钥、版本和算法。返回 null 会直接失败。两端协议、服务端接线及编码限制见[请求加签与验签](request-signing.md) |
| 调用日志 | 添加 `ClientHttpRequestLoggingInterceptor`。它会在读取日志正文时消费响应流，须先启用 `RestClient.Builder.bufferContent` 或使用 `BufferingClientHttpRequestFactory`，让后续转换器能再次读取正文 |

日志拦截器只记录 URI 路径，不记录查询串；默认成功请求不打印正文，非 2xx 响应会尝试打印正文。需要临时打印成功请求正文时，在调用作用域中设置 Trace 变量 `api.request.log.print.enable=true`。构造器传入精确的 `prod` 时，成功请求为 DEBUG、失败为 ERROR；其他值默认使用 INFO，显式开启正文时使用 INFO。

正文输出上限是 2 KB，但响应缓冲会读取完整正文；不要据此把大文件或流式下载也放进同一日志客户端。敏感请求头与 JSON/表单的已知字段有脱敏规则，其他支持的文本正文统一输出 `[****]`，不记录原文。[调用日志实现](../../wind-client/wind-restful/src/main/java/com/wind/client/rest/ClientHttpRequestLoggingInterceptor.java)

[返回 Wiki](../README.md)
