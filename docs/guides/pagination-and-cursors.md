# 分页查询与游标翻页

分页接口需要同时回答两个问题：这一批返回哪些记录，调用方怎样取得下一批。Wind 用查询对象表达页大小、排序、统计要求和翻页位置，用分页结果返回记录、总数及下一次请求所需的位置。它们是公共契约，创建对象本身不会访问数据库。

本文使用 Wind `4.1.0-SNAPSHOT` 和 JDK 25，公共模型位于 `com.wind.middleware:wind-core`。先按[Maven 接入](../getting-started/existing-project.md)管理依赖。MyBatis-Flex 的查询执行与 DTO 转换由 Integration 承接，接线方式见其 [MyBatis-Flex 指南](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/mybatis-flex.md#query)。

## 先选择翻页方式

| 读者需要 | 可以采用的方式 | 需要确认的条件 |
| --- | --- | --- |
| 跳到指定页，展示总条数和总页数 | 页码分页；按需同时统计总数 | 深页偏移与 COUNT 的执行成本是否可接受，列表是否有确定排序 |
| 按固定顺序继续加载、导出或扫描记录 | 游标分页；通常只查询结果 | 能否按游标字段建立稳定的唯一顺序，比较条件与索引是否匹配 |
| 只需要一个总数 | 统计查询，不取列表 | 统计范围与业务筛选、访问范围一致；使用当前执行器支持的计数入口 |

页码分页通常以 OFFSET/LIMIT 跳过前面的记录，越深的偏移可能扫描更多数据。游标分页从上次边界继续查询，可以减少这部分工作，但效果取决于查询条件、排序和索引。不能用“千万条”之类固定行数决定选型，也不能承诺任何游标查询都有恒定耗时。

新增或删除记录可能使页码位置发生变化；游标可以延续已确定的边界，但不建立跨请求的一致快照。排序值被修改、记录被删除或访问范围变化时，后续结果仍可能变化。完整导出若要求固定时点的数据，需要由应用及存储层另行保证。

## 查询请求与结果怎样配合

`WindQuery` 描述公共查询选项，页码查询增加 `queryPage`，游标查询增加 `prevCursor`、`nextCursor`。`WindPagination<T>` 描述结果的 `records`、`total`、`querySize`、`queryType`；`Pagination<T>` 另有页码，`CursorPagination<T>` 另有前后游标和 `hasPrev/hasNext`。

业务条件与分页选项可以分开，例如订单查询方法接收 `OrderFilter` 和 `PageBasedQuery<?>`，前者表达状态、时间范围等业务条件，后者表达如何取一批。若一个入口确实支持两种分页方式，可以接收 `WindQuery<?>`、返回 `WindPagination<OrderDTO>`，由执行层分派。固定采用一种方式的接口则明确声明相应请求与结果类型。

需要把筛选和分页放在同一个 DTO 中时，可继承 `AbstractPageQuery` 或 `AbstractCursorQuery`，并指定业务允许的 `QueryOrderField` 类型。游标一致性摘要只读取游标查询对象自身及父类的成员字段：分开的 `OrderFilter` 不会自动进入摘要。应用仍需保持同一次翻页的筛选条件一致，条件变化后从首页重新查询。[公共查询契约](../../wind-core/src/main/java/com/wind/common/query/WindQuery.java) · [分页结果](../../wind-core/src/main/java/com/wind/common/query/WindPagination.java)

### 默认值与查询类型

| 选项 | 页码查询 | 游标查询 |
| --- | --- | --- |
| 默认创建方式 | `DefaultPageQueryOptions.defaults()` | `DefaultCursorQueryOptions.defaults()` |
| 页大小 | `20` | `20` |
| 初始位置 | `queryPage=1` | 两个游标均为 null |
| 默认查询类型 | `QUERY_BOTH` | `QUERY_RESET` |
| 默认排序 | 未指定，由查询实现确定 | `id DESC` |
| 当前基类的页大小上限 | `8192` | `8192` |

`QUERY_RESET` 是当前枚举的实际名称，含义为“只查询结果集”；`COUNT_TOTAL` 只统计总数；`QUERY_BOTH` 同时要求两者。`shouldCountTotal()` 和 `shouldQueryResult()` 分别供执行层判断该做什么。查询选项不会自行执行 COUNT，也不会由记录条数推算总数。

`DefaultPageQueryOptions.result(page, size)` 选择只取结果，`count()` 选择只统计，`defaults(page, size)` 选择两者。直接 `new DefaultCursorQueryOptions()` 不会填入排序数组，使用游标工厂方法或显式设置完整排序后再查询。

排序字段与方向数组按位置配对，字段通过 `QueryOrderField.getOrderField()` 取得实际名称。当前 `WindQuery.shouldOrderBy()` 只接受一到两个字段，且两个数组长度相等；不符合时返回 false。字段来自服务端认可的枚举或固定定义，不把任意请求字符串当作数据库列或 SQL。

页码、页大小应为正数。默认工厂的 `of(...)` 会检查正数，基类 `setQuerySize` 只检查上限，直接 HTTP 参数绑定或自定义查询类不能据此视为已完成所有校验。应用在入口校验页码、大小、排序及游标组合。两个查询基类各有自己的 `configureMaxQuerySize`，修改的是进程内该类的公共上限，不能作为单次请求的调整方式。[页码默认选项](../../wind-core/src/main/java/com/wind/common/query/supports/DefaultPageQueryOptions.java) · [游标默认选项](../../wind-core/src/main/java/com/wind/common/query/cursor/DefaultCursorQueryOptions.java)

## 页码查询如何表达位置

下面是完整 Java 主类，可放到应用的 `src/test/java/com/example/query/PageQueryExample.java` 运行。示例使用已经取得的列表和总数构造结果，说明公共模型的用法；实际数据由应用的查询实现提供。

```java
package com.example.query;

import com.wind.common.query.supports.DefaultPageQueryOptions;
import com.wind.common.query.supports.Pagination;

import java.util.List;

public class PageQueryExample {
    public static void main(String[] args) {
        var query = DefaultPageQueryOptions.defaults(3, 20);
        var page = Pagination.of(List.of("A41", "A42"), query, 42);
        System.out.println("offset=" + query.getOffset());
        System.out.println("page=" + page.getQueryPage() + " total=" + page.getTotal());

        var resultsOnly = DefaultPageQueryOptions.result(3, 20);
        var withoutTotal = Pagination.of(List.of("A41", "A42"), resultsOnly);
        System.out.println("count=" + resultsOnly.shouldCountTotal() + " total=" + withoutTotal.getTotal());
    }
}
```

输出为 `offset=40`、`page=3 total=42`、`count=false total=-1`。页码从 1 开始，当前偏移量为 `(queryPage - 1) * querySize`。查询结果有两条不意味着总数是 2；没有统计总数时，`-1` 也不能显示成“没有数据”。

应用把数据库结果转成 DTO 后，可用 `Pagination.of(records, query, total)` 构造分页。`Pagination.withRecords` 和 `WindPagination.withRecords` 用于替换记录并保留分页元数据，适合一对一 DTO 转换；若过滤、扩增或重排记录，应重新判断原总数和翻页位置是否仍成立。

## 游标如何连续翻页

以 ID 唯一、展示顺序固定为 `id DESC` 的列表为例，首次不带游标；得到结果后保存服务端返回的两个游标。向后读取传 `nextCursor`，向前读取传 `prevCursor`，一次只传一个。每次请求保持筛选条件、页大小和逻辑展示顺序一致。

当前默认实现只保存记录的 `id` 边界。数字 ID 使用数字比较；文本 ID 使用存储层的字符串比较规则，不能把字符串 `"10"` 与 `"2"` 当作数字大小处理。

### 取数方向与展示顺序

| 展示顺序 | 请求方向 | 取数边界 | 本次查询排序 | 返回前的处理 |
| --- | --- | --- | --- | --- |
| ID 降序 | 下一批 | `id < 上一批末条ID` | `id DESC` | 保持记录顺序 |
| ID 降序 | 上一批 | `id > 当前批首条ID` | `id ASC` | 反转记录，恢复降序展示 |
| ID 升序 | 下一批 | `id > 上一批末条ID` | `id ASC` | 保持记录顺序 |
| ID 升序 | 上一批 | `id < 当前批首条ID` | `id DESC` | 反转记录，恢复升序展示 |

`DefaultCursorQueryOptions.prev(cursor)` 仍默认 `id DESC`，它不会自动选择前翻所需方向。固定降序展示的前翻请求，应使用显式方向重载或在服务端按接口约定设置查询选项，使游标比较方向与实际 ORDER BY 一致。Integration 的现有执行器根据选项中的 ID 方向选择比较符，不能只改变 ORDER BY 而保留错误的选项方向。

`CursorPagination.withQuery(records, query)` 在 `prevCursor` 非 null 时反转结果，再生成前后游标；因此传入的是本次取数顺序。`CursorPagination.of(total, records, query)` 只生成游标，不反转列表。Integration 的 `MybatisQueryHelper.convert` 使用后者，不能将这两个入口混用。[游标结果构造](../../wind-core/src/main/java/com/wind/common/query/cursor/CursorPagination.java)

### 一个完整的翻页过程

下面主类可保存为 `src/test/java/com/example/query/CursorPagingExample.java`。固定列表分别代表应用按表中条件和排序取回的结果；本例验证游标、方向与结果包装，不实现数据库查询。`Row` 保留名为 `id` 的成员字段，供游标生成读取。

```java
package com.example.query;

import com.wind.common.query.cursor.CursorPagination;
import com.wind.common.query.cursor.DefaultCursorQueryOptions;
import com.wind.common.query.cursor.DefaultCursorQueryOrderField;
import com.wind.common.query.supports.QueryOrderType;

import java.util.List;

public class CursorPagingExample {
    public record Row(long id) { }

    public static void main(String[] args) {
        var firstQuery = DefaultCursorQueryOptions.defaults();
        firstQuery.setQuerySize(2);
        var first = CursorPagination.withQuery(List.of(new Row(6), new Row(5)), firstQuery);

        var nextQuery = DefaultCursorQueryOptions.next(first.getNextCursor(), 2);
        System.out.println("下一批边界 id < " + nextQuery.asNextNumberId());
        var second = CursorPagination.withQuery(List.of(new Row(4), new Row(3)), nextQuery);

        var prevQuery = DefaultCursorQueryOptions.prev(second.getPrevCursor(), 2,
                DefaultCursorQueryOrderField.ID, QueryOrderType.ASC);
        System.out.println("上一批边界 id > " + prevQuery.asPrevNumberId());
        var previous = CursorPagination.withQuery(List.of(new Row(5), new Row(6)), prevQuery);

        var tailQuery = DefaultCursorQueryOptions.next(second.getNextCursor(), 2);
        var tail = CursorPagination.withQuery(List.of(new Row(2), new Row(1)), tailQuery);
        var endQuery = DefaultCursorQueryOptions.next(tail.getNextCursor(), 2);
        CursorPagination<Row> end = CursorPagination.withQuery(List.of(), endQuery);

        show("首批", first);
        show("下一批", second);
        show("返回上一批", previous);
        show("恰满的末批", tail);
        show("继续请求", end);
    }

    private static void show(String label, CursorPagination<Row> page) {
        System.out.println(label + " " + page.getRecords().stream().map(Row::id).toList()
                + " prev=" + page.hasPrev() + " next=" + page.hasNext()
                + " total=" + page.getTotal());
    }
}
```

两次边界输出分别为 `id < 5` 和 `id > 4`。结果如下；所有批次 `total` 均为 `-1`，因为本例没有统计总数。

| 步骤 | 展示记录 | hasPrev | hasNext |
| --- | --- | --- | --- |
| 首批 | `[6, 5]` | false | true |
| 下一批 | `[4, 3]` | true | true |
| 返回上一批 | `[6, 5]` | false | true |
| 恰满的末批 | `[2, 1]` | true | true |
| 继续请求 | `[]` | false | false |

当前实现根据 `records.size() < querySize` 判断是否到末尾，没有额外多查一条。末批恰好填满时仍返回 `nextCursor`，再请求一次才得到空结果。客户端遇到空结果应结束本次连续读取，不把 `hasNext=true` 当作下一批必定有数据的承诺。

返回的游标携带位置及辅助前翻结束判断的页号。客户端按原值保存与回传，不拼接页号，也不自行解析 ID；通过 URL 传递时交给 HTTP 库做参数编码。改变筛选、页大小、排序字段或逻辑展示方向后，清空两个游标从首页重新开始。为取上一批而临时反转查询方向，仍属于同一次翻页。

## 稳定排序与当前游标边界

游标比较字段必须能解释记录的展示顺序，并在结果范围内形成唯一顺序。ID 本身唯一且按 ID 排序时，单字段边界容易保持一致；对创建时间等非唯一字段排序，通用 keyset 方案通常需要同时携带时间和唯一 ID，并使用匹配的复合条件。

当前 Wind 默认游标不提供这样的复合边界。`AbstractCursorQuery` 允许的字段名是 `id`、`gmt_create`，而游标生成固定读取结果记录的 `id`；允许添加 `gmt_create` 排序，不代表自动生成了 `(gmt_create, id)` 比较条件。不能仅因两个字段都写进 ORDER BY 就声称分页无重复、无遗漏。[游标查询实现](../../wind-core/src/main/java/com/wind/common/query/cursor/AbstractCursorQuery.java)

服务端先查实体再转 DTO 时，生成游标所用 DTO 必须保留可读取、非空的 `id`。若 DTO 不提供 ID，应在仍有该边界字段的结果上生成游标，再做保持记录顺序和数量的转换。不要在生成游标后任意删除或重排记录。

游标中的 SHA-256 摘要用于检查查询对象与游标位置是否匹配，没有密钥，不是身份、授权或不可伪造凭证。当前摘要忽略 `prevCursor`、`nextCursor`、`orderTypes`、`queryType`；因此它也不会替应用验证逻辑排序及统计要求是否合理。每次查询仍需重新确定可信访问范围，COUNT 与列表查询使用相同的业务条件和权限边界。

## 总数与空结果怎样解释

`total=-1` 表示没有提供总数；`total=0` 才表示已知为零。只统计时 `records` 为空是正常情况，不能仅凭空列表判断业务没有数据。`QUERY_BOTH` 通常要求计数与列表两次读取，它们是否观察到同一快照由查询事务决定。

当前实现有以下结果保留限制：

- `CursorPagination.withQuery(total, records, query)` 和带 query 的 `of(...)` 在记录为空时直接返回 `empty()`，不会保留传入的 total、页大小和类型。结果变为 `total=-1`、`querySize=0`、`QUERY_RESET`，两个游标均为 null。
- 因此，Integration 当前游标执行器即使完成了 COUNT，只要结果列表为空，返回的总数也会丢失；将 `queryType` 设为 `COUNT_TOTAL` 后调用 `cursor(options)`，同样不能取得已统计的总数。
- 页码 `Pagination.empty()` 返回的页码和页大小为 `0`；不能根据空结果的这些字段反推调用方原请求。

只需总数时，使用应用独立的计数查询，或采用 Integration 页码执行器的 `COUNT_TOTAL` 入口。游标列表继续使用 `QUERY_RESET`；需要同屏展示总数时，由应用明确计数口径及结果承接，不依赖当前空游标页保留它。具体执行条件见 [Integration 查询与分页](https://github.com/fengwuxp/wind-integration/blob/main/docs/guides/mybatis-flex.md#query)。

## 通过 HTTP 传递查询与分页

客户端与服务端约定具体字段名、分页方式、排序取值及总数语义。使用 `@SpringQueryMap` 时，当前查询解析器会对属性调用 `toString()`，不会把排序数组自动展开成重复参数；带排序的游标查询应显式约定参数编码或使用专用请求 DTO，不能直接假设整个选项对象都能无损发送。[HTTP 查询对象的限制](http-clients.md#查询对象的适用范围)

JSON 读取使用 `wind-jackson` 的 `WindJacksonModules.apiModule()`，或已配置它的 `WindJson`。它能将 `WindPagination<Row>` 还原成具体页码或游标结果，并保留记录的泛型；自行创建的普通 `JsonMapper` 不会仅凭接口名知道如何构造这些对象。游标响应应保留游标类型所需字段，首批 `prevCursor=null` 也有明确含义。Wind 统一响应的解包与客户端组装配直接沿用[调用下游 HTTP 服务](http-clients.md)。

接入验证至少覆盖：首批和下一批的边界记录、前翻后的展示方向、恰满末批后的空请求、改变查询条件后的处理、DTO 的 ID 和 JSON 元素类型。数据库性能、索引利用及并发写入下的读取结果需要在实际查询实现中验证；本页的列表示例只证明公共模型行为。

[返回 Wiki](../README.md)
