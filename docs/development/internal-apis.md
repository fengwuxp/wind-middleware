# 内网 API 分级与接入

服务之间调用接口时，需要同时确定谁可以访问、可以操作哪些数据，以及重复调用会产生什么结果。`/inc` 前缀用于标明内部接口，便于应用和网关统一配置策略；路径名称本身不会阻止公网访问，也不会自动启用验签。

本页约定路径、风险分级和接入责任。认证与 HTTP 权限装配由 [Wind Security](https://github.com/fengwuxp/wind-security/blob/main/docs/guides/authentication.md)说明，请求加签与验签使用[现有签名指南](../guides/request-signing.md)。这些能力必须在实际应用中接好，不能仅凭依赖或配置类存在认定已受保护。

## 按操作后果选择等级

内部路径采用以下结构，动作部分按接口需要省略：

```text
/inc/{security-level}/{domain}/{resource}/{action}
```

| 部分 | 含义 |
| --- | --- |
| `inc` | 内部接口入口，与公网接口区分 |
| `security-level` | `basic` 或 `secure`，由服务端接口设计确定 |
| `domain` | 业务域，例如 `user`、`account`、`order` |
| `resource` | 资源，例如 `profile`、`balance` |
| `action` | 可选动作，例如 `query`、`update`；HTTP 方法仍须与操作语义一致 |

路径表达安全等级，不能允许请求参数或 Header 将 `secure` 降为 `basic`。身份凭据、时间戳和签名仍可以通过 Header 传递，这是凭据载体，与选择安全等级不是一回事。

| 路径 | 适用操作 | 接入要求 |
| --- | --- | --- |
| `/inc/basic/**` | 不涉及隐私、资金、权限或关键状态的低风险内部能力 | 限制入口，确认调用服务身份与接口权限；在这些条件落实后，可以不增加业务请求签名 |
| `/inc/secure/**` | 用户数据、资金、权限、配置变更和其他有重要副作用的操作 | 内部访问限制、调用服务认证与授权、强制业务请求验签，并落实所需的时效、防重放和业务幂等 |
| `/api/**` | 提供给外部调用方的 API | 按应用采用的 OAuth／Token 等方案认证授权；敏感操作仍有对象权限、状态与重复执行约束 |

`basic` 的“不做业务验签”不能简化为“只要来自内网就允许”。可采用已经验证的工作负载身份、mTLS 或服务令牌等方式确认调用服务，再检查它能否调用这个接口。仅有私网地址、IP 白名单或前缀不足以证明调用者权限。非公开 API 仍需逐接口控制访问，见 [OWASP REST 访问控制说明](https://cheatsheetseries.owasp.org/cheatsheets/REST_Security_Cheat_Sheet.html#access-control)。

以下是分级示例，表示接口职责，不表示 Wind 已实现这些端点：

```http
GET  /inc/basic/system/time
GET  /inc/basic/cache/stats
GET  /inc/basic/config/version

POST /inc/secure/user/status/update
GET  /inc/secure/account/balance
POST /inc/secure/order/settle
POST /inc/secure/fund/transfer
POST /inc/secure/job/trigger
```

缓存统计和版本信息只有在返回内容不泄露敏感信息、调用成本可控时才适合 `basic`。早期示例把 `POST /inc/basic/job/trigger` 列为低风险，但触发任务可能写数据、发消息或重复执行业务，应按任务实际后果分级；上例将有副作用的触发操作放入 `secure`。已有路由调整等级时，需同步调用方和入口规则，不能只改控制器路径。

## 一次请求经过哪些检查

1. **入口限制**：网关、Ingress、网络策略与服务监听范围共同限制 `/inc` 的可达性。业务服务不能保留一条可绕过约定入口的直连路径。
2. **确认服务身份**：从可信凭据中取得调用者，核对账号状态、凭据版本和使用范围，不接受请求中自报的身份作为依据。
3. **检查接口权限**：按方法、路径和服务身份判断本次调用是否允许。默认拒绝未登记的内部接口，不用整段 `permitAll` 代替分级。
4. **验证 secure 请求**：根据服务端可信账号选择算法和密钥，检查签名、时间窗口及防重放条件。失败时在业务执行前终止。
5. **检查业务对象与状态**：确认当前调用者可访问的租户、对象和操作范围，再执行实际业务；重试是否可以复用结果由业务幂等约定决定。

这些检查可以由网关与应用分工，具体先后受认证方式和过滤链装配影响，但所需条件都必须在业务执行前满足。网关处理后的身份如果通过 Header 传给应用，应用必须只接受来自可信网关且无法被调用者伪造的值；直连服务、代理头清洗和路径重写需要一并验证。传输使用受保护的通道，业务签名不加密正文，也不替代接口或对象权限。

### 将业务签名接入现有协议

通用描述中的 `appKey + timestamp + nonce + signature` 分别承担账号定位、时效、请求随机标识和完整性校验。采用 Wind 现有协议时，对应默认请求头为 `Wind-Access-Id`、`Wind-Timestamp`、`Wind-Nonce`、`Wind-Sign`，另有 `Wind-Secret-Version` 表达密钥版本。不能只把通用字段换名就假定两端签名文本一致。

服务端的账号来源负责选择可信算法、密钥和有效版本；`RequestSignFilter` 只处理进入其作用范围的请求，不会因为 URI 带有 `secure` 就自行注册。仅配置 `wind.server.api-signature.*` 也不会建立过滤器。注册范围、顺序、排除路径和请求正文处理按[服务端验签接线](../guides/request-signing.md#服务端显式注册验签入口)实施。

验签成功后，Wind 把账号放入请求属性，并不会自动建立 Spring Security 登录态或完成权限判断。当前 nonce 没有去重存储，同一签名在时间窗口内仍可能再次通过；若接口要求拒绝重放，应用还需实现具有原子性、作用域和有效期的重放检查。防重放与业务幂等保护的对象不同，二者不能互相冒充。正文类型、查询编码、排除 OPTIONS 等限制见[签名失败与边界](../guides/request-signing.md#验证成功拒绝与失败边界)。

## Spring 应用与网关怎样分工

原有 Spring 示例用 `request.getRequestURI().startsWith("/inc/secure/")` 后调用 `signatureVerifier.verify(request)`，只表达“secure 请求需要验签”的分支。它没有提供验证器实现、拦截器注册、其他路径的处理或完整认证授权链，不能作为可直接上线的配置。

实际使用 Spring Security 时，应用应提供 `SecurityFilterChain`，明确内部路由的匹配范围、认证方式、权限要求和未匹配请求的处理。多条过滤链还要核对优先级与兜底，避免内部请求落到另一条宽松链或没有匹配到任何链。认证身份恢复、权限加载与 Wind 组件的组合见 [Security HTTP 接入](https://github.com/fengwuxp/wind-security/blob/main/docs/guides/authentication.md#将-http-请求接入功能权限判断)。

原 Gateway 示例的三个元素如下，保留用于识别其意图：

| 配置元素 | 含义与缺少的条件 |
| --- | --- |
| 路由 ID `inc-secure` | 配置标识，不是安全控制 |
| `Path=/inc/secure/**` | 匹配所选路径；仍需明确转发目标、重写行为与其他路由 |
| `InternalSignatureVerify` | 自定义过滤器名称，原例没有实现；不是 Wind 或 Spring Cloud Gateway 自动提供的内置能力 |

采用网关验签时，应实现并注册相应过滤器，验证失败即终止转发。重写前后参与签名的路径必须与调用方一致，不能在网关已经放行后让请求经另一条路由绕过。选择应用侧验签时，则将当前签名过滤器接入实际受保护范围，并避免同时被 Servlet 容器和 Security 链重复注册。这里的网关与 Servlet 过滤器是不同运行模型，不能把类名或配置名直接互换。

### 当前 Wind 提供的组件边界

Integration 的 `WindInternalApiConstants` 提供 `/inc`、`/inc/basic`、`/inc/secure` 字符串；它不配置网络和过滤链。Security 提供请求匹配与权限判断组件，也不自动把这些前缀接成应用的 HTTP 安全策略。

尤其不能单独依赖 `WebRequestAuthorizationManager` 建立认证要求：它对空认证、未认证或空权限集合存在允许分支。受保护路由需组合独立认证条件，并确保权限加载失败不会被转换为空权限。完整用法在所属项目的认证指南中维护。

IP 控制属于附加条件。当前 `IpAccessControlFilter` 的严格模式检查地址格式，不验证代理是否可信；默认非严格模式在来源 IP 缺失时允许通过。启用名单时还需核对实际白名单规则，不能只配置黑名单就推断其余地址可访问。代理应清洗外部伪造的转发头，应用依据可信代理链取得来源地址。`PathPatternDelegatingFilter` 的排除匹配只表示跳过被委托过滤器，不表示拒绝 HTTP 请求。

## 用拒绝结果验证接线

联调时使用测试身份与无破坏性的测试操作，既验证允许访问，也验证业务没有在拒绝路径上执行：

| 场景 | 应确认的结果 |
| --- | --- |
| 从非约定入口访问 `/inc`，或绕过网关直连 | 无法绕过访问控制进入内部业务 |
| 缺少凭据、凭据过期或调用服务已停用 | 请求被拒绝，业务未执行 |
| 已认证但无接口权限，或访问其他租户／对象 | 在相应授权边界拒绝 |
| secure 请求缺少签名、篡改已签内容、过期或重放 | 按接口约定拒绝；不能把当前 nonce 实现当作已覆盖重放 |
| 伪造代理 Header、改写路径或命中排除规则 | 不能改变调用身份、降低等级或跳过所需检查 |
| 身份、权限或验签依赖故障 | 保留失败，不降为匿名／公开调用 |
| 合法调用与允许的业务重试 | 返回约定结果，副作用和幂等行为符合业务契约 |

记录必要的调用者标识、接口、结果和关联信息用于排查；不记录密钥、令牌或完整敏感正文。最终应能从实际过滤链、网关／网络规则和拒绝用例说明保护在哪里生效。命名一致、组件存在或单次验签成功，只能证明其中一部分。

[返回开发规范](conventions.md) · [返回 Wiki](../README.md)
