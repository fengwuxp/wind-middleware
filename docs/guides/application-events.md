# 在事务提交后发布应用事件

业务写入尚未提交时，监听器不应把这次变化当成已经完成。例如，订单事务最终回滚，就不应触发依赖新状态的通知。应用事件可以把后续处理与当前业务方法分开；何时发布、在哪个线程处理，以及失败后能否恢复，需要分别选择。

`wind-common` 的 `SpringEventPublishUtils` 提供立即发布、提交后发布和异步发布入口。它使用当前应用的 Spring 事件发布器，适合进程内协作。跨进程消息见 [RocketMQ 指南](rocketmq.md)，线程池额度和拒绝处理见[异步任务与执行限制](async-tasks.md)。

## 准备事件发布入口

在已按[Maven 接入](../getting-started/existing-project.md)管理版本的模块中添加 `com.wind.middleware:wind-common`。使用 `wind-server` 时，该依赖及 Spring 上下文工具会随启动接入；只使用公共库时，将 `SpringApplicationContextUtils` 注册为 Bean，例如在配置类上使用 `@Import(SpringApplicationContextUtils.class)`。类型位于 `com.wind.common.spring`，已有该 Bean 时无需重复注册。

调用应发生在 Spring 上下文初始化之后。工具尚未取得发布器时会报 `application event publisher no init`。提交后执行还要求当前线程同时存在实际事务和事务同步；例如应用使用匹配数据源的事务管理器，通过 Spring 代理调用 `@Transactional` 业务方法。只有同步状态、没有实际事务时，按无事务处理。

事件表示一次已经确定的业务事实。发布前确定内容，发布后不要继续修改同一个事件对象；延迟调用和异步队列不会自动为任意对象保存不可变快照。

## 先选择发布时机

| 需要的行为 | 入口 | 普通事件的执行时机 |
| --- | --- | --- |
| 立即交给 Spring | `publishEvent(event)` | 当前调用内发布，即使业务随后回滚也不会撤回 |
| 等当前事务提交后再发布 | `publishWithTransactionCommitOrImmediately(event)` | 有实际事务时登记提交后回调；无事务立即发布，回滚时不投递 |
| 交给线程池发布 | `publishAsync(event)` | 立即提交任务，不等待普通事件所在的业务事务提交 |
| 只做投递，不保存事件或记录结果 | `publishDirectly(event)` | 直接调用 Spring 发布器，不增加事务回调或主动切换线程 |

表中的时机适用于普通事件。`publishAsync` 返回表示普通事件已提交到线程池，执行结果还取决于监听器和事件广播器的配置。线程池拒绝、监听器异常和进程退出需要分别处理。若事件实现了 `PersistentEvent`，事务内调用返回时可能尚未入队，详见[保存与恢复](#需要保存事件并恢复处理时)。

例如，先在类中导入 `com.wind.common.spring.SpringEventPublishUtils`。完成业务写入后，在同一个事务方法内发布已构造的 `orderChanged` 事件。监听器用 `@EventListener` 接收对应类型。

```java
SpringEventPublishUtils.publishWithTransactionCommitOrImmediately(orderChanged);
```

正常提交时，监听器在提交完成后收到事件；事务回滚时不收到。无事务调用则立即发布。监听器抛出的异常不能撤销已经提交的业务事务；提交后的监听器如需写库，应使用可独立提交的事务，不依赖已经结束的原事务继续提交。

## 同一事件重复发布时

普通对象每调用一次就登记一次。需要在一次事务中合并重复通知时，事件可实现 `com.wind.common.spring.event.SpringTransactionEvent`，用 `getEventId()` 标识同一次事件。提交后入口遇到重复 ID 时保留**首次**事件，后续对象不会替换它；这不是“最后一次状态覆盖前面”的机制，也不是跨进程幂等。

当前去重 ID 保存在 ThreadLocal，只在提交回调中清理。回滚后可能残留，同线程嵌套新事务也会共享这份集合，因此不能依赖它处理回滚重试或独立事务间的去重。需要这些行为时，使用普通事件并由应用维护可靠的事件标识和幂等记录。新调用使用上面的 `publishWithTransactionCommitOrImmediately`，旧名 `publishEventIfInTransaction` 已不属于当前 API。[提交回调与去重实现](../../wind-common/src/main/java/com/wind/common/spring/SpringEventPublishUtils.java)

## 需要保存事件并恢复处理时

先确定谁能确认事件处理完成。`publishAsync` 把发布工作交给线程池，监听器仍可在工作线程内同步完成。若监听器自己再提交后台任务，发布器返回时，这个任务可能还没开始。

事件实现 `com.wind.core.event.PersistentEvent`，应用提供 `EventPersistence` Bean。若所有监听器都能同步完成并向发布器传播异常，可使用以下自动记录流程。

1. `publishEvent`、`publishAsync` 和提交后入口都会先在调用线程执行 `save`；保存失败时不投递。
2. 存在业务事务时，提交后才发布或提交异步任务；回滚时不投递。保存是否与业务一起回滚，取决于存储实现是否参与同一事务。
3. 发布器正常返回后调用 `markSucceeded`；发布抛错或异步入队被拒绝时调用 `markFailed`。结果记录失败不能当作业务处理已经失败，重试前应核实实际结果。

没有 `EventPersistence` Bean 时，默认的 `EventPersistence.NONE` 不保存任何记录，事件仍会投递。应用需要自行提供存储、恢复扫描、重新投递和监听器幂等处理。

**监听器另起异步任务时**，若要记录业务最终结果，应用可以在原事务内保存事件，提交后调用 `publishDirectly(event)`，由实际处理方在完成后记录结果。这个入口只负责投递，保存、提交后调度、投递失败和结果更新都由应用处理。若继续使用自动记录入口，应将投递状态与后台业务状态分开保存，避免两个处理方更新同一条成功标记。

例如，监听器只把通知交给后台任务，任务稍后发送失败。即使发布器已正常返回，通知也应显示发送失败或待重试。验证时要观察任务结束后的状态。提交后的业务写入和结果更新需要独立可提交的事务。

事件 ID 在创建时确定，同一次事件重新投递继续使用原 ID 与内容；不同事件使用不同 ID。存储实现需拒绝同 ID 的内容冲突，不因重复保存重置已经确认的结果。事件内容及失败摘要按用途脱敏。[事件持久化契约](../../wind-core/src/main/java/com/wind/core/event/EventPersistence.java) · [字段脱敏](data-masking.md)

## 核对实际结果

接入时分别检查提交、回滚和无事务三条路径，再验证重复 ID、监听器异常和异步拒绝。采用持久事件时，还要核对保存参与的事务、结果更新失败后的状态与重新投递行为。已有测试可供理解契约，但不能代替应用自己的事务管理器、监听器和存储实现验证。[现有测试](../../tests/src/test/java/com/wind/common/spring/SpringEventPublishUtilsTests.java)

[返回 Wiki](../README.md)
