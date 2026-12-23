# 请求追踪

一次请求可能调用多个方法、提交后台任务，再访问其他 HTTP 服务。要把这些位置产生的日志关联起来，需要一个贯穿调用过程的 `traceId`，还需要知道每段执行与调用方的父子关系。`wind-tracer` 负责在执行范围内绑定这些标识和上下文变量。

应用决定在哪里开始一条 trace、哪些操作属于子调用，以及跨线程时要带走哪些业务信息。Spring MVC 过滤器、任务装饰器和 HTTP 客户端拦截器分别接入请求、线程池和下游调用。应用显式依赖 `wind-logging` 并使用同批 `wind-server` 时，Logback 事件读取当前 Trace、共享变量和原生 MDC 字段，再交给控制台、文件或 Kafka 输出。

按 traceId 检索日志可以定位同一请求的失败位置；结合额外的耗时、调用结果和采集系统，才能进一步分析慢调用、调用树、调用频率、成功率及 SLA。当前模块提供上下文管理与日志关联，没有内置 span 耗时采集、采样或导出器；源码中的 OpenTelemetry 文档链接不表示已经接入 OpenTelemetry 或 Zipkin。

以下示例使用 JDK 25。先在项目中导入 Wind BOM。独立使用 Tracer 时添加 `com.wind.middleware:wind-tracer`，通过 `wind-server` 接入 HTTP 服务时会同时引入它。[Maven 依赖配置](../getting-started/existing-project.md)

[HTTP 入口](#接入-spring-mvc-服务) · [日志关联](#在日志里显示-traceid) · [线程池传播](#将请求上下文传给线程池) · [下游请求](#将-traceid-传给下游-http-服务) · [后台任务](#在后台任务中使用) · [API 参考](#执行与读取-api-参考)

## 作用域与父子调用

一次 Trace 包含一个或多个 span。比如处理订单请求时，接收请求、调用库存服务和执行后台任务可以分别产生 span，并沿用相同的 `traceId`。

| 字段 | 含义 |
| --- | --- |
| `traceId` | 整条调用链的标识，用于把相关日志关联起来 |
| `spanId` | 当前这段执行的标识，同一条 trace 的不同 span 各有自己的 ID |
| `parentSpanId` | 创建当前 span 时父 span 的 ID，根上下文中为空 |
| 上下文变量 | 当前 span 附带的键值，例如业务请求编号 |

例如根 span 为 `S001`，它调用的子 span 为 `S002`，再由 `S002` 提交两个经过上下文包装的任务，任务分别产生 `S003` 和 `S004`。四段执行沿用同一 `traceId`；`S002.parentSpanId=S001`，两个任务的 `parentSpanId` 都为 `S002`。这里产生的是同一 Trace 的子 span；普通业务方法调用本身不会自动创建 span。

应用通过 `WindTracer.TRACER` 访问当前上下文。当前默认实现使用 JDK 25 的 `ScopedValue`，把上下文的有效范围限定在 `run`、`call` 执行的函数内。函数结束后会恢复外层的上下文绑定，最外层结束后当前上下文为空。

`WindTraceContext.root()` 创建一个根上下文对象。`withTrace(traceId)` 使用外部传入的 traceId，空值或空白时生成新 ID。`child(parent)` 沿用父级 traceId，生成新的 spanId，并设置 parentSpanId。这些工厂方法只创建对象。执行函数并建立作用域，需要调用 Tracer 的执行方法。[上下文实现](../../wind-tracer/src/main/java/com/wind/trace/WindTraceContext.java)

下面的完整例子展示父子关系与作用域恢复。将它保存为 `TraceExample.java` 后运行。子调用中的两项比较、回到外层后的比较，以及最后的检查都会输出 `true`。

```java
import com.wind.trace.WindTracer;

public class TraceExample {
    public static void main(String[] args) {
        var tracer = WindTracer.TRACER;
        tracer.runWithNewContext(() -> {
            var parent = tracer.requireContext();
            String result = tracer.call(() -> {
                var child = tracer.requireContext();
                System.out.println(child.traceId().equals(parent.traceId()));
                System.out.println(child.parentSpanId().equals(parent.spanId()));
                return "子调用完成";
            });
            System.out.println(result);
            System.out.println(tracer.requireSpanId().equals(parent.spanId()));
        });
        System.out.println(tracer.currentContext().isEmpty());
    }
}
```

执行函数正常返回或抛出异常时，作用域绑定都会恢复。`RuntimeException` 原样抛出，`Callable` 抛出的受检异常会包装为 `BaseException`。[默认作用域实现](../../wind-tracer/src/main/java/com/wind/trace/DefaultScopeValueTracer.java)

## 跨线程和跨服务怎样延续上下文

一次调用在当前线程执行时，`run` 或 `call` 从当前作用域创建子 span。切换到普通线程池后，工作线程需要从提交方显式带来的上下文创建自己的作用域。HTTP 调用则通过请求头传递标识，由下游服务建立本地上下文。

| 调用方式 | 传递的内容 | 创建子上下文的时机 |
| --- | --- | --- |
| 当前作用域中调用 `run` / `call` | 当前 traceId 和上下文变量 | 调用时 |
| `wrap(parent, task)` 或 `CONTEXT_PROPAGATION` | 提交时捕获的父上下文对象 | 任务真正执行时 |
| 单参数 `wrap(task)` 或 `TRACE_ONLY` | 执行线程当时已有的上下文 | 任务真正执行时，普通工作线程通常会另起 trace |
| HTTP 请求头 `Wind-Trace-Id` | traceId 字符串 | 下游服务收到请求时 |

跨 HTTP 服务只传 traceId。业务变量和上游 spanId 需要应用按自己的协议另行传递。跨线程时保留父对象也不会冻结变量值，任务排队期间的修改可能被工作线程读到。变量的拷贝和并发边界见后面的上下文变量说明。

## Trace 上下文与日志 MDC

默认 ScopedValue Tracer 不再在进入或退出作用域时复制、清空原生 MDC。`wind-logging` 的 `WindMDCAdapter` 只读现有变量源，MDC 写操作保存在线程本地，`wind-server` 在 Boot 日志初始化后安装事件读取适配器，把当前上下文变量与原生 MDC 字段合并到事件快照。日志 pattern 的 `%X{__traceId__}` 等占位符读取该事件快照。

嵌套调用正常或异常退出后恢复父 Trace，随后产生的日志读取父级当前值。原生 `org.slf4j.MDC` 仍维护自己的存储，`MDC.get("__traceId__")` 不再借旧桥读取 Trace 身份，应用应调用 WindTracer。升级时须同时使用同批 BOM、logging、server、tracer 和 object-mask；只引入 Tracer 不会自动装配日志读取。[接入说明](kafka-logging.md#只读日志上下文)

## 接入 Spring MVC 服务

在需要处理 HTTP 请求的模块中添加 `wind-server`，其中已经包含 `wind-tracer` 和 HTTP 客户端组件 `wind-restful`。以下步骤适用于能够正常启动的 Spring MVC 服务。首次引入 `wind-server` 时，还要满足它的事务管理器要求。[启动条件](../faq.md#transaction-manager)

```xml
<dependency>
    <groupId>com.wind.middleware</groupId>
    <artifactId>wind-server</artifactId>
</dependency>
```

Wind 模板的启动类会扫描过滤器配置。已有应用如果只扫描自己的业务包，在应用已扫描的业务包下添加下面的配置类。

```java
import com.wind.server.configuration.WebFilterConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@Import(WebFilterConfiguration.class)
class RequestTraceConfiguration {
}
```

加载配置类后，追踪过滤器默认开启。使用 `wind.server.filter.trace-filter.enabled=false` 可以关闭它。[过滤器配置](../../wind-server/src/main/java/com/wind/server/configuration/WebFilterConfiguration.java)

向服务发送请求，下面的地址替换成自己的现有接口。

```sh
curl -i -H 'Wind-Trace-Id: demo-42' http://localhost:8080/api/orders/1001
```

响应头应包含 `Wind-Trace-Id: demo-42`。省略请求头时，过滤器生成 ID 并写入响应头。应用代码可以通过 `WindTracer.TRACER.requireTraceId()` 读取请求对应的 ID。没有得到响应头时，先检查容器里是否注册了 `traceFilter`。[响应头排查](../faq.md#trace-filter)

过滤器注册覆盖 Servlet 的 `REQUEST`、`ASYNC` 和 `ERROR` 分派，重新分派时会在当前处理线程重新建立 Trace 作用域。这不会自动把上下文带入 Spring MVC 的异步 `Callable`、`@Async`、`CompletableFuture` 或其他线程池；实际执行任务的线程仍需要在提交点使用下文的包装器或任务装饰器。

当前过滤器每次执行都从请求头读取 `Wind-Trace-Id`，没有把首次生成的 ID 保存到请求属性供后续分派复用。因此请求头为空时，后续分派会再次生成 ID；需要跨分派保持同一 ID 的应用，应让请求入口提供并保留该头，不能仅依赖响应头。过滤器建立的是本地父子上下文，不从请求头恢复上游 spanId。[分派与入口实现](../../wind-web/src/main/java/com/wind/web/trace/TraceFilter.java)

## 在日志里显示 traceId

先在应用显式引入 `com.wind.middleware:wind-logging`，并使用同批版本的 `wind-server` 与 `wind-tracer`，保留所需 Logback 后端。若从 `logback-kafka-appender` 迁移，应替换旧依赖，不同时引入两者。使用 Spring Boot 默认 Logback 配置时，在 `application.properties` 加入下面的控制台格式。

```properties
logging.pattern.console=%d{HH:mm:ss.SSS} %-5level [%thread] traceId=%X{__traceId__} spanId=%X{__spanId__} %logger - %msg%n
```

已有自定义 `logback-spring.xml` 时，把 `%X{__traceId__}` 和 `%X{__spanId__}` 加到相应 appender 的输出 pattern。再次调用接口，请求处理方法输出的日志就会带上 `demo-42`。将日志发往 Kafka 的配置见 [Kafka 日志](kafka-logging.md)。

## 将请求上下文传给线程池

请求方法把任务交给其他线程时，在提交任务的一侧捕获当前上下文。Spring 的 `ThreadPoolTaskExecutor` 可以通过 `WindTaskDecorators.CONTEXT_PROPAGATION` 自动完成这一步。

如果应用已经配置了线程池，在创建线程池的 Bean 方法中、返回对象前调用 `setTaskDecorator`。该方法会替换原装饰器，已有装饰器的应用需要组合两者的处理逻辑。新建线程池的配置示例如下，线程数和队列长度按任务负载调整。

```java
import com.wind.trace.task.WindTaskDecorators;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration(proxyBeanMethods = false)
class TaskConfiguration {
    @Bean
    ThreadPoolTaskExecutor orderExecutor() {
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(100);
        executor.setTaskDecorator(WindTaskDecorators.CONTEXT_PROPAGATION);
        return executor;
    }
}
```

在服务里注入 `orderExecutor`，从请求处理方法中调用 `orderExecutor.execute(task)`。任务里的日志与提交它的请求具有相同的 `traceId`，任务会获得新的 `spanId`。即使 HTTP 请求已经结束，工作线程仍然可以使用提交时捕获的父上下文。提交时没有 Trace 上下文时，装饰器先创建一个根上下文，再供工作线程创建子 span。

使用其他 `Executor` 时，在提交前显式包装任务。下面两行放在已经有 Trace 上下文的请求或任务中。

```java
var parent = WindTracer.TRACER.requireContext();
executor.execute(WindTracer.wrap(parent, task));
```

单参数 `WindTracer.wrap(task)` 和 `WindTaskDecorators.TRACE_ONLY` 在任务实际运行时读取上下文，普通工作线程会因此另起一条 trace。`CONTEXT_PROPAGATION` 捕获的是提交时的父上下文对象，子 span 及其变量拷贝在工作线程执行时才创建。任务排队期间继续修改父对象，会影响任务随后读取到的变量。跨线程共享可变变量时需要由应用保证一致性。[装饰器实现](../../wind-tracer/src/main/java/com/wind/trace/task/ContextPropagationTaskDecorator.java)

默认任务装饰器不捕获或恢复原生 `org.slf4j.MDC` 的 Map 和栈；它们仍属于各自线程。应用若需要把原生 MDC 一同带入任务，应在自己的上下文扩展中显式捕获，并在任务结束时恢复工作线程原有值。Wind Trace 作用域结束不会替应用清理这些原生值。

## 将 traceId 传给下游 HTTP 服务

在创建 Spring `RestClient` 的位置添加 `HttpTraceRequestInterceptor`。下面的方法放进应用的配置类，`inventory` 地址替换为实际下游服务地址。

```java
import com.wind.client.rest.HttpTraceRequestInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.web.client.RestClient;

@Bean
RestClient inventoryClient() {
    return RestClient.builder()
            .baseUrl("http://inventory:8080")
            .requestInterceptor(new HttpTraceRequestInterceptor())
            .build();
}
```

出站请求缺少 `Wind-Trace-Id` 时，拦截器补入当前 ID。下游启用 `TraceFilter` 后，先核对响应头是否返回同一个 ID。下游还需[接入追踪日志](#在日志里显示-traceid)，并在请求作用域内实际输出一条日志，才能用该 ID 检索。

这个头只携带 `traceId`，下游创建本地 span，无法从中恢复上游 spanId。该拦截器不实现 W3C `traceparent` / `tracestate` 协议。[HTTP 拦截器](../../wind-client/wind-restful/src/main/java/com/wind/client/rest/HttpTraceRequestInterceptor.java)

## 在后台任务中使用

独立批处理程序可以引入 `com.wind.middleware:wind-tracer`，并在任务入口调用 `WindTracer.TRACER.run`。需要返回值时使用 `call`。这只建立 Trace；非 Spring 应用的日志配置和上下文读取接入由应用提供。下面的代码放在任务方法内。

```java
import com.wind.trace.WindTracer;
import org.slf4j.LoggerFactory;

var log = LoggerFactory.getLogger("reconciliation");
WindTracer.TRACER.run(() -> log.info("开始对账"));
```

`run` 在没有上下文时创建 trace，在已有上下文时创建子 span。最外层执行结束后，`currentTraceId()` 返回空的 `Optional`。如果在上下文以外调用 `requireTraceId()`，会抛出 `IllegalStateException`。

## 上下文变量与快照

在已经建立的作用域中，用 `putVariable` 写入业务变量，`getContextVariable` 读取，`removeVariable` 移除。`putVariable(name, null)` 同样会移除该键。`getContextVariable(name, defaultValue)` 可为缺少的键指定默认值。需要强制存在时使用 `requireContextVariable(name)`。变量按调用方声明的类型读取，需要保持同名变量的类型一致。

下面的代码放在业务方法中。子 span 会继承 `orderNo`，对子级的修改不会改变父级映射中的值。

```java
import com.wind.trace.WindTracer;

var tracer = WindTracer.TRACER;
tracer.run(() -> {
    tracer.putVariable("orderNo", "A-17");
    tracer.run(() -> {
        String inherited = tracer.getContextVariable("orderNo");
        System.out.println(inherited); // A-17
        tracer.putVariable("orderNo", "A-18");
    });
    String original = tracer.getContextVariable("orderNo");
    System.out.println(original); // A-17
    tracer.removeVariable("orderNo");
    String fallback = tracer.getContextVariable("orderNo", "unknown");
    System.out.println(fallback); // unknown
});
```

`getContextVariables()` 返回当前映射的不可修改视图。后续调用 `putVariable` 或 `removeVariable` 时，之前取到的视图也会反映变化。需要固定当前键值时，在作用域中执行 `new HashMap<>(tracer.getContextVariables())`。这会浅拷贝映射，其中 List、自定义对象等可变值仍与原值共享引用。

当前变量存储使用 `HashMap`，应用若把同一个上下文对象交给多个线程并同时修改变量，需要自行控制并发访问。创建子 span 时也只会浅拷贝变量映射。线程池包装任务时保留父对象，直到任务执行才创建子级，因此捕获父对象并不能冻结所有业务数据。需要提交时固定一份外部业务上下文，可以通过任务装饰器扩展点自行生成快照。

接入 wind-logging 后，事件读取时将共享变量转为字符串。`putVariable`、`removeVariable` 和 `writeView()` 的修改会反映到随后产生的日志；已经准备的异步事件保留原快照。普通字段由原生 MDC 的本地值覆盖同名源值，remove/clear 删除本地覆盖后重新显示源值；这些 MDC 操作不修改 Tracer。线程复用时，调用方负责清理本地 MDC。

身份副本使用 `__traceId__`、`__spanId__`、`__parentSpanId__`；日志按普通字段规则合并，原生 MDC 同名值优先。修改或删除副本会改变日志字段，但不会改变 Trace 属性，接入层不再自动校正身份。[上下文变量实现](../../wind-tracer/src/main/java/com/wind/trace/WindTraceContext.java) · [日志输出接入](../../wind-server/src/main/java/com/wind/server/logging/WindTraceLogbackMdcAdapter.java)

## 扩展任务上下文传播

应用如果还维护独立于 Wind Trace 的任务上下文，例如自己的 `ScopedValue` 或 `ThreadLocal`，可以继承 `ContextPropagationTaskDecorator`，实现两个钩子。

| 钩子 | 执行位置 | 应做的事 |
| --- | --- | --- |
| `snapshotContextVariables()` | 提交任务的线程 | 读取并复制应用的上下文，返回本次任务需要的值 |
| `runWithSnapshot(snapshot, action)` | 执行任务的线程 | 在快照所描述的上下文内调用 `action.run()`，结束后恢复此前状态 |

默认装饰器的额外业务快照为空。`snapshotContextVariables()` 的返回对象会原样传给执行线程，装饰器不会替应用复制或冻结它；需要固定提交时的值时，应在钩子中完成必要复制。该钩子管理额外业务上下文，不改变 Wind Trace 子级在任务执行时才拷贝父变量的时机。应用已有的任意 ThreadLocal 需要通过这些钩子显式传递。`runWithSnapshot` 应把上下文绑定限定在任务执行范围内，并在正常返回和异常退出时恢复旧状态。使用 `ScopedValue` 时可把 `action` 传给相应的 `ScopedValue.where(...).run(action)`。使用 `ThreadLocal` 时用 `try/finally` 保存并恢复工作线程此前的值。[扩展钩子](../../wind-tracer/src/main/java/com/wind/trace/task/ContextPropagationTaskDecorator.java) · [上下文恢复示例](../../tests/src/test/java/com/wind/trace/task/ContextPropagationTaskDecoratorTests.java)

扩展通过 `runWithSnapshot` 管理任务作用域。旧的 `restoreContextVariables`、`clearContextVariables` 钩子已移除，原实现需要把恢复与清理合并到 `runWithSnapshot` 中。自定义装饰器准备好后，在创建应用线程池时用 `setTaskDecorator` 注册它。

## 执行与读取 API 参考

| 需要完成的操作 | API | 当前行为 |
| --- | --- | --- |
| 执行没有返回值的逻辑 | `run(Runnable)` | 当前已有上下文时创建子 span，否则创建根上下文 |
| 执行并取得返回值 | `call(Callable<T>)` | 与 `run` 使用相同的父子规则，返回函数的结果 |
| 从指定父级创建子 span | `runWithContext(parent, action)` / `callWithContext(parent, action)` | 执行时创建 `child(parent)`，当前 spanId 会与传入对象不同 |
| 独立开始一条 trace | `runWithNewContext(action)` / `callWithNewContext(action)` | 创建新的 traceId，不继承已有上下文变量 |
| 延迟执行，并延续提交方 trace | `WindTracer.wrap(parent, task)` | 包装为 Runnable 或 Callable，执行时从指定父级创建子 span |
| 延迟到执行时再选择上下文 | `WindTracer.wrap(task)` | 执行时调用默认 Tracer 的 `run` 或 `call` |
| 当前上下文可有可无 | `currentContext()`、`currentTraceId()`、`currentSpanId()`、`currentParentSpanId()` | 返回 `Optional`。根上下文的 parentSpanId 也是空值 |
| 调用方必须已经建立上下文 | `requireContext()`、`requireTraceId()`、`requireSpanId()` | 缺少上下文时抛出 `IllegalStateException` |

旧接口中的 `trace(...)`、`getTraceId()`、`clear()` 和 `TraceContextTask` 不属于当前 API。新接入通过 `run` / `call` 等执行方法管理绑定与退出，在作用域内用 `requireTraceId()` 读取，允许无上下文的调用用 `currentTraceId()` 判断，跨线程传播使用 `ContextPropagationTaskDecorator`。

当前获取 spanId 的方法名为 `requireSpanId()`。需要读取父 ID 时，可以用 `currentParentSpanId()`，或从 `requireContext().parentSpanId()` 读取。[WindTracer 接口](../../wind-tracer/src/main/java/com/wind/trace/WindTracer.java) · [作用域执行接口](../../wind-tracer/src/main/java/com/wind/trace/ScopeValueTracer.java)

## 源码中的主要类型

| 类型 | 在当前实现中的作用 |
| --- | --- |
| `WindTracer` | 执行、读取和修改上下文的公共入口，`TRACER` 是内置实例 |
| `ScopeValueTracer` | 定义 `run`、`call` 及其指定父级、独立创建上下文的执行契约 |
| `WindTraceContext` | 保存追踪标识和变量，提供根、子上下文工厂。类型为 `final`，附加业务信息可放进上下文变量 |
| `DefaultScopeValueTracer` | 内置的 ScopedValue 实现，包内可见，供 `TRACER` 使用 |
| `WindThreadTracer` | 源码保留的 ThreadLocal 实现，包内可见且标记 `@Deprecated(forRemoval = true)`；不是默认入口，也没有自动按 JDK 切换的配置 |
| `WindMDCAdapter` | wind-logging 提供的标准 MDCAdapter，读取 ReadonlyContextVariables，MDC 写操作保存在独立 ThreadLocal |
| `ContextPropagationTaskDecorator` | 捕获父 Trace，并为额外业务上下文提供扩展钩子 |
| `TraceTaskDecorator` | 在任务执行时建立 Trace 作用域 |
| `WindTaskDecorators` | 提供 `CONTEXT_PROPAGATION` 和 `TRACE_ONLY` 两个装饰器入口 |

当前 `WindTracer.TRACER` 固定使用 `DefaultScopeValueTracer`，应用侧通过这一入口使用 JDK 25 的实现。若要实现新的 `WindTracer` 或 `ScopeValueTracer`，需要在自己的调用入口和装饰器中明确使用新实例。内置 HTTP 集成仍引用 `WindTracer.TRACER`。[模块源码](../../wind-tracer/src/main/java/com/wind/trace/)

[返回 Wiki](../README.md)
