# Maven 依赖与版本管理

在现有 Maven 项目中，可以通过 `wind-dependencies` BOM 统一管理 Wind 版本，再添加所需组件的依赖。BOM 统一管理版本，组件依赖决定哪些库进入应用。下面以 `wind-jackson` 为例，它提供 Java 对象与 JSON 之间的转换。其他模块的依赖名称见[模块参考](../reference/modules.md)。

本文使用 Wind `4.1.0-SNAPSHOT` 和 JDK 25，该版本基于 Spring Boot 4.1.0。先确认项目配置的 Maven 仓库能够解析这版 Wind。需要从源码安装构件时，按[本地构建说明](../contributing.md#local-install)操作。

## 导入 BOM

在项目 `pom.xml` 的 `dependencyManagement` 中加入下面的配置。多模块工程通常放在父 POM 中。

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>com.wind.middleware</groupId>
            <artifactId>wind-dependencies</artifactId>
            <version>4.1.0-SNAPSHOT</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>
```

已有 `dependencyManagement` 时，把 Wind 条目加入其中的 `dependencies`。应用若同时导入其他 BOM，需要检查 Maven 最终解析的 Spring 和 Jackson 版本是否符合应用要求。

## 添加组件依赖

在使用 JSON API 的模块 POM 中添加 `wind-jackson`。它的版本由上面的 BOM 提供。

```xml
<dependencies>
    <dependency>
        <groupId>com.wind.middleware</groupId>
        <artifactId>wind-jackson</artifactId>
    </dependency>
</dependencies>
```

重新加载 Maven 项目后，即可使用 `com.wind.jackson.WindJson`。后续增加其他功能时，在对应模块的 `dependencies` 中添加所需构件即可。

## 调用 API

在使用该依赖的模块中创建下面的 Java 类，然后运行 `main`。示例将 JSON 数组读成订单编号列表，控制台输出 `[1001, 1002]`。

```java
import com.wind.jackson.WindJson;
import java.util.List;

public class JsonExample {
    public static void main(String[] args) {
        List<Long> orderIds = WindJson.parseArray("[1001,1002]", Long.class);
        System.out.println(orderIds);
    }
}
```

对象转换可使用 `WindJson.parseObject(json, TargetClass.class)`，序列化可使用 `WindJson.toJsonString(value)`。泛型对象、日期和空值的更多示例见 [WindJson 测试](../../wind-jackson/src/test/java/com/wind/jackson/WindJsonTests.java)。
