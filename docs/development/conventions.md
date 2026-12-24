# Java 与项目开发规范

本规范用于新增业务、调整接口和审阅变更：先确定对象职责与调用边界，再组织模块、模型、数据访问和验证。已有公开接口、存储编码及部署名称需要兼容迁移，不因命名或目录调整直接破坏使用方。

当前 Wind 主分支使用 JDK 25、Spring Boot 4.1。Archetype 仍有 Java 21 编译设置，生成工程后需按[快速开始](../getting-started/quickstart.md)核对。本文中的业务名和包名均为示例，不代表模板已生成相应业务实现。

[命名](#应用构件和包的命名) · [模块分工](#模块与包分别表达什么) · [接口与模型](#用接口和模型表达业务行为) · [查询字段](#查询字段表达筛选语义) · [数据库变更](#数据库约束与升级兼容) · [IDE 设置](#在-ide-中统一格式与检查) · [提交前检查](#生成代码审阅与提交前检查)

## 先明确职责，再选择模块

六项设计原则用于判断边界是否合理，不要求每个类都配一个接口或为未来增加策略层。

| 原则 | 在项目中的判断方式 |
| --- | --- |
| 单一职责 | 一个模块或类型的变化是否来自同一类原因，业务规则与外部适配能否分别维护 |
| 开闭原则 | 已经存在的变化能否通过清晰扩展点承接，避免反复修改稳定流程 |
| 里氏替换 | 实现是否仍满足接口的输入、返回、异常和副作用约定 |
| 最少知道原则 | 调用方是否只依赖完成任务所需的协作对象，而非穿透多层内部结构 |
| 接口隔离 | 使用方是否被迫依赖不需要的能力；接口是否对应真实调用任务 |
| 依赖倒置 | 业务通过稳定契约使用外部能力，具体实现的选择留在装配位置 |

已有服务接口时，Controller 和其他服务通过接口协作。数据库实体可以在业务实现内部参与处理，但不作为对外服务或 HTTP 接口的输入或返回模型。模块化的目的在于清楚表达责任与依赖，不是把每几行代码拆成一层。

### 应用、构件和包的命名

Spring 应用名（`spring.application.name`）按项目约定以小写字母开头，使用小写字母、数字和下划线，长度 3–20。以[快速开始](../getting-started/quickstart.md)为例，Maven 构件名是 `wind-demo`，应用名是 `winddemo`，对应的 Nacos 业务配置是 `APP / winddemo.properties`。

应用名也可以写成 `demo_app`。Kubernetes 资源名不接受下划线，部署模板需要显式映射，或从一开始就选用 `demoapp` 这类两边都能使用的名称。已有服务改名时，一并核对配置文件名、日志目录和采集规则。

Maven 坐标按组织、应用和业务归属组织。以下是命名模式，花括号不是可以直接复制的 Maven 值，可选层级没有需要时省略：

```text
groupId:    com.{组织}.{应用}.{可选主模块}.{业务模块}
artifactId: {应用}-{主模块}-{可选业务模块}

业务模块示例：com.example.demo.member / demo-member
核心模块示例：com.example.demo.core   / demo-core
```

第三方依赖版本集中在父 POM 或 BOM，子模块引用时不重复写版本。确有版本例外时在统一依赖管理处说明原因和兼容范围，避免各模块自行覆盖后难以判断最终依赖。

### 模块与包分别表达什么

当前 Archetype 生成七个模块，职责与直接依赖如下。父 POM 还可能带来继承依赖，这张表不等于完整依赖树。

| 模块 | 职责 | 当前直接关系 |
| --- | --- | --- |
| `bootstrap` | 启动类、运行配置和组件装配 | 依赖 `web` |
| `web` | HTTP 入口、参数与响应适配；无 Web 入口的应用可不设此层 | 依赖 `biz`、`core` 及服务端组件 |
| `face` | 对外业务接口，以及契约需要的模型和枚举 | 提供给业务实现和调用方 |
| `biz` | 业务实现和流程，内部使用所需的数据访问对象 | 依赖 `face`、`core`、`infrastructure` |
| `core` | 应用共享的核心抽象、类型和模型 | 避免变成所有代码的随意收纳处 |
| `infrastructure` | RPC、消息、数据库、缓存及流程／规则引擎适配 | 组合具体技术组件 |
| `tests` | 跨模块测试及共享测试配置 | 位于业务依赖上层，按测试范围引用模块 |

多个业务确需共享通用工具时可以设置 `common`，但当前七模块模板没有它，不必为对齐目录新增空模块。当前模板只是启动与简单服务样例，没有完整 Entity、Mapper、DTO、Query 骨架；实现类直接在 `biz` 包，也没有现成 `impl` 包。

一个业务包内部可以按下列职责组织；跨模块时，将服务契约及其模型放在 `face`，实现、持久化细节留在相应实现侧，不为保留这棵包树制造循环依赖：

```text
业务包/
├── dal/
│   ├── entity/       持久化实体，旧工程也可能叫 entities
│   ├── enums/        持久化内部枚举
│   └── mapper/       数据库 Mapper
└── services/
    ├── impl/         服务实现
    ├── mapstruct/    对象转换
    ├── model/
    │   ├── dto/      返回模型
    │   ├── request/  创建、修改等输入
    │   └── query/    查询条件
    └── 服务接口
```

模块名与包名不是一一对应的强制关系。现有 `web` 在 Maven 上依赖 `biz`，编译器并未阻止它直接使用实现类；通过接口协作仍需在设计和审阅中落实，不能把依赖图当作已经自动执行的隔离检查。

实体访问、领域写入、领域查询和业务场景需要分别承担责任时，按[服务职责与分层](service-design.md)选择服务类型及调用方向。简单业务不必经过四层转调，模块名称也不表示已经完成领域分层。

## 用接口和模型表达业务行为

创建和修改不区分时使用 `saveXxx`；区分时使用 `createXxx`、`updateXxx`。删除按语义命名为 `deleteXxxById` 或 `deleteXxxByIds`。请求模型对应 `SaveXxxRequest`、`CreateXxxRequest`、`UpdateXxxRequest`，条件对象使用 `XxxQuery`，返回对象使用 `XxxDTO`。

签名要表达实际结果：创建可返回生成的 `Long` 主键；没有额外返回数据的修改、状态变更或批量删除可以返回 `void`；单项返回 DTO，条件分页返回 `Pagination<DTO>` 或公共分页契约。服务内部使用 Entity／DO 不表示可以把它直接作为接口契约，生成的字段也要按调用方需要裁剪。

`@NotNull`、`@NotEmpty` 等注解可以声明 ID、批量 ID 和模型的前置条件，但注解存在不等于运行时验证已经发生。实际入口应按其协议和 Spring 接线完成校验，业务存在性、状态和访问范围仍由对应业务操作判断。

### 查询名称同时说明空结果的责任

下表适用于 Service、Application Service、Domain Service，不要求 Controller、Mapper 或 Repository 全部采用同一命名。新服务按业务语义选择动词，不把数据库执行方式写进服务名称。

| 动词 | 契约 | 命名示例 |
| --- | --- | --- |
| `get` | 必须存在，找不到抛业务异常；不返回 Optional | `getMember(id)`、`getOrderByOrderNo(orderNo)`、`getCurrentTenant()` |
| `find` | 允许不存在，返回 Optional，或明确标注可空 DTO | `findMemberByEmail(email)`、`findInviteCode(code)` |
| `query` | 按 `XxxQuery` 条件返回列表或分页；列表空结果返回空集合，不返回 null | `queryMembers(query)`、`queryMemberPage(query)` |
| `exists` | 只回答是否存在，返回 boolean | `existsMemberByEmail(email)` |
| `count` | 返回数量，使用 long | `countMembersByStatus(status)` |
| `stats`、`summary` | 返回有明确业务含义的统计／汇总 DTO | `statsMemberOrders(memberId)`、`summaryDailyOrders(date)` |

`get` 按“对象＋可选唯一条件”命名，不能用 `getMemberList` 掩盖集合语义；`find` 表示可选结果，不给保证存在的接口取 `find` 名称；分页不要叫 `findMemberPage`。服务层也不用 `select`、`load`、`fetch` 表达 Repository／SQL 操作。聚合结果使用 `stats` 或 `summary`，不混成普通 `queryXxxStats`。

`query` 使用对象复数，或明确的 List／Page 后缀；即使名称中有 `ByUserId`，条件也放入 `XxxQuery`，不散落为一组临时参数。例如以下接口假设应用已定义 `MemberDTO`、`MemberQuery`、`MemberStatus`、`MemberStatsDTO` 和 `DailySummaryDTO`，只展示服务契约：

这里的 `MemberQueryService` 未预设服务分层；若实际承担领域读模型职责，按[服务职责与分层](service-design.md)命名为 `MemberDomainQueryService`，不因本例另建一层。

```java
import com.wind.common.query.supports.Pagination;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface MemberQueryService {
    MemberDTO getMember(Long id);

    Optional<MemberDTO> findMemberByEmail(String email);

    List<MemberDTO> queryMembers(MemberQuery query);

    Pagination<MemberDTO> queryMemberPage(MemberQuery query);

    boolean existsMemberByEmail(String email);

    long countMembersByStatus(MemberStatus status);

    MemberStatsDTO statsMemberOrders(Long memberId);

    DailySummaryDTO summaryDailyOrders(LocalDate date);
}
```

选择可空 DTO 时，以 `org.jspecify.annotations.Nullable` 等项目实际采用的注解写清契约；不要同时宣称“允许空”又强制存在。旧项目中的 `queryXxxById` 可作为既有接口保留，但新服务用 `get`／`find` 表达存在性，不自动改名或改变旧调用方依赖的返回、异常语义。这个区分也不要求为命名额外拆出一套查询服务。

审阅查询接口时确认五件事：结果是否可空，动词是否与此一致，集合／分页是否使用 query，对象缺失由谁处理，名称是否表达业务含义而非技术取数动作。返回模型仍遵守 DTO 边界，不因为使用 `get` 就暴露持久化实体。

### 枚举编码要稳定且明确

与数据库或前端交互的枚举需要稳定、可区分的编码和描述；内部枚举实现 `com.wind.common.enums.DescriptiveEnum` 表达说明。旧工程曾使用 `DescriptiveCodeEnum`，当前 Middleware 不提供该接口，迁移时核对应用自己的定义，不添加不存在的 import。持久化编码不能依赖枚举声明顺序，也不能让不同含义共用同一标识。

例如使用当前 MyBatis-Flex 的 `@EnumValue` 标记持久化编码字段。下面是可独立声明的枚举，放在应用相应枚举包；数字只表示示例契约，不要求已有字符串编码改成数字：

```java
import com.mybatisflex.annotation.EnumValue;
import com.wind.common.enums.DescriptiveEnum;

public enum ExampleStatus implements DescriptiveEnum {
    ENABLED(1, "启用"),
    DISABLED(2, "停用");

    @EnumValue
    private final Integer code;
    private final String desc;

    ExampleStatus(Integer code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public Integer getCode() {
        return code;
    }

    @Override
    public String getDesc() {
        return desc;
    }
}
```

`@EnumValue` 只解释当前 ORM 的存储选择，不能据此认定 JSON 会自动输出该编码。旧工程采用过 MyBatis-Plus 的同名注解，两者包名和实现不同。保持现有 JSON 与数据库协议稳定，新增字段优先考虑可读的字符串编码；选择 `varchar` 不等于承诺它与整数具有相同性能。

### 转换器只负责模型转换

MapStruct 接口按 `XxxConverter` 命名，方法使用 `convertToXxx`，只负责对象转换，不放数据库访问或业务流程。`services.mapstruct` 的转换器与 `dal.mapper` 的数据库 Mapper 职责不同。

下面假设应用已经有三个对应模型，只展示转换接口。源码中的字段和映射注解按实际模型补齐，不能只靠同名复制决定外部可以读取或修改哪些字段：

```java
import org.mapstruct.Mapper;
import org.mapstruct.factory.Mappers;

@Mapper
public interface ExampleConverter {
    ExampleConverter INSTANCE = Mappers.getMapper(ExampleConverter.class);

    ExampleEntity convertToEntity(CreateExampleRequest request);

    ExampleDTO convertToDTO(ExampleEntity entity);
}
```

这采用静态 `INSTANCE` 获取生成实现，不会自行注册 Spring Bean。若项目采用 Spring component model，则按既有配置生成并注入，不混用两套装配方式。编译时还需运行 MapStruct 注解处理器。[MapStruct 官方说明](https://mapstruct.org/documentation/stable/reference/html/)

### 断言表达业务前置条件

应用业务异常使用或继承 `com.wind.common.exception.BaseException`。简单前置条件优先用 `AssertUtils`，避免为一次判断写重复的异常分支。例如下面是已有方法中的语义片段，`id`、`name` 为输入参数：

```java
AssertUtils.notNull(id, "id 不能为空");
AssertUtils.hasText(name, "name 不能为空白");
```

导入类型为 `com.wind.common.exception.AssertUtils`。这些 String 消息重载在条件不满足时抛出 `BaseException`，`hasText` 会拒绝 null、空串和纯空白。带逻辑删除的结果，先确认对象存在，再读取删除标记并拒绝已删除对象，不能先对可能为空的结果调用方法。

例如在保证存在的业务查询中，`result` 是已经取得的对象，删除标记为 boolean；先检查对象，再判断状态：

```java
AssertUtils.notNull(result, "记录不存在");
AssertUtils.isFalse(result.getDeleted(), "记录不存在或已删除");
```

这些断言方法返回 void，不返回被检查对象，也不是依赖 `-ea` 开启的 Java `assert` 语句。对 `find` 的不存在分支，应按 Optional／可空契约返回，不复用上面保证存在的断言。

业务不满足、外部服务故障与程序缺陷需要保留各自含义，不把所有异常吞掉或转换为同一种业务错误。日志中的用户名、手机、密码、银行卡号等必须按字段语义脱敏；请求体、对象参数及异常信息也需要检查，不能只遮盖密码字段。[日志输出与脱敏](../guides/kafka-logging.md)

## 数据访问、时间和数据库变更

### 查询字段表达筛选语义

`XxxQuery` 的字段使用 `<field><OperatorSuffix>`：默认等值不加后缀，例如 `status`、`name`；其余条件使用明确的后缀。字段名表达调用方希望筛选什么，不表达 SQL 如何拼接。

| 类别 | 后缀与例子 | 条件含义 |
| --- | --- | --- |
| 等值 | 无后缀：`status` | 等于给定值 |
| 不等值 | `Ne`：`statusNe` | 不等于给定值 |
| 集合 | `In`：`statusIn`；`NotIn`：`statusNotIn` | 包含于／不包含于指定集合 |
| 包含文本 | `Contains`：`nameContains` | 包含给定文本，对应 `%值%` 匹配意图 |
| 文本前后缀 | `StartsWith`：`codeStartsWith`；`EndsWith`：`emailEndsWith` | 以给定文本开头／结尾，对应 `值%`／`%值` |
| 自定义匹配 | `Like`：`nameLike` | 明确允许调用方提供 LIKE 模式时使用 |
| 比较 | `Gt`、`Gte`、`Lt`、`Lte`：如 `amountGte` | 分别为 `>`、`>=`、`<`、`<=` |
| 下界与上界 | `Min`：`createdAtMin`；`Max`：`createdAtMax` | 分别包含下界和上界，即 `>=`、`<=` |
| 闭区间 | `Between`：`amountBetween` | 同时给出并包含两个端点 |
| 空值 | `IsNull`：`deletedAtIsNull`；`IsNotNull`：`deletedAtIsNotNull` | 筛选 SQL NULL／非 NULL |

以上共 16 个后缀，默认等值另算。模糊匹配优先采用含义直接的 `Contains`、`StartsWith`、`EndsWith`；只有确需暴露模式匹配时才使用 `Like`，不是把所有搜索都改成“包含”。接口应说明 `%`、`_` 等字符是普通文本还是通配符，并由条件装配正确转义和绑定。

时间、金额和数量范围统一使用后缀 `Min`／`Max`，例如 `createdAtMin`、`amountMax`，不使用含糊的 `createdAtStart`／`createdAtEnd`，也不把字段改成前缀式 `minCreatedAt`。`Between` 只规定闭区间含义，Java 类型、缺少端点和顺序错误如何处理仍需接口明确。

下面是完整查询模型示例，使用项目已有的 Lombok 生成访问器；它只声明业务筛选条件，分页可以另行组合公共选项。`amountBetween` 和两个空值开关用于展示需要明确约定的边界，不是框架自动生成的字段。

```java
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
public class UserQuery {
    private Integer status;
    private String nameContains;
    private BigDecimal amountMin;
    private BigDecimal amountMax;
    private LocalDateTime createdAtMin;
    private LocalDateTime createdAtMax;
    private List<Integer> statusIn;
    private List<BigDecimal> amountBetween;
    private Boolean deletedAtIsNull;
    private Boolean deletedAtIsNotNull;
}
```

本例选择以下接口契约，应用必须在条件构造和校验中实现它们；这些约定不是 Wind 的默认解析行为：

- null 字段表示不添加该筛选，已给出的不同条件按 AND 组合；`status` 与 `statusIn` 同时出现时取两者交集。
- 非 null 的 `statusIn` 必须非空且不含 null；空集合拒绝处理，不能悄悄丢弃条件后扩大查询范围。`nameContains` 为空白时同样拒绝，按普通文本匹配其中的 `%`、`_`。
- `amountMin`／`amountMax` 和 `createdAtMin`／`createdAtMax` 允许只给一端；两端都有值时下界不能大于上界。日期时间按接口约定的服务端系统时区解释，跨系统场景另行明确时区或偏移。
- `amountBetween` 必须恰好包含两个非 null 金额，顺序为下界、上界且下界不大于上界；本例不允许它与 `amountMin`／`amountMax` 同时出现。
- `deletedAtIsNull`、`deletedAtIsNotNull` 仅在 true 时启用；false 和 null 都不添加条件，两个开关不能同时为 true。false 不自动变成另一个空值条件。

其他接口可以选择不同的空集合或 Boolean 语义，但必须明确写出并验证，不能只靠后缀猜测。`Ne`、`NotIn` 等普通比较也不自动包含 SQL NULL；需要空值分支时，用明确的空值条件组合。

当前 `WindQuery` 管分页、排序与总数策略，`XxxNameRefs` 提供表列元数据，Integration 的 `MybatisQueryHelper.from(...)` 主要组装排序；它们不会根据这张表自动把任意 Query 转成 SQL。应用仍需将实际筛选字段显式映射到受控列和参数化条件。

代码生成期存在有限例外：当前生成器会为 `gmtCreate`／`gmtModified` 生成 `Min`／`Max` 字段，模板对部分 `Date`／`LocalDateTime` 条件输出 `ge`／`le`，其他分支常按等值生成。这不是支持全部后缀的通用运行时解析器，生成代码仍需逐项审阅。未来采用反射 Parser 或 Specification 时，也需要独立定义类型、空值、授权范围和兼容契约，字段命名本身不会启用该能力。

### 分页和排序使用公共契约

业务条件放在 `XxxQuery` 中，分页选项按需要组合或继承公共查询模型，不在每个接口重复定义一套分页字段。当前 `AbstractPageQuery<OrderField extends QueryOrderField>` 默认页码为 1、大小为 20、类型为 `QUERY_BOTH`；默认上限为 8192，旧示例的 5000 不再是当前默认。全局修改上限使用 `configureMaxQuerySize`，参数必须为正数。

最大页大小检查不等于所有参数验证：当前 setter 只限制不超过最大值，入口仍需核对页码、大小等是否合法。排序字段由服务端白名单映射为列，`orderFields` 与 `orderTypes` 按位置一一对应。例如：

```json
{
  "orderFields": ["GMT_MODIFIED"],
  "orderTypes": ["DESC"]
}
```

`QueryOrderType.ASC`、`DESC` 分别表示升序和降序；`DefaultOrderField.GMT_CREATE`、`GMT_MODIFIED` 分别映射 `gmt_create`、`gmt_modified`。业务可定义自己的 `QueryOrderField`，但不能允许调用方直接传 SQL 列表达式。当前 `shouldOrderBy()` 要求一到两个排序字段、方向数组非空且等长；旧的 `requireOrderBy` 名称和只检查非空等长的实现不再适用。入口按接口约定处理无效排序，不依赖不完整数组。

页码、游标、总数及稳定排序详见[分页查询与游标翻页](../guides/pagination-and-cursors.md)，持久层执行详见 [Integration 查询指南](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/mybatis-flex.md#query)。公共分页模型不自动完成数据库查询。

### 使用字段引用，并区分未修改与写入 null

MyBatis-Flex 查询不使用 `LambdaQueryWrapper`，按项目生成的 `XxxNameRefs` 字段常量或明确的字段元数据构造条件。`setRaw` 只用于受控表达式，禁止将不可信字符串或 SQL 参数拼入其中；调用值应走参数绑定，不因采用 Wrapper 就认为已消除注入问题。

以下表格限定于当前 MyBatis-Flex `BaseMapper`，其他服务封装可能采用不同默认值：

| 调用 | null 字段与分支 |
| --- | --- |
| `insert(entity)` | 不忽略 null 字段 |
| `insertSelective(entity)` | 忽略 null 字段 |
| `update(entity)` | 默认忽略 null 字段 |
| `insertOrUpdate(entity)` | 按主键是否有值选择插入或更新，不先查询记录是否存在；不忽略 null |
| `insertOrUpdateSelective(entity)` | 同样按主键分支，并忽略 null |

更新时通常使用 selective 语义表达“未提供的字段保持原值”。插入时忽略 null 则让数据库按默认值或其他约束处理该列。业务明确清空字段时需要显式处理，不能依赖忽略 null。选择不忽略 null 的更新时，逐项确认允许写入的列，避免顺带清空 `gmt_modified` 等字段。

插入实体时需要自动填充租户、工作空间等字段，见 Wind Integration 的[插入监听器](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/mybatis-flex.md#insert-listeners)。

### 时间类型和格式要对应实际语义

日期时间优先使用不可变的 `java.time` 类型：`LocalDateTime` 表示不带时区的日期时间，`LocalDate` 表示日期，`LocalTime` 表示一天中的时间。它们不是所有旧 `Date` API 的直接替代；跨系统表达一个时间点时，还需明确时区或偏移。未另作约定时采用服务端系统时区，不从 `gmt_create` 等字段名推断存储的是 UTC。

使用 WindJson 或显式注册 Wind 时间模块时，基础格式为 `LocalDateTime` 的 `yyyy-MM-dd HH:mm:ss`、`LocalDate` 的 `yyyy-MM-dd`、`LocalTime` 的 `HH:mm:ss`。当前日期时间输出在纳秒非零时还会追加小数秒。这个格式说明不代表所有 Spring MVC Controller 默认都装配了同一模块，需要核对实际 JSON mapper。

对需要覆盖 JSON 字段格式的已有模型，可声明：

```java
@com.fasterxml.jackson.annotation.JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
private java.time.LocalDateTime gmtCreate;
```

这是字段片段，不是完整类。`JsonFormat` 作用于 JSON 映射，不负责 URL/query 参数绑定；后者需按 Spring 的 `DateTimeFormat` 或 ConversionService 配置。格式能解析不代表时区语义已经确定。

### 数据库约束与升级兼容

业务唯一规则必须有对应唯一键或联合唯一键，不能只靠“先查再插”维护唯一性。采用 Wind MySQL 表约定的新表，公共字段按下表确定；其他数据库和存量表按实际模型及迁移要求处理：

| 字段 | 类型与要求 |
| --- | --- |
| `id` | `BIGINT`，主键，必需 |
| `gmt_create` | `DATETIME`，创建时间，必需 |
| `gmt_modified` | `DATETIME`，修改时间，必需 |
| `creator`、`modifier` | 可选，类型与项目的主体标识保持一致 |
| `order_index` | `INT`，可选，用于显式业务排序 |

旧写法 `BIGINT(20)`、`INT(11)` 中括号内的值是历史整数显示宽度，不是数值容量，不按它判断主键范围。

新增字段必须兼容旧数据与旧应用：必填字段应有正确的业务默认或完成回填后再收紧约束；无法给出真实默认时，先允许为空并安排后续迁移，不能用占位值伪造业务事实。改名或删除字段时，先发布兼容代码并验证生产使用方，再执行破坏性 DDL，避免预发数据库变更影响仍在运行的旧版本。

## 在 IDE 中统一格式与检查

本规范以阿里巴巴 Java 开发手册的编程、异常日志、测试、数据库和工程结构要求为基础，结合本文明确的项目规则使用。旧附件是早期 PDF，不代表当前最新版，也不能据此声称全部规则已由工具自动执行；查阅上游维护的[手册与 P3C 项目](https://github.com/alibaba/p3c)时，注明团队采用的版本。

### 检查工具与格式来源

| 工具 | 规范要求与使用条件 |
| --- | --- |
| Alibaba Java Coding Guidelines（XenoAmess TPM） | 开发环境必装的规约检查工具；使用第三方维护版时核对插件来源与 IDE 兼容范围 |
| SonarLint，现名 SonarQube for IDE | 开发环境必装的静态分析工具；按当前 IDE 支持版本安装并分析实际修改 |
| QAPlug-FindBugs | 旧工具链中的选装项，先核对目标 IDE、JDK 与项目字节码兼容性，不要求安装不兼容版本 |
| Find Security Bugs | 按需补充安全缺陷检测，当前与 SpotBugs 集成，不代替业务访问控制审阅 |
| google-java-format | 格式参考或团队选定的 formatter；启用前确认与项目已有风格一致，不因个人插件设置全仓重排 |

工具入口：[XenoAmess P3C](https://github.com/XenoAmess/p3c)、[SonarQube for IDE](https://docs.sonarsource.com/sonarqube-for-intellij/getting-started/installation)、[Find Security Bugs](https://find-sec-bugs.github.io/download.htm)、[google-java-format](https://github.com/google/google-java-format)。这些要求是开发环境与审阅约定；当前仓库没有统一 formatter 配置或 Checkstyle／SpotBugs 等构建执行，不能把本机插件安装说成 CI 已有门禁。

### 导入与类型模板

在 `Settings → Editor → Code Style → Java → Imports` 中，将 `Class count to use import with '*'` 和 `Names count to use static import with '*'` **都设为 99**。旧截图中的静态导入值为 9，与正文要求不同，此处统一按 99／99。启用单类导入并检查 `Packages to Use Import with '*'` 列表；99 是折叠触发阈值，不是绝对禁止所有星号导入的语法规则。[IDEA 导入设置](https://www.jetbrains.com/help/idea/creating-and-optimizing-imports.html)

在 `Settings → Editor → File and Code Templates` 配置类型模板。类、接口、枚举和注解类型都应有类型说明及作者信息；说明应写职责和边界，不只复述名称。下面是类模板，创建后替换说明文字，并核对 `${USER}` 是否为项目采用的作者标识：

```text
#if (${PACKAGE_NAME} && ${PACKAGE_NAME} != "")package ${PACKAGE_NAME};#end
#parse("File Header.java")
/**
 * 类型的职责与边界说明。
 * 创建时间：${YEAR}-${MONTH}-${DAY} ${TIME}
 *
 * @author ${USER}
 */
public class ${NAME} {
}
```

旧模板使用 `@date` 记录创建时间，但它不是标准 Javadoc 标签。本文用普通说明保留时间信息；需要表达引入版本时可以使用标准 `@since`。已有工程若有自定义标签处理按其配置维护，不为套模板批量修改旧注释。接口、枚举和注解模板复用同一说明块，再使用各自的类型声明。

## 生成代码、审阅与提交前检查

可以按实体和模型配置生成 DTO、Request、Query、基础 CRUD 服务与 Controller，以减少机械输入。生成程序使用单独的 `main` 入口，避免普通测试阶段触发写文件；将结果放到例如 `tests/target/codegen-result` 的独立输出目录，再逐项检查并移入所属业务包。

配置基础包、输出路径和请求前缀时使用本项目值。生成后删除不应开放的字段，修订查询、权限、状态、事务与错误处理，再编译和验证；输出目录存在只能证明生成了目录，不代表生成代码或业务已经完成。当前模板没有自动提供全部领域骨架，生成器 API 和入口以实际工具版本为准。[服务代码生成器](../../tools/mybatis-flex-codegen/src/main/java/com/wind/tools/mybatisflex/codegen/DefaultServiceCodeGenerator.java)

测试优先调用公开业务接口，断言真实结果和失败行为。跨模块测试放 `tests`，组件单元测试沿用所在模块的 `src/test`；不为旧“全部集中”的约定移动现有测试。旧名称约定为 `XxxTest` 与 `testMethodWithCase`，当前仓库也支持 `XxxTests`。JUnit、H2、基类与按需上下文、资源加载及可测性标记的使用见[测试与验证](testing.md)。

提交前核对本次变更的契约、分层、输入与空值、枚举编码、SQL 条件、数据库升级、时间语义和日志脱敏，再检查格式和测试证据。关注用例的失败、边界与兼容，不以目录齐全、生成成功或单一绿色任务替代结果。

早期团队分支命名曾采用 `feature_xx` → `feature_xx_{开发者缩写}`，或单一开发分支 `dev_{开发者缩写}`。它们是工作流示例，不覆盖当前仓库已确认的分支规范；实际分支、提交与合并流程按项目约定执行。

日志级别、异常记录与脱敏见[日志编写规范](logging.md)；分支协作、PR、发布标签及回退见 [Git 协作流程](git-workflow.md)。

需要进一步学习架构认知、SOLID、整洁代码、常见缺陷、异常与安全、REST、日志、Git、数据库及时区时，围绕实际变更查阅相应的一手资料。本文承接的是已明确的项目规则，不把相关阅读目录中的整本书或外部手册当作已经采用、自动检查的规则全集。

[返回 Wiki](../README.md)
