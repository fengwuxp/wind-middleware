# 生成业务序号

订单编号可以包含业务前缀、日期和递增数字。格式决定人看到什么，计数来源决定两个调用会不会取到相同数值，存储与事务决定重启或失败后怎样继续。Wind 把这几部分分开组合，应用按编号用途选择。

本文使用 Wind `4.1.0-SNAPSHOT`、JDK 25。公共生成器位于 `wind-sequence-core`，JDBC 实现位于 `wind-sequence-jdbc`，均使用 `com.wind.middleware` groupId；版本管理见[Maven 接入](../getting-started/existing-project.md)。

## 编号格式与计数来源分别决定什么

一次取号可以看成“从指定计数源取得下一个值 → 检查数字宽度并补零 → 加上时间与业务前缀”。创建生成器不等于存储计数，添加日期也不会自动让底层计数归零。

| 需要 | 当前可用方式 | 应用要确定的边界 |
| --- | --- | --- |
| 进程内的一组递增数字 | `NumericSequenceGenerator` 默认内存计数 | 实例复用、生命周期与数字宽度 |
| 日期和业务前缀组成的编号 | `DateTimeSequenceGenerator` 或 `TemporalSequenceFactory` | 计数是否按真实周期隔离、时区和重启行为 |
| 多实例共用数据库计数 | `JdbcSequenceRepository` | 表约束、共享数据源、事务传播、并发冲突与容量 |
| 多实例按时间段共享 Redis 计数 | Integration 的 Redisson 适配 | 同一 Redis、键范围、时区、持久化和周期边界 |
| 固定长度的随机数字或字母数字 | `SequenceGenerator.randomNumeric/randomAlphanumeric` | 碰撞处理；随机值不是已证明唯一的业务主键 |

`SequenceGenerator.next()` 返回 String。计数是否唯一、是否连续、是否与业务提交顺序一致，是不同的要求；调用失败、业务回滚或进程退出可能留下跳号，也可能因选择的计数源重新出现旧号。业务表仍应按自己的身份约束保护编号，不以日期格式或随机长度代替唯一约束。

## 先观察内存编号与时间格式

引入公共模块：

```xml
<dependency>
    <groupId>com.wind.middleware</groupId>
    <artifactId>wind-sequence-core</artifactId>
</dependency>
```

下面完整主类可保存为 `src/test/java/com/example/sequence/LocalSequenceExample.java`，在一个新的 JVM 中运行：

```java
package com.example.sequence;

import com.wind.sequence.NumericSequenceGenerator;
import com.wind.sequence.WindSequenceType;
import com.wind.sequence.time.TemporalSequenceFactory;

public class LocalSequenceExample {
    public static void main(String[] args) {
        var numbers = new NumericSequenceGenerator();
        System.out.println(numbers.next());
        System.out.println(numbers.next());

        var orders = WindSequenceType.immutable("ORDER", "ORD", 6);
        var dayNumbers = TemporalSequenceFactory.day(orders);
        System.out.println(dayNumbers.next());
        System.out.println(dayNumbers.next());
    }
}
```

前两行是 `00000001`、`00000002`。后两行使用运行当天的日期，例如在 2026 年 11 月 30 日首次运行时为 `ORD20261130000001`、`ORD20261130000002`。这里的 6 是递增数字部分的宽度，不包括 `ORD` 和日期。

无参构造的数字生成器使用该对象自己的 AtomicLong，每个新实例都从 1 开始，默认宽度 8。也可传入 `Supplier<Long>` 作为计数来源并指定宽度。计数值必须由来源保证正数和范围；格式化器不会替应用拒绝所有负数，不能将它当作计数合法性校验器。

数字超出设定宽度时抛出 `sequence exceeds maximum length`，不会截断或自动扩位。检查发生在取数之后，因此即使格式化失败，计数源也可能已经递增。需要调整宽度时，要一起核对已有编号长度、存储字段和使用方约定。[数字格式化](../../wind-sequence/core/src/main/java/com/wind/sequence/NumericSequenceGenerator.java)

`WindSequenceType` 把计数类型名、业务前缀和数字宽度放在一起，既可用枚举实现，也可用 `immutable(name, prefix, length)` 创建。省略 prefix 时为空，省略 length 时为 6。类型名决定计数键的一部分，前缀主要表达输出格式；不要因为换了前缀就假定已经换了计数来源。

## 周期与唯一性的边界

| 时间入口 | 日期格式 |
| --- | --- |
| `year` / `yearNext` | `yyyy` |
| `month` / `monthNext` | `yyyyMM` |
| `day` / `dayNext` | `yyyyMMdd` |
| `hour` / `hourNext` | `yyyyMMddHH` |
| `minute` / `minuteNext` | `yyyyMMddHHmm` |
| `second` / `secondNext` | `yyyyMMddHHmmss` |

表中的入口属于 `TemporalSequenceFactory`。不带 Next 的方法返回可复用生成器，带 Next 的方法直接返回一个编号。日期按服务系统默认时区格式化；多实例共同发号应统一时区，并按业务要求处理时钟调整。

默认 `TemporalSequenceFactory` 的内存键是“时间粒度＋类型名”，**不包含当天、当月等实际时间段**。同一类加载器下，粒度与类型名相同的生成器共用计数。换日期只改变输出前缀，数字不会自动重置为 1。

两个应用即使运行在同一个 JVM 中，若各自独立加载了 `TemporalSequenceFactory`，计数也相互独立。需要跨实例共享计数或重启后继续取号时，按下文选择 JDBC 或 Redis 并核对存储条件。

`DateTimeSequenceGenerator` 也只在所传生成器结果前添加当前时间。要按真实周期重置，计数来源必须用相应时间段隔离计数；不能只调用 `day(...)` 就认定已经完成隔离。

`TemporalSequenceFactory.setCounter(...)` 替换当前类加载器中该工厂的静态计数器。已有生成器每次取号也会读取当前策略，因此应在首次取号前完成装配。时间前缀与自定义计数器可能分别读取时钟，跨周期时两次取时可能落在不同时间段。要求编号唯一时，还要验证周期切换前后的取号结果。[时间工厂](../../wind-sequence/core/src/main/java/com/wind/sequence/time/TemporalSequenceFactory.java) · [日期前缀](../../wind-sequence/core/src/main/java/com/wind/sequence/time/DateTimeSequenceGenerator.java)

随机序列入口还提供带 prefix 的重载和返回生成器的工厂，例如 `randomNumericGenerator("TMP", 8)`。长度参数只指随机部分；随机生成不保存已分配值，不保证无碰撞或递增。

## 使用 JDBC 保存共享计数

JDBC 实现让同一数据库中的应用按序列名读写计数。它不自动创建表，也没有提供者自动装配；应用准备数据源和对应事务管理器，再注册仓库与生成器。以下示例使用默认 SQL 的 MySQL 表结构。

### 建表与字段含义

在新建测试库或受控数据库迁移中执行建表。已有序列表不可为了重新接入而删除或清空，回退计数可能重新发行已使用的编号。

```sql
CREATE TABLE `t_wind_sequence` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'ID',
    `gmt_create` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `gmt_modified` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `name` VARCHAR(50) NOT NULL COMMENT '序列名称',
    `group_name` VARCHAR(30) NOT NULL DEFAULT 'default' COMMENT '分组名称',
    `seq_value` BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '当前计数',
    `step` TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '每次增量',
    `version` INT NOT NULL DEFAULT 0 COMMENT '历史兼容字段',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_wind_sequence_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='全局序列号表';
```

`name` 唯一约束是当前查找语义的组成部分。`group_name` 仅在首次创建时保存，默认查找只按 name：同名、不同 group 仍共享同一计数。需要隔离时将业务范围编码进唯一 name，例如 `orders-order` 与 `billing-invoice`。`version` 保留历史结构信息，当前取号不读写它，不能当作正在使用的乐观锁版本。

默认新行从 `seq_value=0`、`step=1` 开始。虽然数据库列是 BIGINT，当前 Java 的读取和加法使用 **Integer**，并没有完整的 64 位计数支持。当前值允许为 0，步长和下一值应为正，且加法不能超过 `Integer.MAX_VALUE`；跨过 `2147483647` 可能返回负数，随后读取也可能失败。应在达到边界前处理容量问题，不能只扩数据库列。[JDBC 实现](../../wind-sequence/jdbc/src/main/java/com/wind/sequence/jdbc/JdbcSequenceRepository.java)

### 在启动时取得生成器

在使用 JDBC 的应用模块引入：

```xml
<dependency>
    <groupId>com.wind.middleware</groupId>
    <artifactId>wind-sequence-jdbc</artifactId>
</dependency>
```

将以下文件放在应用扫描范围内的 `src/main/java/com/example/sequence/SequenceConfiguration.java`。`JdbcTemplate` 和 `PlatformTransactionManager` 必须指向同一事务资源；多数据源应用应为参数明确指定所需 Bean。

```java
package com.example.sequence;

import com.wind.sequence.SequenceGenerator;
import com.wind.sequence.SequenceRepository;
import com.wind.sequence.jdbc.JdbcSequenceRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration(proxyBeanMethods = false)
public class SequenceConfiguration {
    @Bean
    SequenceRepository sequenceRepository(JdbcTemplate jdbc, PlatformTransactionManager transactions) {
        return new JdbcSequenceRepository(jdbc, transactions);
    }

    @Bean
    SequenceGenerator orderNumbers(SequenceRepository repository) {
        return repository.getSequence("orders-order", "orders");
    }
}
```

`getSequence("orders-order", "orders")` 会立即在事务中查找序列行，不存在时插入后再查询 ID；不是等到首次 next 才初始化。因此建表和数据库权限必须在这个 Bean 创建前就绪。多个实例同时首次初始化可能碰到唯一键冲突，当前实现不自动重试，部署或初始化逻辑需处理该结果。

业务服务按名称注入，`src/main/java/com/example/sequence/OrderNumberService.java`：

```java
package com.example.sequence;

import com.wind.sequence.SequenceGenerator;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

@Service
public class OrderNumberService {
    private final SequenceGenerator numbers;

    public OrderNumberService(@Qualifier("orderNumbers") SequenceGenerator numbers) {
        this.numbers = numbers;
    }

    public String nextNumber() {
        return "ORD" + numbers.next();
    }
}
```

在全新序列行、步长为 1 时，两次成功调用返回 `ORD1`、`ORD2`。JDBC 生成器返回未补零的十进制文本；示例只增加业务前缀，不包含时间或数字宽度规则。其他实例使用同一数据库和同一个 name 时，继续访问同一计数行。

**发号期间保持 `step` 不变。** 如需调整步长，先暂停所有实例对该序列的取号，等在途事务结束后再改。切换前后分别核对已发出的最大编号和数据库计数。

### 一次 next 的事务与冲突

1. 在事务中读取该行的 `seq_value` 和 `step`。
2. 执行条件更新：只有行 ID 相同且 `seq_value` 仍等于刚读取的值时，才把计数加上 step。
3. 更新成功后返回读取值与步长的和；更新影响零行时直接抛错，不在内部重新读取或重试。

例如，某次取号读到计数 100、步长 2。若另一个事务将步长改成 1 并提交，默认更新语句可能按新步长把计数写成 101，调用方却按旧步长得到 102。下次再取号就可能重复得到 102。原因是[默认 SQL](#使用自定义表或-sql)只核对旧计数，未核对步长。

两个请求读到相同旧计数时，先完成的更新会使另一次更新的条件不再成立。遇到冲突，应用应先识别失败阶段，再按业务策略重新取号。其他数据库异常还可能发生在更新或提交之后，重试前先核实结果。

默认事务传播为 `REQUIRED`，已有外层事务时会参与其中。外层回滚会撤销计数增加，之前返回给调用方的数字之后可能再次发出；尤其不要在事务提交前把它当作已经持久发行的外部标识。需要独立提交时，可使用接受传播行为的构造器，但应同时接受跳号及独立提交的业务后果。

### 使用自定义表或 SQL

`JdbcSequenceRepository.SequenceSql` 接收表名和四条 SQL 模板；四参数构造器默认表名为 `t_wind_sequence`。模板中的 `%s` 由 `String.format` 替换为表名，`?` 仍是值参数。表名和 SQL 来自可信应用配置，不能直接接受请求输入。

| 模板 | 默认行为 | 运行时按顺序绑定的值 |
| --- | --- | --- |
| `create` | 插入 name、group_name，并将 seq_value/step 初始化为 0/1 | sequenceName、groupName |
| `findId` | `SELECT id ... WHERE name = ?` | sequenceName |
| `querySeqValue` | `SELECT seq_value AS seqValue, step AS stepValue ... WHERE id = ?` | sequenceId |
| `next` | `UPDATE ... SET seq_value = seq_value + step WHERE id = ? AND seq_value = ?` | sequenceId、读取到的 seqValue |

自定义 SQL 必须保留这些参数位置以及读值别名。仅把 findId 改为同时匹配 group_name 会缺少第二个绑定参数，不能用这一改动完成分组隔离。若需要不同的身份模型或更新协议，应由应用提供符合该契约的 `SequenceRepository` 实现；默认查找和返回值不要与旧的 version 比较方式混用。

## Redis 计数与接入验证

需要多个实例按时间段共享计数时，可选择 Integration 的 Redisson 适配；它注册到 `TemporalSequenceFactory`，公共编号调用方式不变。Redis 键、过期条件、初始化和故障边界见 [Integration 共享分时段序号](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/infrastructure.md#多个实例共享分时段序号)。本地内存、JDBC 与 Redis 是不同计数来源，不能因为输出格式相同就互相替代其唯一性保证。

接入时核验输出格式及容量、同名序列的共享范围、重启是否续号、并发冲突、事务回滚和周期切换。计数存储一旦回退、被清空或被另一套实现替换，可能再次发出旧编号；编号生成也不保证业务无重复或编号无间断。

本地可用 H2 核对基本取号和事务回滚。部署到 MySQL 时，按实际隔离级别检查并发冲突和恢复后的计数。使用 Redis 时，重点核对多实例共享及跨周期、键过期后的编号。

[返回 Wiki](../README.md)
