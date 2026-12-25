# 按字段规则隐藏敏感内容

脱敏先确定输出需要保留什么，再选择字段、替换策略和处理入口。例如，客服页面可以显示手机号的头尾，诊断文本只需表明凭据存在。规则负责替换选中的值；是否允许输出、输出到哪里，以及失败后是否继续，由调用方决定。

`wind-object-mask` 提供可直接调用的字符串、JSON、Map 和对象处理能力。HTTP 响应和日志消息复用这些规则，但各自决定调用时机、容器处理及失败行为。已有 HTTP 接线见[响应敏感字段处理](web-server.md#响应写出前处理敏感字段)，日志输出见[消息脱敏](kafka-logging.md#消息脱敏发生在哪里)。

## 先选数据形态与处理方式

在已按[现有项目接入](../getting-started/existing-project.md)管理 Wind 版本的应用中添加依赖：

```xml
<dependency>
    <groupId>com.wind.middleware</groupId>
    <artifactId>wind-object-mask</artifactId>
</dependency>
```

| 手中已有的数据 | 处理方法 | 调用后要注意 |
| --- | --- | --- |
| 单个字符串 | 直接使用范围替换或自定义 `WindMasker` | 使用返回值；范围替换不校验手机号或邮箱格式 |
| 协议报文片段、URL 查询串或自由文本 | `KeyValueTextMasker`、`PatternTextMasker` 及 `WindMasker.chain` | 返回新字符串；输出限长时先脱敏再配合 `TextTruncateUtils` 截断 |
| JSON 字符串 | `JsonStringMasker` 按 JSONPath 替换 | 返回新的 JSON 文本，格式与空白可能改变 |
| 以 Map 为根、可包含 List 的可修改数据树 | `MapObjectMasker` 按 JSONPath 替换 | 会修改输入 Map 中命中的内容，包括嵌套数据 |
| 已定义字段规则的 DTO | `ObjectDataMasker` 按字段应用规则 | 默认修改输入对象；需要保留原对象时另选复制方式 |
| 仅需要日志中的文本表示 | 由日志消息转换器调用对象打印器 | 文本输出与业务对象处理是不同入口，见日志指南 |

`WindMasker<T, R>` 表达“把一个值替换成另一个值”；`ObjectMasker` 在此基础上接受一组内部键或路径。JSON／Map 实现将这组值解释为 JSONPath。不要把 Java 字段名、Map 键匹配规则与 JSONPath 混用。

## 明确对象字段与替换策略

可以在应用初始化时集中构造规则，把同一组类型规则交给需要它的处理入口。下面是可放入 `MaskCustomerExample.java` 的独立示例：

```java
import com.wind.mask.MaskRuleGroup;
import com.wind.mask.MaskRuleRegistry;
import com.wind.mask.ObjectDataMasker;
import com.wind.mask.WindMasker;
import com.wind.mask.masker.StringRangMasker;

public class MaskCustomerExample {
    public static void main(String[] args) {
        var groups = MaskRuleGroup.builder()
                .form(CustomerView.class)
                .of("phone", StringRangMasker.phone())
                .of("email", StringRangMasker.email())
                .of(WindMasker.ASTERISK, "password", "captcha")
                .build();
        var registry = new MaskRuleRegistry(groups);
        var customer = new CustomerView();

        new ObjectDataMasker(registry).mask(customer);
        System.out.println(customer.phone);
        System.out.println(customer.password);
    }

    public static class CustomerView {
        public String phone = "13812345678";
        public String email = "reader@example.com";
        public String password = "demo-password";
        public String captcha = "123456";
    }
}
```

输出依次为 `138****5678` 和 `******`，`customer` 本身也已经改变。`phone()` 使用从 0 开始的 `[3, 7)` 区间，`email()` 固定使用 `[2, 9)`；可用 `StringRangMasker.of(begin, end)` 定义其他区间。区间内最多输出 8 个星号，`secret()` 将非空白文本整体替换为 6 个星号。短字符串、空白和 `null` 有保留原值的分支，所以这些方法不承担输入格式验证。

`WindMasker.ASTERISK` 将非 null 值替换为 `******`，`WindMasker.NONE` 保留原值。自定义策略可以传入实现实例或 lambda；策略产生的结果必须适合目标字段的类型。Java 对象规则使用真实字段名；Map 键规则另按键匹配，不应向普通 DTO 字段名称传 JSONPath。

同一类型的规则应集中构造后注册。`registerRule`／`registerRules` 会替换注册表中该类型的已有规则组，不是自动逐字段合并；同一组中重复字段名保留先出现的规则。规则组也会读取类型及字段上的注解，避免依赖多处重复声明来表达覆盖顺序。

## 按路径处理 JSON 与 Map

JSONPath 描述敏感值在数据树中的位置，例如 `$.data.values[0].accessKey`。以下示例可放入 `MaskJsonExample.java`：

```java
import com.wind.mask.masker.json.JsonStringMasker;
import com.wind.mask.masker.json.MapObjectMasker;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MaskJsonExample {
    public static void main(String[] args) {
        var paths = List.of("$.data.accessKey");
        String json = "{\"data\":{\"accessKey\":\"demo-key\"}}";
        String maskedJson = new JsonStringMasker().mask(json, paths);
        System.out.println(maskedJson);

        Map<String, Object> data = new HashMap<>();
        data.put("accessKey", "demo-key");
        Map<String, Object> root = new HashMap<>();
        root.put("data", data);
        new MapObjectMasker().mask(root, paths);
        System.out.println(data.get("accessKey"));
    }
}
```

新的 JSON 中 `accessKey` 为 `******`，原 `json` 字符串不变；第二次输出也是 `******`，原 Map 内的 `data` 已改变。需要保留 Map 原值时，先准备独立副本，再对副本调用；不要只复制最外层 Map 后继续共享嵌套对象。

当前路径处理只替换读取结果不为 null 的路径。路径缺失或值为 null 时不会替换；JSON 字符串为空白或路径集合为空时原样返回。无效 JSON、无效路径表达式可能抛出异常；逐路径读写异常会记录 WARN 后继续，所以调用返回不证明每个敏感值都已隐藏。用实际结构验证所有必要路径，不依赖该能力在任意错误下自动隐藏整段数据。

## 用注解随类型声明规则

字段上的 `@Sensitive` 可独立参与规则发现，不要求类上再加空注解。下面把 Map 和 JSON 字符串中的路径放在相应字段上，可放入 `MaskAnnotatedExample.java`：

```java
import com.wind.mask.MaskRuleRegistry;
import com.wind.mask.ObjectDataMasker;
import com.wind.mask.annotation.Sensitive;
import com.wind.mask.masker.json.JsonStringMasker;
import com.wind.mask.masker.json.MapObjectMasker;
import java.util.HashMap;
import java.util.Map;

public class MaskAnnotatedExample {
    public static void main(String[] args) {
        var value = new RequestView();
        new ObjectDataMasker(new MaskRuleRegistry()).mask(value);
        System.out.println(value.details.get("accessKey"));
        System.out.println(value.payload);
    }

    public static class RequestView {
        @Sensitive(names = "$.accessKey", masker = MapObjectMasker.class)
        public Map<String, Object> details = new HashMap<>(Map.of("accessKey", "demo-key"));

        @Sensitive(names = "$.data.accessKey", masker = JsonStringMasker.class)
        public String payload = "{\"data\":{\"accessKey\":\"demo-key\"}}";
    }
}
```

两个 `accessKey` 都应变为 `******`。类级 `@Sensitive(names = {...}, masker = ...)` 用于列出要处理的对象字段；字段级 `names` 在上例中交给具体 JSON／Map 脱敏器作为路径。

**必须明确替换策略。** 默认 `masker = WindMasker.class` 实际映射为 `WindMasker.NONE`；只写裸 `@Sensitive` 会让字段参与规则识别，但不隐藏其值。空的类级 `@Sensitive` 也不会自动覆盖全部字段。用注解指定自定义实现时，类型需要可访问的无参构造方法；带参数或已配置的实例可通过手动规则注册。

## 处理对象时确认修改和容器范围

默认 `new ObjectDataMasker(registry)` 直接修改命中规则的对象。`ObjectDataMasker.ofDeepCopy(registry)` 在需要处理的分支先调用公共深复制工具；返回值才是处理结果。复制能力依赖对象可被当前序列化器复制，需用应用实际 DTO 验证，不能把它理解为任意对象、任意自定义策略都没有副作用。

对象入口的容器支持有明确范围：

- 对象数组按声明的组件类型决定是否处理；基本类型数组保持原值。
- Collection 按首元素类型决定是否处理，空集合或首元素为 null 时保持原值；不要据此推断混合类型或任意多层容器均已覆盖。
- Map 需要 `Map.class` 规则，当前处理 `HashMap` 及其子类和 `ConcurrentMap`。键为 String、值为 String 时按键规则替换，其他值再进入对象处理；不等同于对任意 Map 数据树应用 JSONPath。
- 普通对象处理的是规则明确列出的字段，不会自动深遍历所有未列出的 DTO 字段。

Map 键规则支持精确匹配及当前匹配器识别的正则表达式；普通名字还有忽略大小写的后缀匹配。例如，名为 `password` 的键规则也可能命中 `loginPassword`。需要精准选择嵌套位置时，优先在 Map 字段上显式配置 `MapObjectMasker` 的 JSONPath，并验证没有误匹配。

对象处理没有“全部成功才修改”的事务语义；自定义策略或反射写入发生异常时，前面已处理的字段可能已经改变。调用方应按输出责任处理异常，不能把原始对象作为默认安全回退。

## 协议文本脱敏与安全限长

下游 HTTP 报错报文、URL 查询串、表单载荷或已截断的 JSON 片段往往无法反序列化为完整对象树。`com.wind.mask.masker.text` 提供预编译的键值对与正则特征脱敏器，可通过 `WindMasker.chain(...)` 或 `andThen(...)` 串联成不可变流水线（任一步骤输入或返回 `null` 时立即短路返回 `null`），再配合 `wind-core` 的 `TextTruncateUtils` 控制输出长度：

- **`KeyValueTextMasker`**：单次处理文本中的 JSON 字符串字段（含末尾被截断的未闭合字符串）、JSON 数值／布尔字段以及 URL 查询串或表单 `key=value`。共享实例 `KeyValueTextMasker.DEFAULT` 预置 `password`、`secret`、`token`、`authorization`、`cookie`、`apiKey`、`accessKey`、`privateKey` 等末尾词段匹配（`key` 与 `signature` 仅整键匹配）；传入自定义键集合 `new KeyValueTextMasker(keys)` 会替换默认集，按驼峰、下划线和中划线词段做字面整键匹配，不把特殊字符解释为正则。
- **`PatternTextMasker`**：按预编译正则在自由文本中做字面替换（替换结果中的 `$` 与 `\` 不会触发正则分组回代）。内置 `PatternTextMasker.httpAuth()`（遮蔽 `Bearer`／`Basic` 凭据，且对纯英文字母的 `Basic` 仅在 Base64 解码含 `:` 时遮蔽以减少普通英文误伤）、`phoneCn()`（11 位大陆手机号）与 `email()`；也可通过 `PatternTextMasker.of(pattern, replacer)` 扩展。
- **`TextTruncateUtils`**：`truncate(text, maxLength[, suffix])` 与 `trimToNullAndTruncate(...)` 按 UTF-16 代码单元限长（含后缀预算），落点遇到代理对时自动回退一位，避免拆出损坏字符；`readUtf8(inputStream, maxBytes)` 按字节上限读取流前缀，若上限恰好切断末尾多字节 UTF-8 字符则忽略残缺尾部而不生成额外替换符，且**不会关闭传入的输入流**。

下面是可独立运行的协议片段脱敏与限长示例：

```java
import com.wind.common.util.TextTruncateUtils;
import com.wind.mask.WindMasker;
import com.wind.mask.masker.text.KeyValueTextMasker;
import com.wind.mask.masker.text.PatternTextMasker;

public class MaskTextExample {
    private static final WindMasker<String, String> PAYLOAD_MASKER = WindMasker.chain(
            KeyValueTextMasker.DEFAULT,
            PatternTextMasker.httpAuth(),
            PatternTextMasker.phoneCn(),
            PatternTextMasker.email());

    public static void main(String[] args) {
        String raw = "POST /pay?access_token=tok_live_99&scene=order "
                + "header=Bearer eyJhbGciOiJSUzI1NiJ9 "
                + "body={\"mobile\":\"13812345678\",\"apiSecret\":\"sec-01\"}";
        String masked = PAYLOAD_MASKER.mask(raw);
        String summary = TextTruncateUtils.truncate(masked, 96, "...");
        System.out.println(masked);
        System.out.println(summary);
    }
}
```

第一行输出中 `access_token`、`Bearer` 令牌和 `apiSecret` 均变为 `******`，手机号变为 `138****5678`，非敏感的 `scene=order` 与空白保持不变；第二行在 96 个代码单元上限内附带 `...` 截断。

对内存中的完整字符串，应**先执行 `PAYLOAD_MASKER.mask` 再调用 `TextTruncateUtils.truncate`**，防止截断位置恰好切掉手机号尾数或邮箱域名导致正则漏匹配。面对未知大小的响应流时，先用 `TextTruncateUtils.readUtf8(stream, maxBytes)` 有界读取前缀再交给脱敏器，并由流持有方在 `try-with-resources` 中关闭底层流。[键值对脱敏](../../object-mask/src/main/java/com/wind/mask/masker/text/KeyValueTextMasker.java) · [正则文本脱敏](../../object-mask/src/main/java/com/wind/mask/masker/text/PatternTextMasker.java) · [安全限长工具](../../wind-core/src/main/java/com/wind/common/util/TextTruncateUtils.java)

## 将规则交给实际输出入口

通用处理使用自己的 `MaskRuleRegistry`；HTTP 响应注册到 `ObjectMaskingResponseBodyAdvice.RESPONSE_BODY_REGISTRY`，日志消息注册到 `MaskingMessageConverter.LOG_MASK_RULE_REGISTRY`。两份输出注册表独立，只有规则确实适用时才分别注册同一组规则；向其中一份注册不会自动配置另一份。

HTTP Advice 使用默认的原地对象处理，按控制器声明返回类型决定是否参与，进一步处理 `ApiResp.data` 或分页记录。日志消息转换器生成对象文本，内置 Map 字段处理具有自己的复制措施；它仍可能在失败时回退原始格式化消息。不能把日志容器覆盖、复制边界或失败行为套到 HTTP，也不能据 HTTP 成功推断日志、MDC 或异常堆栈安全。两处具体装配和验证分别见[HTTP 响应](web-server.md#响应写出前处理敏感字段)与[日志消息](kafka-logging.md#消息脱敏发生在哪里)。

接入时至少用真实字段结构检查命中值、未命中值、短值、空值和错误路径；确认输出值符合需要，并检查原对象是否按预期保留。HTTP 检查实际响应，日志检查实际控制台、文件或 Kafka 消息。规则存在、注解存在或处理方法正常返回，都不能单独证明敏感内容没有输出。

实现和现有测试入口：[对象处理](../../object-mask/src/main/java/com/wind/mask/ObjectDataMasker.java) · [规则注册](../../object-mask/src/main/java/com/wind/mask/MaskRuleRegistry.java) · [对象示例测试](../../tests/src/test/java/com/wind/mask/ObjectDataMaskerTests.java) · [Map 路径测试](../../tests/src/test/java/com/wind/mask/masker/MapObjectMaskerTests.java)。

[返回 Wiki](../README.md)
