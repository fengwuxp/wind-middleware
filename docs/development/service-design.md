# 服务职责与分层

服务名称应让调用者看出它负责一个对象、一个领域操作，还是一段业务流程。分层用来分清规则、数据访问和编排的责任；只有新增边界能解决真实的变化或协作问题时才拆分，不能把一次简单调用变成四层原样转发。

本文区分实体基础服务、领域写服务、领域查询服务和场景应用服务。它们支持按领域职责组织代码，也便于需要时分离读写；采用这些名称不等于已经完成 DDD 或 CQRS，更不要求另建独立读库、消息总线或四套接口。

## 按正在解决的问题选择服务

| 类型 | 主要责任 | 命名与典型行为 | 不应承担的工作 |
| --- | --- | --- | --- |
| 实体基础服务 | 封装实体的基础访问、简单条件与自身完整性 | `UserService`：get、find、query、save 等基础操作 | 跨聚合业务流程、多个用例的编排 |
| 领域写服务 | 保护聚合规则，执行状态变化和领域操作 | `UserDomainService`：create、update、enable、disable、bind、unbind、freeze、unfreeze、close、cancel | DTO 列表、分页和报表读模型；绕过基础服务直查 Mapper |
| 领域查询服务 | 组织详情、列表、分页、统计和跨实体读模型 | `UserDomainQueryService`：get、find、query、stats、summary | 修改状态、调用领域写服务、执行 save／update |
| 场景应用服务 | 编排用户或系统完成一件事所需的步骤 | `UserLoginApplicationService`：login、register、pay、submit 等用例 | 复制领域规则、绕过服务契约直接查询 Repository／Mapper |

`get`、`find` 与 `query` 对存在性和结果形态的约定，统一遵守[查询方法命名](conventions.md#查询名称同时说明空结果的责任)。对外服务输入使用 Request／Command／Query，返回 DTO、Result、标识或明确的命令结果，不把持久化 Entity／DO 传给外部调用者。

新增业务服务按这四类职责命名，不再用 `Manager`、`Facade`、`BizService` 等含糊名称掩盖责任。这个约定不要求改名已有框架类型、第三方类或 `biz` 模块；既有公共接口也要先核对使用方和兼容性，再决定是否迁移。

## 四类服务各自守住什么

### 基础服务仍然保护自身数据

基础服务提供 CRUD、单项查找、简单条件列表或分页等实体访问能力。例如 `UserService` 可以有 `getUser(id)`、`findUserByEmail(email)`、`queryUserPage(query)`、`saveUser(request)`，由其实现封装 Repository／Mapper。

“基础”不等于“没有业务约束”。它仍需保护自己负责的实体完整性、唯一性和并发条件，不能允许上层绕过这些不变量写入任意状态。基础服务不承接跨聚合规则，但也不能把本应由它守住的约束推给每个调用方重复实现。事务不能单独消除并发竞争，唯一键、状态条件或版本约束仍应与实际写入一起考虑。

早期规范用“两表以内 join”提醒基础读取不要变成复杂报表。这是复杂度判断的提示，不是 SQL 框架能力上限；两张表也可能包含复杂业务规则，三张表也不自动意味着某个固定层次。需要跨实体读模型时，先确定查询契约和归属，再由明确的基础读取能力承接实际数据访问，不把复杂 SQL 隐藏在通用 `get` 方法里。

### 领域写服务负责对象怎样变化

领域写服务组织聚合状态变化、规则校验及需要协调的基础服务，并明确事务和领域事件的边界。例如以下是方法语义示例，Request／Command 类型由应用定义：

| 示例签名 | 应表达的责任 |
| --- | --- |
| `Long createUser(CreateUserCommand command)` | 校验创建规则并返回新标识；创建返回结果不等于执行一个详情查询 |
| `void disableUser(DisableUserCommand command)` | 校验当前状态与禁用规则，再执行变更 |
| `void bindEmail(BindEmailCommand command)` | 保护绑定相关的领域约束，而非仅改一个字段 |

这类服务可以使用 create、update、bind、freeze 等业务动词，不以 get、find、query、list、page 命名读模型方法。登录流程通常包含身份核验、凭据处理与会话等步骤，不能仅因作用于用户就放进名为 `UserDomainService` 的类。

### 领域查询服务负责读模型

详情展示、列表、分页和统计可以由 `UserDomainQueryService` 提供，例如 `getUserDetail(id)`、`findUserDetailByEmail(email)`、`queryUserPage(UserPageQuery query)`、`statsUser(id)`。分页结果使用项目公共 `Pagination<UserDTO>` 等契约，避免向调用方泄漏 ORM 分页对象。

采用完整分层时，它通过基础服务的读取契约取数，负责组合为 DTO／展示模型。需要时使用只读事务，但“只读”是行为责任，不是方法名或注解可以替代的约束。不得在查询中修改状态或调用领域写服务；复杂读取也不应被拆成大量逐条调用而产生不必要的重复查询。

### 场景应用服务负责业务怎样走

登录、注册、支付、下单、风控决策或工单流转，表达的是用户或系统完成一件事。场景应用服务接收用例输入，编排所需领域服务，确定用例层面的事务／失败边界，最后交付 DTO 或 Result；领域自身的规则仍交给对应服务维护。

例如 `UserLoginApplicationService` 可以包含 `loginByPassword(UserAuthPasswordRequest request)`、`loginWithInside(UserAuthWithInsideRequest request)`、`logout(LogoutCommand command)`。这些名称只示意不同登录与退出场景；内部调用也必须执行该场景要求的身份核验与授权，`Inside` 不表示绕过认证。

应用服务既可以编排领域写服务，也可以调用领域查询服务完成用例需要的读取；不能为了减少一次调用就直接访问 Mapper，更不能在应用服务和领域服务中复制同一条核心规则。

## 明确调用方向，但不强迫每次经过所有层

采用完整分层时，默认调用方向为：

```text
Controller
  → ApplicationService
      → DomainService（领域写）      → 实体基础 Service → Repository／Mapper
      → DomainQueryService（领域读）→ 实体基础 Service → Repository／Mapper
```

领域读与领域写不互相调用；需要两者协作的用例，由应用服务编排。Repository／Mapper 的直接使用集中在基础服务实现侧，数据约束和数据访问策略有明确归属，不在每一层各写一套。

这张图描述已经选择完整分层的工程。当前 Archetype 只有 `face` 接口、`biz` 实现和 Controller 的简单示例，没有预先生成这四层。简单业务中的现有 `ServiceImpl` 可以直接使用 Mapper 并保护自身规则；若新加一层只会原样转调、没有新增职责，就保留现有结构。随着聚合规则、复杂读模型或跨服务流程出现，再分离相应责任。

需要选择边界时，结合以下四个维度判断：

| 观察维度 | 帮助判断的问题 |
| --- | --- |
| 聚合中心 | 规则是否围绕一个聚合的状态与不变量，倾向实体或领域责任 |
| 跨实体协作 | 是聚合内部必需协作，还是多个领域参与的用例；跨实体本身不足以判为场景服务 |
| 返回 DTO／Result | 是查询读模型还是场景完成结果；基础接口也可返回 DTO，不能按返回类型单独分类 |
| 业务动词 | 描述对象变化，还是描述登录、支付、提交等完整流程；领域写同样使用业务动词 |

早期“命中四维中的两项及以上就视为场景型”可以作为审阅提醒，不能机械计数。最终看谁拥有不变量、流程需要协调什么、哪种变化应由哪个服务承担，而不是按方法数量或返回类后缀分层。

### 用真实职责校正名称

| 容易含混的名称 | 职责符合时采用的名称 |
| --- | --- |
| `UserAuthenticationDomainService` | 若负责完整登录流程，使用 `UserLoginApplicationService` |
| `OrderPaymentService` | 若负责订单支付用例编排，使用 `OrderPayApplicationService` |
| `UserQueryService` | 若负责领域读模型，使用 `UserDomainQueryService` |
| `LoginService` | 若负责用户登录场景，使用 `UserLoginApplicationService` |

这些是按职责判断后的命名示例，不是按字符串批量替换的规则。只提供单一身份验证能力的组件，不会因为名字里有 Authentication 就自动成为登录编排服务。已有查询接口仍按其现有契约兼容，不为换后缀强行拆分。

## 包结构服务于这些责任

一个用户业务模块可以采用下面的包组织。它是组织方案，不是当前模板已生成的目录，也不要求所有位置都创建空包：

```text
com.example.user
├── application
│   ├── UserCredentialApplicationService
│   └── UserLoginApplicationService
├── domain
│   ├── UserDomainService
│   └── UserDomainQueryService
├── service
│   ├── UserService
│   ├── UserAuthSecurityService
│   └── UserSecurityLogService
├── query
│   └── UserQuery
├── dto
│   ├── UserDTO
│   └── UserDetailDTO
├── request
│   ├── ChangeUserPasswordRequest
│   └── ChangeUserEmailRequest
└── enums
    ├── UserStatus
    └── CredentialType
```

这里的 `query` 包存放查询条件，不表示必须把查询服务也放在这个包。采用 `face`／`biz` 模块时，把公开服务契约及其模型放到调用方可依赖的一侧，具体实现与持久化对象留在实现侧；包目录不改变模块依赖规则。[模块与模型归位](conventions.md#模块与包分别表达什么)

完成设计后，用一条写入用例和一条读取用例回读调用链：每个服务是否确有责任，基础约束是否被绕过，查询是否产生副作用，外部契约是否暴露实体，异常与事务边界是否一致。验证这些结果比补齐四种类名更重要。[测试与验证](testing.md)

[返回开发规范](conventions.md) · [返回 Wiki](../README.md)
