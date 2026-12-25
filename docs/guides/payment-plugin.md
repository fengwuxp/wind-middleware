# 接入支付渠道（Wind Payment Plugin · 市楼）

本文面向已有订单、登录及权限控制的服务，说明如何通过 **Wind Payment Plugin（中文名市楼）** 对接外部支付渠道。只有需要支付宝或微信支付的应用才添加本页依赖。插件当前使用 `4.1.0-SNAPSHOT`，与 Wind 4.1 版本线对齐。

## 插件与业务如何配合

支付接口仍由业务服务提供：Security（天关）校验发起人的身份和权限，业务服务保存订单与支付流水，Payment Plugin（市楼）转换渠道请求、验签回调与响应，涉及内部资金账户、复式记账与清结算时衔接 [Wind Funds · 玉衡](https://github.com/fengwuxp/wind-funds)。Integration（阁道）的 `Money` 表达币种金额；配置、追踪和日志沿用 Middleware（天枢）。[项目全景与职责](../reference/wind-projects.md)

## 选择渠道和装配插件

在父 POM 中导入 `com.wind.payment:wind-payment-plugin-dependencies:4.1.0-SNAPSHOT` BOM，在需要调用支付宝的模块添加：

```xml
<dependency>
    <groupId>com.wind.payment</groupId>
    <artifactId>wind-payment-plugin-alipay</artifactId>
</dependency>
```

当前项目没有自动注册所有支付场景的 Starter。支付宝扫码可以在 `bootstrap` 的配置类中，用完整的 `AliPayPartnerConfig` 创建 `QrCodeAlipayPaymentPlugin` Bean；业务代码通过 `PaymentTransactionPlugin` 调用。

| 商户配置 | 来源 |
| --- | --- |
| `appId`、`partner` | 渠道应用与商户配置 |
| `serviceUrl` | 当前渠道环境的网关地址 |
| `rsaPrivateKey` | 应用私钥，由部署环境或凭据服务提供 |
| `rsaPublicKey` | 支付宝公钥 |
| `encryptType`、`charset` | 当前默认 `RSA2`、`UTF-8`，按实际渠道配置核对 |

微信支付添加 `wind-payment-plugin-wechat`，扫码场景使用 `ScanWechatPaymentPlugin`。其 `WechatPayPartnerConfig` 至少需要 `appId`、商户号 `partner` 和商户 API 密钥 `partnerSecret`，签名类型按商户配置设置。当前实现使用微信支付的 XML 接口，接入 API v3 JSON 通知的服务需要另行提供适配。

## 发起支付与处理结果

先准备渠道测试环境的商户、网关和密钥；公钥填写支付宝公钥。由服务端订单生成 `PrePaymentOrderRequest`，填写交易流水号、用户、主题、金额和通知地址，再调用 `preOrder(request)`。金额使用 `new Money(100, CurrencyIsoCode.CNY)` 表示人民币 1 元；返回的扫码结果包含二维码内容，此时订单尚不能记为已支付。

应用提供通知路由，用已保存订单的流水号和金额构造 `PaymentTransactionEventRequest`，将支付宝原始通知参数以 `Map<String, String>` 放入 `rawRequest`，交给插件的 `onPaymentEvent` 处理。业务侧还需核对通知中的应用、收款商户与目标订单归属，随后校验状态、幂等更新订单并提交事务，再用 `getWebHookResponse(...)` 应答。通知重复、请求超时及结果不明时，结合 `queryTransactionOrder` 查证，业务订单和重复处理规则由应用维护。

微信通知的 `rawRequest` 使用原始 XML 字符串。订单金额仍从服务端已保存的支付流水读取，以人民币 `Money` 表示，插件按分校验通知金额。通知必须具有有效签名，`return_code` 与 `result_code` 均为 `SUCCESS` 时才返回 `COMPLETED`。业务按返回状态更新支付流水并提交事务后，再返回 `getWebHookResponse(true)`；处理失败时使用 `getWebHookResponse(false)` 返回渠道失败回执。通知已成功处理过时，应核对同一支付流水并返回成功，避免重复入账。

查单结果的 `transactionSn` 是应用内支付流水号，`outTransactionSn` 是渠道交易号，应分别保存和传递。微信的 `buyerPayAmount` 取现金支付金额 `cash_fee`；未返回时保留空值。可选的 `settlement_total_fee` 是应结订单金额，保留在原始响应中，不能据此填充表示商户实际到账的 `receiptAmount`。

支付宝退款请求分别传入内部支付流水号、渠道交易号和本次退款流水号。提交受理后返回 `WAIT_REFUND`，退款金额保留本次请求值；渠道返回的累计退款额不能作为本次退款额。退款查询只有明确返回 `REFUND_SUCCESS` 才产生退款成功状态，其余状态为 `UNKNOWN`，需继续查证。渠道未提供独立退款号时，`outTransactionRefundSn` 保留空值。

## 多商户与多场景

需要按商户及场景路由时，再使用 `DefaultPaymentTransactionPluginFactory`：先注册平台与场景对应的插件类，再由 `PartnerConfigProvider` 按商户提供 JSON 配置。平台标识接口由应用实现，工厂不会自动扫描注册。[Payment Plugin 源码](https://github.com/fengwuxp/wind-payment-plugin)，公共契约位于 `core/`，渠道实现分别位于 `alipay/`、`wechat/`。接入后应在渠道测试环境验证预下单、查单、通知重复处理及金额不符时的拒绝行为。

[返回快速开始](../getting-started/quickstart.md)
