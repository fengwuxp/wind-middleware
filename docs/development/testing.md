# 编写能验证业务结果的测试

给定这些输入和状态，调用后应该得到什么结果，失败时又应保留什么？根据被测行为依赖的组件选择测试范围，避免只为复用基类就启动整套应用。目录、服务契约和模型职责见[开发规范](conventions.md)。

编写用例时先[按依赖选择最小上下文](#按依赖选择最小上下文)。已有用例可直接[运行并核对报告](#运行并确认实际执行了测试)，或[采集 JaCoCo 覆盖率](#采集并查看-jacoco-覆盖率)。

## 测试放在哪里

业务应用的跨模块服务测试集中放在 `tests` 模块，便于组合服务、持久化和测试数据。只验证一个组件的测试可以放在该组件的 `src/test/java`。Wind Middleware 的部分组件测试也在根目录的 `tests`，运行时按测试类所在目录选择 Maven 模块。

| 位置 | 适合验证的内容 |
| --- | --- |
| 组件模块的 `src/test/java` | 组件公开 API、转换规则、算法及局部边界，尽量不引入无关应用配置 |
| `tests/src/test/java` | 跨模块服务行为、数据库交互、事务和 HTTP 接线，按需要组合组件 |
| `tests/src/test/resources` | 测试专用配置、建表脚本和初始数据；文件存在不代表已经加载 |

测试包通常与被测契约或类型所在包对应，方便定位。接口测试可按服务接口组织，持久化或控制器测试按对应责任组织，不为凑目录改动现有公共包。测试代码与测试资源不进入应用的生产源码目录。

## 命名和断言共同表达一个场景

新测试类可沿用 `XxxTest` 命名。仓库已有 `XxxTests`，当前 Maven 配置同时包含 `**/*Test.java`、`**/*Tests.java`，并排除 `Abstract*`、`Base*` 测试类；不必只为后缀重命名存量用例。[测试匹配配置](../../pom.xml)

方法使用 `testXxxWithCase` 表达被测行为和条件，例如 `testQueryOrdersWithEmptyResult`、`testUpdateStatusWithInvalidTransition`。`test` 前缀是团队可读性约定，不是 JUnit Jupiter 自动发现方法的条件；实际测试仍需 `@Test`、`@ParameterizedTest` 等测试注解。

每个测试场景都应有能判断成败的有效断言。优先检查返回值、可读取的状态变化、预期异常或对外行为。仅打印日志、确认方法被调用，或断言一个与本次行为无关的对象非空，都不足以证明需求成立。

“一个场景”不等于“只能调用一次断言”。同一次成功操作可以同时验证返回标识、保存状态和关联数据；一个失败场景也可能需要验证异常以及数据未被改变。把互不相关的行为拆开，而不是为了减少断言数量丢失必要检查。异常测试使用 `assertThrows` 捕获预期类型，再检查有契约意义的错误码或结果；不要用宽泛捕获异常后继续执行来制造成功。

准备数据应使失败原因可辨认。已有数据、空结果、边界输入和拒绝路径分别安排；测试间不要依赖执行顺序或共享可变数据。测试替身用于控制外部条件时，说明它替代了什么；替身返回成功不能证明真实外部服务已经接通。

## 按依赖选择最小上下文

原有应用测试约定基于 Spring Boot Test、JUnit 5 和 H2。当前项目继承 Spring Boot 4.1.3，其依赖管理中的 JUnit Jupiter 版本为 6.0.3，测试仍使用 `org.junit.jupiter.api` 等 Jupiter API；不要为复刻旧说明在子模块固定另一套 JUnit 版本。实际版本以应用使用的父 POM/BOM 为准。

| 测试需要 | 接入方式 |
| --- | --- |
| 不依赖 Spring 的对象行为 | 普通 Jupiter 测试，直接创建必要对象 |
| 需要依赖注入、代理或事务 | `@SpringJUnitConfig`，或 `@ExtendWith(SpringExtension.class)` 配合 `@ContextConfiguration`，显式导入必要 Bean |
| 需要完整 Boot 自动装配及应用配置 | 按场景使用 `@SpringBootTest`；先确认真实启动依赖和隔离配置 |
| 需要 HTTP 参数绑定、响应和控制器接线 | 选择与场景对应的 MVC 测试上下文；MockMvc 不证明端口监听或完整部署成功 |

轻量上下文也必须包含被测行为依赖的代理、转换、校验或事务组件。省掉它们再把测试通过解释成接线成功，同样会遗漏问题。反过来，只测试一个转换方法时，也不必加载数据库、配置中心和全部控制器。

### 复用服务测试基类

当前 Archetype 的 [AbstractServiceTest](../../wind-archetype/tests/src/test/java/com/wind/archetype/AbstractServiceTest.java) 已组合以下能力：

- `@SpringJUnitConfig` 与内部测试配置，导入 `SpringApplicationContextUtils`。
- 按需导入 H2 数据源初始化、数据源事务管理器和 JdbcTemplate 自动配置。
- 显式加载 `application-h2.properties`、`application-test.properties`，并启用类代理。
- 使用 `@Transactional(rollbackFor = Exception.class)`，让受 Spring Test 管理的测试事务在用例结束后按默认规则回滚。

具体服务测试继承该基类，再通过 `@ContextConfiguration(classes = 当前测试类.TestConfig.class)` 指定本用例配置，在配置中用 `@Import` 导入被测服务实现及实际依赖，测试中注入服务接口。需要每例准备数据时使用 `@BeforeEach`，随后调用公共服务并断言结果。[现有服务测试结构](../../wind-archetype/tests/src/test/java/com/wind/archetype/face/WindObjectDigestObjectMaskPrinterExampleServiceImplTests.java)

这个基类没有自动提供每个业务 Mapper、数据源方言配置或全部服务 Bean。持久化测试需要按实际技术栈导入对应配置，并将 `@MapperScan` 限定到应用自己的 Mapper 包。旧样例中的 MyBatis-Plus 配置与当前 MyBatis Flex 不是同一套装配，不能只替换名字后认定已经接通。

测试事务回滚也有边界：异步线程、独立事务、外部系统写入等不一定属于当前测试事务，数据库 DDL 行为还依赖具体数据库。涉及这些路径时，核对实际保存结果和清理方式，不能只因继承基类就假定所有副作用已回滚。

### H2 配置、建表与初始数据

当前 [application-h2.properties](../../wind-archetype/tests/src/test/resources/application-h2.properties) 使用 H2 内存库与 MySQL 模式，并明确设置：

```properties
spring.sql.init.schema-locations=classpath:jdbc-schema.sql
spring.sql.init.data-locations=classpath:jdbc-data.sql
spring.sql.init.mode=always
spring.sql.init.platform=h2
```

`jdbc-schema.sql` 提供本次测试需要的表结构，`jdbc-data.sql` 提供公共初始数据；每例独有的数据由用例准备。上述属性只有进入测试 Environment 且相应初始化组件已经装配才会生效，不能仅复制两个 SQL 文件。基类还调用 `H2FunctionInitializer` 补充部分函数，这不表示 H2 完整等价于 MySQL。

H2 适合快速验证服务与基本持久化行为。依赖生产数据库的锁、隔离级别、方言、索引或约束行为时，应补相应数据库上的验证，保留验证范围区别；不要用 H2 成功代替这些结论。

### 在 MySQL 模式下补充 SQL 函数

`MODE=MySQL` 不会让 H2 自动具备全部 MySQL 函数。业务 SQL 确实用到缺失函数时，可以在测试库中用 H2 的 `CREATE ALIAS` 将 SQL 名称关联到 Java 方法。Wind 的 `com.wind.tools:h2-functions-for-mysql` 提供这层注册工具，目前默认只有 `FIND_IN_SET`。

在承载测试的模块中，扩展构件和 H2 都使用 `test` scope。扩展模块对 H2 使用 provided，不会替消费方提供测试数据库依赖；采用当前 Wind 父工程时沿用它管理的版本。Archetype 已有这两项依赖，复用时无需重复添加。[模板测试依赖](../../wind-archetype/tests/pom.xml)

```xml
<dependency>
    <groupId>com.wind.tools</groupId>
    <artifactId>h2-functions-for-mysql</artifactId>
    <scope>test</scope>
</dependency>
<dependency>
    <groupId>com.h2database</groupId>
    <artifactId>h2</artifactId>
    <scope>test</scope>
</dependency>
```

当前测试基类在创建 Hikari DataSource 后、将其作为 Bean 返回之前，显式调用 `H2FunctionInitializer.initialize(dataSource)`。自有测试上下文也应在需要这些函数的建表、数据初始化或业务 SQL 之前完成注册；加依赖不会自动注册，任意配置类上的 `@PostConstruct` 也不保证早于 SQL 初始化。调用只适用于 H2 测试数据源，不要传入真实 MySQL 数据源。

初始化器遍历 `H2MysqlFunctions.getFunctions()`，按每项 `H2Function` 的 SQL 名称和 Java 方法全名生成别名。默认项等价于下面的 SQL，类和 public static 方法必须在测试运行 classpath 中：

```sql
CREATE ALIAS FIND_IN_SET
FOR "com.wind.tools.h2.mysql.H2MysqlFunctions.findInSet";
```

`fullClassName` 这个字段实际需要填写“类全名＋方法名”。旧示例里的 `H2Functions.findInSet` 与当前实现不一致，应以上面的 `H2MysqlFunctions.findInSet` 为准。[注册器](../../tools/h2-functions-for-mysql/src/main/java/com/wind/tools/h2/H2FunctionInitializer.java) · [函数实现](../../tools/h2-functions-for-mysql/src/main/java/com/wind/tools/h2/mysql/H2MysqlFunctions.java)

初始化器在同一类加载器中共用一次成功标记，**不是按数据库分别注册**。成功后换第二个数据库、重建内存库或追加函数，再调用它也不会重新注册。多数据库场景应对每个目标测试库显式管理别名，例如在各自的测试初始化 SQL 中执行对应 `CREATE ALIAS`；已有别名先核对映射，不能既使用初始化器又无条件重复创建同名别名。

注册失败时，初始化器记录 `init h2 functions error` 并返回，不把异常交给调用方；因此还应执行一条目标 SQL 确认结果。原调用没有 `IF NOT EXISTS`，重复别名可能导致失败；`CREATE ALIAS IF NOT EXISTS` 可以避免重复创建，但不会校验已有别名是否指向预期方法。[H2 别名语法](https://h2database.com/html/commands.html#create_alias)

#### 确认 FIND_IN_SET 的返回含义

两个参数分别是待查字符串和用英文逗号分隔的目标串。返回值是第一个匹配项的 **1 基位置**，不是布尔值；未找到或目标串为空返回 0，任一参数为 null 返回 null。

```sql
SELECT FIND_IN_SET('b', 'a,b,c'); -- 2
SELECT FIND_IN_SET('x', 'a,b,c'); -- 0
SELECT FIND_IN_SET('a', '');      -- 0
SELECT FIND_IN_SET(NULL, 'a,b');  -- NULL
```

当前实现使用 Java 字符串比较和 `split(",")`：区分大小写，不裁剪每项空格，丢弃尾部空项。例如查找 `A` 不会匹配 `a`，在 `a,` 中查找空串返回 0。真实 MySQL 的字符集、排序规则和类型会影响行为，不能据这些 H2 结果断言完全一致。[MySQL FIND_IN_SET](https://dev.mysql.com/doc/refman/8.4/en/string-functions.html#function_find-in-set)

#### 添加测试需要的函数

函数实现放在测试源码中，使用 H2 能调用的 `public static` 方法。下面的 `com.example.test.H2TestFunctions` 仅用于说明接线：

```java
package com.example.test;

public final class H2TestFunctions {
    private H2TestFunctions() {
        throw new AssertionError();
    }

    public static Integer addOne(Integer value) {
        return value == null ? null : value + 1;
    }
}
```

在**首次调用初始化器之前**加入注册集合，然后初始化实际测试数据源：

```java
import com.wind.tools.h2.H2Function;
import com.wind.tools.h2.H2FunctionInitializer;
import com.wind.tools.h2.mysql.H2MysqlFunctions;

H2MysqlFunctions.getFunctions().add(new H2Function(
        "GUIDE_ADD_ONE", "com.example.test.H2TestFunctions.addOne"));
H2FunctionInitializer.initialize(dataSource);
```

在这个测试库执行 `SELECT GUIDE_ADD_ONE(7)` 应得到 8。集合是共享的可变集合，已成功初始化后再添加不会自动生效，也不要依赖测试类执行顺序来安排注册。需要每库独立管理时，使用各自的初始化 SQL 关联该方法，避免把全局集合当作数据库隔离机制。

自定义函数只补当前测试需要的语义；入参类型、null、异常和边界值应有明确预期。数据库锁、事务隔离、索引和 MySQL 方言仍须在目标数据库上验证。[H2 用户定义函数](https://h2database.com/html/features.html#user_defined_functions)

### 控制器测试的扫描范围

Archetype 的 [AbstractControllerTest](../../wind-archetype/tests/src/test/java/com/wind/archetype/AbstractControllerTest.java) 使用 WebApplicationContext 创建 MockMvc，并关闭测试中的 Nacos 配置加载。当前测试配置扫描的是 `com.wind.example.controller.**`，而模板 Controller 位于 `com.wind.archetype.web.controller`。生成业务工程后，应先按真实包名和必要依赖调整扫描或显式导入，不能认为继承该类就已经覆盖应用控制器。

## 不为测试随意扩大生产可见性

`com.wind.common.annotations.VisibleForTesting` 用于说明某个元素因测试需要而存在，或比通常需要的范围更可见。当前注解保留到运行时，可标在方法、字段和类型上；它只是说明，不会改变 Java 访问权限，也不会自动限制生产调用。[注解定义](../../wind-core/src/main/java/com/wind/common/annotations/VisibleForTesting.java)

既有做法是把确有同包测试需要的方法设为包可见，并加此注解，但不应为了核对内部调用顺序就把私有方法逐个暴露。优先通过公开行为证明结果；只有内部算法具有独立、稳定的测试价值时，才结合维护成本决定是否使用这一做法。普通包访问规则仍然生效，注解也不能替代封装边界。

## 运行并确认实际执行了测试

先用 `mvn -version` 确认 Maven 使用 JDK 25。根 POM 默认跳过测试，并允许忽略失败，以下命令显式覆盖这些设置。运行前记下目标测试报告的修改时间，避免读到上次的结果。

在 **Wind Middleware 仓库根目录**运行 [AssertUtilsTest](../../tests/src/test/java/com/wind/common/exception/AssertUtilsTest.java)。测试类位于 `tests`，被测的 [AssertUtils](../../wind-core/src/main/java/com/wind/common/exception/AssertUtils.java) 位于 `wind-core`。

```sh
mvn -pl tests -am \
    -Dmaven.test.skip=false -DskipTests=false -Dtest.ignore.failure=false \
    -Dtest=AssertUtilsTest -Dsurefire.failIfNoSpecifiedTests=false test
```

`-am` 同时构建依赖模块。`surefire.failIfNoSpecifiedTests=false` 允许这些模块没有匹配的用例，选错模块也可能显示 `BUILD SUCCESS`。确认本次生成或更新了 `tests/target/surefire-reports/TEST-com.wind.common.exception.AssertUtilsTest.xml`。检查其中的 `tests - skipped > 0`，并确认 `failures`、`errors` 和 `skipped` 均为 0。

在七模块结构的**生成应用根目录**，`tests` 指应用自己的测试模块。以下命令选取模板中的服务测试。若生成后已改名，请替换为实际测试类名。

```sh
mvn -pl tests -am \
    -Dmaven.test.skip=false -DskipTests=false -Dtest.ignore.failure=false \
    -Dtest=WindObjectDigestObjectMaskPrinterExampleServiceImplTests \
    -Dsurefire.failIfNoSpecifiedTests=false test
```

以上命令都运行到 `test`，按相同标准核对 Surefire 报告。若要同时运行 Failsafe，需要执行到 `verify`，`package` 会提前结束。当前配置让两者都匹配 `Test`／`Tests`，并排除 `Abstract*`／`Base*`。`-Dtest` 只限定 Surefire，执行 `verify` 时另用 `-Dit.test` 指定 Failsafe 用例，并核对 `target/failsafe-reports` 中的本轮结果。只需 Surefire 时加 `-DskipITs=true`。

## 采集并查看 JaCoCo 覆盖率

覆盖率记录测试执行过哪些字节码，帮助找到未覆盖的代码和分支。它不检查断言是否有效，也不能证明业务场景已经齐全。先确认测试实际执行，再看覆盖数据与报告；当前项目没有配置覆盖率阈值检查，不要将“生成报告”理解为已经通过某个百分比门槛。

### 采集、合并与报告是三件事

| 环节 | 做什么 | 产物 |
| --- | --- | --- |
| `prepare-agent` 与测试 JVM | 准备 `-javaagent` 参数，由测试进程实际加载 agent 并记录执行情况 | 通常在每个模块的 `target/jacoco.exec` 写入探针数据 |
| `merge` | 合并指定范围的执行数据 | 一个合并后的 `.exec` 文件，不含 HTML 页面 |
| `report`／`report-aggregate` | 用执行数据匹配 class 和源码，生成单模块／多模块报告 | HTML、XML、CSV；HTML 从输出目录的 `index.html` 打开 |

`.exec` 不能脱离匹配的 class 文件解释。源码或编译结果改变后，不要继续拿旧执行数据生成“本次测试”的报告；报告目录存在也可能只是上一次运行留下的文件。

### 确认 agent 参数进入了测试进程

当前根 POM 管理 JaCoCo 0.8.13，在“测试覆盖率采集”profile 中启用插件。单测前的 `prepare-unit-tests` 默认在 initialize 阶段写入 `argLine`；另一个 `prepare-agent` 在 pre-integration-test 写入 `jacocoCoverageAgent`。但 Surefire 与 Failsafe 的配置读取的是 `jacoco-coverage-agent`。三个属性名不相同，应检查本次测试 JVM 最终拿到的参数。[当前配置](../../pom.xml)

自定义属性为空时，当前 Surefire 仍可能从默认 `argLine` 取得 agent，不能只凭名称不同判定采集失败。容易漏采的情况是给 `jacoco-coverage-agent` 填入非空 JVM 参数，却没有保留 agent：测试可以成功，覆盖数据却不产生。使用 `@{argLine}` 可以在测试执行时取到 JaCoCo 准备的值；它与 Maven 较早展开的 `${argLine}` 有不同的求值时机。[JaCoCo agent 配置](https://www.jacoco.org/jacoco/trunk/doc/prepare-agent-mojo.html) · [Surefire argLine](https://maven.apache.org/surefire/maven-surefire-plugin/test-mojo.html#argLine)

在没有旧 `.exec` 数据的 **Wind Middleware 仓库根目录**运行下列命令。只选 `AssertUtilsTest`，跳过 Failsafe，执行到 `verify` 以生成聚合报告。

```sh
mvn -pl tests -am -P测试覆盖率采集,Surefire-Tests-Default \
    -Dmaven.test.skip=false -DskipTests=false -DskipITs=true \
    -Dtest.ignore.failure=false -Djacoco.skip=false \
    '-Djacoco-coverage-agent=@{argLine}' \
    -Dtest=AssertUtilsTest -Dsurefire.failIfNoSpecifiedTests=false verify
```

1. 按[测试报告检查步骤](#运行并确认实际执行了测试)核对本次 `AssertUtilsTest` 的 XML，确认实际执行数大于 0，且无失败、错误或跳过。
2. 确认测试进程写出了本次的 `tests/target/jacoco.exec`。
3. 打开根目录下本次生成的 `target/site/jacoco/index.html`，进入 `wind-core` → `com.wind.common.exception` → `AssertUtils`，查看测试实际调用的 `isTrue(boolean, String, Object[])` 重载。其他同名重载可能仍显示零覆盖。[tests 聚合配置](../../tests/pom.xml)

`Surefire-Tests-Default` 将 fork 数设为 1，这里使用一个独立测试 JVM 加载 agent；不要改成 `forkCount=0` 后期待同样的采集方式。显式选择一个 profile 可能使同一 POM 中默认激活的 profile 不再生效，所以这里同时写出覆盖率 profile，并覆盖跳过测试的设置。

需要其他 JVM 参数时放在同一个参数值中，例如 `'-Djacoco-coverage-agent=@{argLine} -Duser.timezone=Asia/Shanghai'`。已有 Mockito 等 Java agent 时也要保留各自参数，不能用一个 agent 覆盖另一个。运行前仍须确认本机 Maven 使用前文约定的 JDK 和依赖环境。

当前 Surefire／Failsafe 为 3.5.6，Surefire HTML 报告插件另为 3.5.4；后者的 `report` 目标可能再次触发测试生命周期，不能把日志中的重复执行按不同用例计数。JaCoCo 0.8.13 对 Java 25 字节码属于实验支持，遇到类版本或插桩错误时核对工具兼容性，不把报告为空理解为“没有覆盖到代码”。[JaCoCo 版本支持](https://www.jacoco.org/jacoco/trunk/doc/changes.html)

<a id="先查看单模块报告"></a>

### 测试与被测类在同一模块时

若应用将测试与生产代码放在同一模块，确认该模块已有本轮 `target/jacoco.exec` 和对应的 `target/classes`，再进入该模块的 POM 所在目录运行单模块报告。上面的 `AssertUtilsTest` 跨模块执行，直接看聚合报告即可。

```sh
mvn org.jacoco:jacoco-maven-plugin:0.8.13:report
```

结果位于该模块的 `target/site/jacoco/index.html`，同目录还有 `jacoco.xml` 和 `jacoco.csv`。这个目标只读取已有执行数据和编译产物，不会重新运行测试。[单模块报告](https://www.jacoco.org/jacoco/trunk/doc/report-mojo.html)

打开报告后，先找到本次用例确实调用过的类和方法，再看行与分支计数。行被执行不等于该行所有分支都执行过；一条 if 的单侧通过，仍应能看到另一侧未覆盖。结合测试报告的执行数、失败、错误和跳过项判断本轮结果，不只看一个总百分比。

| 现象 | 先核对什么 |
| --- | --- |
| 测试成功，但没有 `.exec` | 测试是否真的执行、是否 fork、最终 JVM 参数是否含 agent、是否被自定义 argLine 覆盖 |
| report 提示缺少执行数据并跳过 | 数据路径和模块是否一致，agent 是否已写出数据；跳过报告也可能得到 BUILD SUCCESS |
| 报告有页面，却没有预期模块或类 | 运行范围、报告的依赖集合、被测 class 路径及排除规则 |
| 显示 class 不匹配或覆盖数异常 | 执行数据与编译产物是否来自同一版本，是否混入旧 `.exec` 或重复执行结果 |

### 多模块报告按依赖关系聚合

跨模块测试往往放在 `tests` 模块，但被测代码位于它依赖的业务模块。`report-aggregate` 按参与当前 reactor 的项目依赖收集源码、class 和执行数据，不能只看根 POM 的 `<modules>` 列表。compile、runtime、provided 依赖可贡献代码和数据；test scope 依赖只贡献执行数据。默认不把报告项目自身作为被测代码加入。[聚合报告](https://www.jacoco.org/jacoco/trunk/doc/report-aggregate-mojo.html)

本仓的 `tests` 直接依赖 `wind-core`，因此聚合报告能将 `tests` 记录的执行数据与 `wind-core` 的类对应起来。生成应用时，按应用的 `tests/pom.xml` 核对被测模块及其依赖范围。

| 工程位置 | 当前配置的输出位置 |
| --- | --- |
| 普通模块显式执行 `report` | 当前模块 `target/site/jacoco`，默认读取同模块 `target/jacoco.exec` |
| 根 POM 继承的 `merge-results` | 扫描会话根目录下 `**/target/jacoco.exec`，写到当前模块 `target/jacoco-aggregate.exec` |
| 根 POM 继承的 `report-aggregate` | 当前模块 `target/site/jacoco` |
| 本仓 `tests` 模块的聚合报告 | `${session.executionRootDirectory}/target/site/jacoco`；从仓库根目录运行时就是根目录的 `target/site/jacoco` |
| Archetype／生成应用的 `tests` 模块 | 聚合报告使用 `../target/site/jacoco`；合并数据使用 `${code.coverage.overall.data.folder}/aggregate.exec` |

Archetype 的 `code.coverage.project.folder` 和 `code.coverage.overall.data.folder` 在测试模块 POM 中定义，分别决定合并搜索根和数据输出目录。脱离模板复制旧 XML 时，也要给这些属性实际值。[模板配置](../../wind-archetype/tests/pom.xml) · [本仓 tests 配置](../../tests/pom.xml)

`merge` 与 `report-aggregate` 不构成必然的前后依赖。聚合报告默认自行读取参与项目 `target` 下的 `.exec`；不会仅因 merge 在同一阶段执行，就自动改用指定的 `aggregate.exec`。原示例先列 report-aggregate、再列 merge，更不能解释为“先合并再出报告”。扫描整个工作区时还可能带入旧数据，最终应核对报告包含的项目、加载的数据文件和时间，而不是把多模块总比例当作全仓已覆盖。[合并执行数据](https://www.jacoco.org/jacoco/trunk/doc/merge-mojo.html)

旧配置还包含 `reuseForks=true`、`junit.jupiter.extensions.autodetection.enabled=true`（Jupiter 扩展自动发现），以及 Spring Boot 打包排除 Lombok、编译器 source／target 设置。它们分别影响测试进程复用、测试扩展发现或构建，并不是覆盖率开关。旧 `junit-platform-surefire-provider:1.3.2` 和未给出对应定义的 `-P integration-test` 不应直接搬进当前工程；沿用当前父 POM 的测试引擎、插件和实际 profile。

交付测试结果时，说明覆盖了哪些行为、实际使用的数据库或替身，以及仍未验证的外部接线。覆盖率可以帮助发现遗漏，不能替代这些说明。

[返回开发规范](conventions.md) · [返回 Wiki](../README.md)
