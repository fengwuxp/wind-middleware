# 对 HTTP 请求加签与验签

合作服务调用订单接口时，服务端需要确认请求使用了哪个服务账号的密钥，并检查约定的请求内容是否被改动。Wind 提供请求签名模型、算法、客户端拦截器和服务端过滤器；应用负责分配账号、保存可信密钥、选择受保护接口，以及决定该账号能执行哪些业务。

签名不加密正文，也不建立用户登录状态。传输仍使用 HTTPS，验签后的权限判断见 [Wind Security 认证与 HTTP 授权](https://github.com/fengwuxp/wind-security/blob/main/docs/guides/authentication.md)。当前实现存在查询编码、正文类型和重放方面的限制，见下文对应步骤；不能把一次验签成功扩大为所有输入都受到完整保护。

本文对应 Wind `4.1.0-SNAPSHOT`、Spring Boot 4.1 和 JDK 25。示例使用没有查询字符串的 JSON POST。

## 一次请求由谁完成什么

1. 调用方根据目标服务选择账号。账号包含访问标识、密钥版本、签名算法，以及该端使用的密钥。
2. 客户端取得请求方法、路径、查询串和适用的正文，生成 nonce 与毫秒时间戳，按协议构造签名文本，再生成签名并写入请求头。
3. 服务端从请求头取得访问标识和版本，用自己的可信账号来源查找验证密钥及算法，重新构造签名文本。
4. 时间窗口和签名检查通过后，过滤器把账号放入请求属性，再继续调用后续处理；应用仍需判断账号权限和业务状态。

`ApiSignatureRequest` 表达待签内容，`ApiSignAlgorithm` 生成和验证签名，`ApiSecretAccount` 表达两端各自持有的账号材料。客户端使用 `ApiSignatureRequestInterceptor`；服务端使用 `RequestSignFilter`。算法由服务端查得的账号决定，没有让请求头自由选择算法的步骤。

### 请求头与时间

| 默认请求头 | 内容 |
| --- | --- |
| `Wind-Access-Id` | 服务账号标识，供服务端查找可信账号 |
| `Wind-Secret-Version` | 密钥版本；客户端账号有非空版本时发送，用于选择轮换中的密钥 |
| `Wind-Nonce` | 客户端拦截器每次生成的 32 位随机字母数字串 |
| `Wind-Timestamp` | `System.currentTimeMillis()` 产生的毫秒时间戳 |
| `Wind-Sign` | 签名结果的标准 Base64 字符串 |

两端可通过各自构造器使用相同的自定义头前缀。已有接口若采用 `Capte-*`、`Windpay-*` 或 `Access-Key` 等头名，应先核对两端协议；它们不是当前默认头名。[请求头定义](../../wind-core/src/main/java/com/wind/api/core/signature/SignatureHttpHeaderNames.java)

默认接受时间戳与服务端当前时间的绝对差不超过五分钟，过旧或过新的请求都会失败。两端首先需要正确时钟。当前客户端拦截器直接使用本机时间，没有偏移配置项；Wind 也不自动提供时间查询接口。

应用需要校准客户端时间时，可自行提供返回服务器毫秒时间 `Ts` 的接口。客户端记下发送时间 `t0` 和接收时间 `t1`，估算偏差 `offset = Ts - (t0 + t1) / 2`，由自定义签名客户端使用“本机毫秒时间 + offset”。偏差可在本地缓存，应用自行确定更新周期；网络往返不对称会影响估算精度，不能用它替代服务器时钟同步。

服务端只要求 nonce 非空，没有保存或检查它是否已用过；时间窗口内同一签名可以再次通过。需要拒绝重复业务执行时，由应用落实自己的重放检查或业务幂等规则，不能只依赖这个五分钟窗口。

## 两端必须得到相同的签名文本

方法名转为大写。路径不包含协议、主机和查询串；反向代理重写路径时，需要确认客户端参与签名的路径与验签位置看到的路径一致。JSON 和表单正文按实际文本参与，不重新序列化，不重排字段。

当前 HTTP 两端只在 Content-Type 以 `application/json` 或 `application/x-www-form-urlencoded` 开头时加入正文，不限制 HTTP 方法。`text/plain`、XML、multipart 等正文不参与这一实现的签名。它们即使通过验签，也不能据此确认正文没有改动。[请求提取规则](../../wind-core/src/main/java/com/wind/api/core/signature/ApiSignatureRequest.java)

### 查询字符串的规范化与限制

当前规范化先对整条查询串做 UTF-8 URL 解码，再按 `&` 分项、按第一个 `=` 分开名称和值；随后按名称的字典序排列，同名参数保留值的出现顺序。空值保留为 `key=`。例如 `z=2&a=1&a=2&empty=&flag` 生成 `a=1&a=2&empty=&flag=&z=2`。

这套实现对编码输入存在已复现的歧义：客户端从 `URI.getQuery()` 取得已解码查询串，服务端使用原始 `getQueryString()`，进入模型后又执行上述解码。带编码加号的查询或编码路径可能在未被修改时验签失败；编码分隔符还可能使不同参数结构得到相同签名文本。普通字符查询的成功用例不能证明这些情况安全。

因此，不应把当前规范化作为任意查询输入的完整性保证，也不要以反复编码来规避。需要承载复杂值的接口，应约定 JSON 请求体；若现有协议必须使用上述查询或路径形态，需要先解决编码契约与实现问题，再以真实客户端到服务端的请求验证。本文接线例采用普通路径、无查询串的 JSON POST。

### HMAC 摘要签名

`HMAC_SHA256` 和 `HMAC_SHA512` 使用相同的文本拼接规则，字段顺序如下：

```text
method=<大写方法>&requestPath=<路径>&nonce=<随机串>&timestamp=<毫秒时间戳>
```

有非空查询串时，追加 `&queryStringMd5=<规范化查询串的 MD5>`。有非空正文时，再追加 `&requestBodyMd5=<正文的 MD5>`。两项都对 UTF-8 字节求 MD5，并写成 **32 位小写十六进制文本**。没有对应内容时省略整个字段。最后对完整文本做 HMAC，将签名字节编码为标准 Base64。

HMAC 的密钥参数按 UTF-8 文本取字节，不会自动把参数当作 Base64 密钥解码。调用方与服务端保存相同的共享密钥。

#### 用固定值核对两端的 HMAC

下面用 `HMAC_SHA256` 做离线对照。请求为 `POST /api/partner/orders?z=2&a=1`，正文是 `{"orderNo":"A-17"}`，没有末尾换行。测试密钥为公开示例字符串 `wind-example-only`，仅用于核对算法。取 `nonce=0123456789abcdef0123456789abcdef`、`timestamp=1700000000000`。在线请求应重新生成这两个值。

先将查询串规范化为 `a=1&z=2`，再分别计算查询串和正文的摘要。拼出的签名文本应为以下一行，末尾不加换行。

```text
method=POST&requestPath=/api/partner/orders&nonce=0123456789abcdef0123456789abcdef&timestamp=1700000000000&queryStringMd5=98c2f290c59e9251c7af7d9d7f113d27&requestBodyMd5=426d539444b822cbcd891444c022c0dd
```

两端应得到相同的 Base64 签名 `Bv2Bptc0WMftDXsZTxTRH3yavP4E0KXnc4RhfIz+shs=`。若结果不同，先逐字节比对上面这行文本，再检查密钥编码和算法。

### SHA256withRSA 签名

RSA 使用下面五行文本。每行以 LF（`\n`）结束，包括最后一行；空查询或空正文仍保留对应空行。

```text
<METHOD> <PATH>\n
<毫秒时间戳>\n
<nonce>\n
<规范化查询串或空串>\n
<正文或空串>\n
```

签名算法为 `SHA256withRSA`。客户端用私钥签名，服务端用公钥验证签名字节；不是服务端拿私钥重新签名再比较字符串。密钥格式与输出如下。

| 材料 | 当前 API 接受的格式 |
| --- | --- |
| 客户端签名密钥 | PKCS#8 DER 私钥的 Base64 文本 |
| 服务端验证密钥 | X.509 SubjectPublicKeyInfo DER 公钥的 Base64 文本 |
| 请求头中的签名 | RSA 签名字节的 Base64 文本 |

当前接口不解析 PEM 文件头尾，也不直接接受 PKCS#1 私钥。两端签名文本的字节编码必须一致；当前 HMAC 和 RSA 文本包装使用 JVM 默认字符集，未显式强制 UTF-8。两端应约定 UTF-8，并核对 JVM 的 `Charset.defaultCharset()` 及异构客户端实际编码。[算法实现](../../wind-core/src/main/java/com/wind/api/core/signature/ApiSignAlgorithm.java) · [RSA 密钥读取](../../wind-core/src/main/java/com/wind/signature/algorithm/ShaWithRsaByteSigner.java)

## 接通一个 HMAC JSON 接口

下游已有 `POST /api/partner/orders`，接受 `{"orderNo":"A-17"}`。以下配置分别放在调用方和服务端的已有 Spring Boot 应用中，配置类均位于应用扫描范围。示例只为这一个下游服务选择账号，扩展多个下游时分别装配，不能将同一个账号作为所有目标的默认身份。

导入 Wind BOM 后，调用方增加 `com.wind.middleware:wind-restful`，服务端使用 `com.wind.middleware:wind-server` 并满足[服务端装配条件](web-server.md#接入与组件装配)。已有组件无需重复引入。

让 [`TraceFilter`](request-tracing.md#接入-spring-mvc-服务) 先于验签过滤器执行。验签过滤器直接返回 HTTP 400 时，可从响应头 `Wind-Trace-Id` 取得本次请求的 ID。若抛出异常并触发 `ERROR` 分派，原请求未携带该头时可能重新生成 ID。

要按 ID 查找失败日志，显式引入与 `wind-server` 同版本的 `wind-logging`，按[追踪日志配置](request-tracing.md#在日志里显示-traceid)输出 traceId，并确认失败分支在本次 Trace 作用域内写出了日志。

在双方启动模块的 `src/main/resources/application.properties` 中配置下面三项。同一版本的账号在两端使用相同的非空共享密钥，`PARTNER_SIGNING_SECRET` 由部署环境提供。

```properties
app.partner.access-id=example-order-client
app.partner.secret-version=v1
app.partner.secret-key=${PARTNER_SIGNING_SECRET}
```

调用方再提供实际下游地址：

```properties
app.partner.base-url=https://orders.example.internal
```

### 调用方：发送时生成签名

在调用方创建 `src/main/java/com/example/signing/SignedOrderClientConfiguration.java`：

```java
package com.example.signing;

import com.wind.api.core.signature.ApiSecretAccount;
import com.wind.api.core.signature.ApiSignAlgorithm;
import com.wind.client.rest.ApiSignatureRequestInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
public class SignedOrderClientConfiguration {
    @Bean
    RestClient signedOrderClient(
            @Value("${app.partner.base-url}") String baseUrl,
            @Value("${app.partner.access-id}") String accessId,
            @Value("${app.partner.secret-version}") String version,
            @Value("${app.partner.secret-key}") String secretKey) {
        var account = ApiSecretAccount.immutable(accessId, secretKey, version, ApiSignAlgorithm.HMAC_SHA256);
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestInterceptor(new ApiSignatureRequestInterceptor(request -> account))
                .build();
    }
}
```

在业务服务中按 Bean 名注入 `signedOrderClient`，调用片段如下；`MediaType` 来自 `org.springframework.http`。

```java
String response = signedOrderClient.post()
        .uri("/api/partner/orders")
        .contentType(MediaType.APPLICATION_JSON)
        .body("{\"orderNo\":\"A-17\"}")
        .retrieve()
        .body(String.class);
```

拦截器根据最终请求内容生成 nonce、时间戳及签名。加签以后不要再由其他拦截器修改方法、路径、查询或正文。HTTP Interface 也可以把它加入已有客户端组，组装配与业务响应解包见[调用下游 HTTP 服务](http-clients.md)。

### 服务端：显式注册验签入口

在服务端创建 `src/main/java/com/example/signing/PartnerSignatureConfiguration.java`：

```java
package com.example.signing;

import com.wind.api.core.signature.ApiSecretAccount;
import com.wind.api.core.signature.ApiSignAlgorithm;
import com.wind.server.web.security.RequestSignFilter;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration(proxyBeanMethods = false)
public class PartnerSignatureConfiguration {
    @Bean
    FilterRegistrationBean<RequestSignFilter> partnerSignatureFilter(
            @Value("${app.partner.access-id}") String accessId,
            @Value("${app.partner.secret-version}") String version,
            @Value("${app.partner.secret-key}") String secretKey) {
        var account = ApiSecretAccount.immutable(accessId, secretKey, version, ApiSignAlgorithm.HMAC_SHA256);
        var filter = new RequestSignFilter((requestedId, requestedVersion) ->
                accessId.equals(requestedId) && version.equals(requestedVersion) ? account : null,
                List.of());
        var registration = new FilterRegistrationBean<>(filter);
        registration.setName("partnerSignatureFilter");
        registration.addUrlPatterns("/api/partner/*");
        registration.setDispatcherTypes(DispatcherType.REQUEST);
        registration.setOrder(filter.getOrder());
        return registration;
    }
}
```

这里的账号提供者只接受已配置的访问标识与版本，其他组合返回 null，由过滤器拒绝。真实应用可改为查询自己的账号配置或密钥服务；仍应根据服务端可信记录选择算法和密钥，不从请求读取密钥。

本例只注册到 `/api/partner/*` 的初始请求，没有忽略路径。过滤器自身会放行 OPTIONS；添加忽略匹配器也会直接跳过验签。注册顺序采用 Wind 的验签位置，位于其请求上下文、Trace 之后。已有 Spring Security 应用若选择在安全过滤器链中接入，应由应用确定顺序，并避免同时通过 Servlet 容器再次注册同一过滤器。

仅配置 `wind.server.api-signature.*` 不会创建验签过滤器。验证成功后，账号位于 `WindHttpConstants.API_SECRET_ACCOUNT_ATTRIBUTE_NAME` 对应的请求属性中；这不会自动创建 Spring Security 登录态或完成接口权限判断。[验签实现](../../wind-server/src/main/java/com/wind/server/web/security/RequestSignFilter.java)

### 改为 RSA 或轮换密钥

使用 RSA 时，两端都选 `SHA256_WITH_RSA`，但调用方传入私钥，服务端传入公钥。可用 `ApiSecretAccount.sha256WithRsa(accessId, key, version)` 构造各自账号，路径、头名和签名文本规则继续一致。服务端不需要持有调用方私钥。

轮换时由双方约定版本，服务端提供者按访问标识和版本定位相应密钥。示例配置在 Bean 创建时固定读取；修改环境值不会自动重建账号或客户端。需要同时接受多个版本时，由应用实际的提供者负责查找与版本停用，不靠过滤器猜测。

## 验证成功、拒绝与失败边界

下面完整主类可放在有 `wind-core` 的应用测试目录 `src/test/java/com/example/signing/SignatureRoundTrip.java`，使用前面环境变量中的密钥运行。它验证相同内容可以通过、修改 JSON 正文但沿用原签名时不能通过，不输出密钥或签名。

```java
package com.example.signing;

import com.wind.api.core.signature.ApiSignAlgorithm;
import com.wind.api.core.signature.ApiSignatureRequest;

import java.util.Objects;
import java.util.UUID;

public class SignatureRoundTrip {
    public static void main(String[] args) {
        String secretKey = Objects.requireNonNull(System.getenv("PARTNER_SIGNING_SECRET"));
        String nonce = UUID.randomUUID().toString().replace("-", "");
        String timestamp = Long.toString(System.currentTimeMillis());
        var original = new ApiSignatureRequest("POST", "/api/partner/orders", nonce, timestamp,
                null, "{\"orderNo\":\"A-17\"}");
        String sign = ApiSignAlgorithm.HMAC_SHA256.sign(original, secretKey);
        var changed = new ApiSignatureRequest("POST", "/api/partner/orders", nonce, timestamp,
                null, "{\"orderNo\":\"A-18\"}");
        boolean accepted = ApiSignAlgorithm.HMAC_SHA256.verify(original, secretKey, sign);
        boolean tamperedAccepted = ApiSignAlgorithm.HMAC_SHA256.verify(changed, secretKey, sign);
        if (!accepted || tamperedAccepted) {
            throw new AssertionError("签名正反例不符合预期");
        }
        System.out.println("原请求=" + accepted + "，改动正文=" + tamperedAccepted);
    }
}
```

预期输出 `原请求=true，改动正文=false`。这是签名算法与文本层的验证。实际接入还需通过真实路由发出上述 JSON 请求，确认验签后业务收到完整正文；在联调测试中修改签名后的正文再发送，应被拒绝且业务未执行。正常客户端重新对新正文加签后发出的是新请求，不属于这个篡改用例。

| 输入或状态 | 当前过滤器行为 |
| --- | --- |
| 访问标识缺失、时间戳非法或超窗 | 主动写 HTTP 400，不执行后续业务 |
| 提供者找不到访问标识/版本 | 主动写 HTTP 400 |
| 输入格式有效，但签名与内容或密钥不匹配 | 主动写 HTTP 400 |
| nonce 缺失、签名缺失或不是合法 Base64 | 当前路径可能抛出 `BaseException`、`NullPointerException` 或 `IllegalArgumentException`，没有统一转换成上述 400 响应 |
| 提供者失败或密钥格式错误 | 异常继续传播，由外围错误处理决定结果 |
| 同一签名在时间窗口内再次提交 | 当前过滤器不检查 nonce 是否重复，仍可能通过 |

排查先核对账号及版本、两端毫秒时钟、保护路由、方法、路径、Content-Type，再核对约定的签名文本。正文只修改空格或字段顺序也可能改变签名；不要将重排 JSON 当作保持原文不变。

验签不匹配时，当前实现会记录包含查询与正文的 `signatureRequest` 错误日志。非线上判断下，还尝试返回 `Debug-Sign-Content` 和 `Debug-Sign-Query`，没有 `Debug-Sign`；这两个头不随请求头前缀变化。当前线上判断只精确识别 `pre`、`prod`，多 profile 组合不等于这些单值。联调应使用不含真实敏感信息的数据，并核对部署环境及实际输出，不能把这些诊断内容当作安全脱敏结果。[环境判断](../../wind-core/src/main/java/com/wind/common/util/ServiceInfoUtils.java)

过滤器为参与签名的正文使用可重复读取包装，默认缓存上限取正的 Content-Length，否则为 1024 字节；超出上限会抛错。大正文或分块传输需在实际入口核验这一限制，不能由小 JSON 用例推定可用。业务超时重试、授权和重复执行处理仍由应用承担。

[返回 Wiki](../README.md)
