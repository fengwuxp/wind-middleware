# 语雀知识库迁移计划

这份计划用于安排迁移和逐轮对账，不作为开发者的接入手册。知识库正文落到各主题指南，迁移过程与待核事项留在这里。

## 目标与当前范围

在用户确认的范围内，将 [Wind 语雀知识库](https://www.yuque.com/suiyuerufeng-akjad/wind) 的正文、示例和图表信息完整整理成可检索、可维护的开发者 Wiki。重复内容合并，历史用法标明适用版本及当前替代方式。开发者应能看清能力解决什么问题、适用条件、组件如何配合、怎样接入和验证；维护人员应能找到配置和故障处理依据。

2026-11-27 首轮盘点：语雀首页显示 64 篇文档、73881 字，已从展开后的目录取得 59 个唯一文档链接。差额 5 篇尚待核清，不能据目录计数宣称已读完全文。现有三个项目的公开文档共 39 页（包含根 README），已经整理的正文继续复用。

正文归属已由用户确认：Middleware Wiki 提供统一入口，规范、最佳实践和通用工程经验统一放在本项目；Security、Integration 的能力专属内容由各自 Wiki 维护。前端工程实践也在本项目整理，读取后确认适用工程与版本。同一篇同时包含通用原则和模块细节时，分别归位并互相引用；读完正文仍无法判断归属时，先向用户确认。

2026-12-03 范围调整：查询构建器文章以及 Java 21 → 25、Spring Boot 3.5.x → 4.x、Java 8 → 21 三篇升级教程均不再同步。查询构建器已迁入的正文与导航已删除，三篇升级教程尚未创建；不为这些排除项新建页面或继续取证。既有使用指南中说明当前适用版本的必要内容继续保留。

2026-12-10 范围调整：用户确认《SpringApplicationUtils 使用踩坑记录》只是历史 Bug 修复记录，Wiki 忽略，不迁入正文，也不继续开展该篇的源码分析。文档整理先判断读者需要保留什么，只有使用说明存在具体疑义时才定向查证。

2026-12-10 交付边界：用户确认《平滑部署》的 OSS Secret 加密块保留待核，不影响其他文档交付。该块不解锁、不猜测、不复制凭据；其余已承接内容继续完成目录、导航与文档一致性检查。

## 组织原则

- 按读者任务组织，先讲背景、概念和协作流程，再引入关键抽象及使用方式。类型名留在接口说明和示例中。
- 一份正文承接一个能独立理解或使用的主题；原文之间只是算法、场景或步骤差异时合成章节。原文标题和目标文件不要求一一对应。
- 保留原文中影响使用的条件、默认值、约束、失败行为和必要例子；纠正旧坐标、旧版本和已改变的实现。源码链接供深入阅读，不能代替正文。
- 开发者 Wiki 不引用语雀原文，也不依赖原文补全步骤。正文、代码、表格和图片中的有效信息必须在所属主题中承接，兼顾完整性与可读性。来源链接只留在本迁移台账用于逐篇对账；移除链接不代表内容已经迁完。
- 接入说明、配置参考、升级教程和故障分析各有写法，不给每篇强套同一组标题。已有章节能够承接就扩充，不为目录完整先建空页。
- 语雀中的云效、阿里云和特定前端工程用法写明适用对象，不成为所有 Wind 应用的默认前提。接口、扩展点和宿主业务服务分别说明。
- 核心背景与条件放在读者第一次需要判断的位置；长配置表和例外情况集中到同页参考段或明确链接。避免反复解释同一边界。
- 版本事实以本轮选定的源码为准。并行中的 logging、object-mask 等改造在稳定基线确认后单独对齐，不覆盖其设计和实现。

小说家视角用于阅读顺序、因果承接与节奏；文档撰写负责信息层级、示例、检索和排版；架构师核对概念、职责、执行流程与源码；华夏智慧用于校准主次、名实和取舍。技术正文不用文学修辞或经典术语装饰。

## 目录与大纲

以下是导航主题和候选承接位置，现有路径保持稳定。只有正文确认确实需要独立页面时，才创建候选文件。

| 导航主题 | 读者要完成的事 | 承接位置 |
| --- | --- | --- |
| 开始使用 Wind | 判断是否适用，选择项目与模块，创建或接入服务 | 现有 overview、getting-started、reference/wind-projects |
| 开发接口与查询 | 处理请求、调用下游、验签、注入上下文、分页与游标查询 | 现有 web-server、i18n；候选 http-clients、request-signing、pagination-and-cursors |
| 异步与后台任务 | 传递上下文、限制并发与速率、收发消息、执行分片任务、生成业务编号 | 现有 request-tracing；候选 async-tasks、rocketmq、scheduled-jobs、sequence-generation |
| 资源与业务组件 | 按需接入认证、云资源、Excel、IM 和支付能力 | 统一入口链接所属项目正文；优先补充已有 Security、Integration 指南 |
| 部署与诊断 | 构建镜像、配置探针、滚动更新、观测运行、定位问题 | 候选 operations/ 下的 observability、container-images、kubernetes、aliyun-devops、startup-warmup、troubleshooting |
| 构建、测试与协作 | 构建模块和模板、编写及运行测试、遵循已有工程约定 | 现有 contributing；候选 development/ 下的 testing、conventions、logging、git-workflow |
| Web 应用开发与发布 | 处理前端工程、主题、缓存与发布更新 | 本项目 frontend/ 工程实践；确认实际工程和版本 |

文件名使用英文小写和连字符，标题使用面向任务的中文。继承现有 getting-started、guides、reference；operations、development、frontend 按实际主题组织，不预建整棵目录。

每篇正文起笔前先写出它要回答的几个读者问题。接入指南通常要交代概念与流程、依赖与配置位置、最小调用、预期结果和真实限制；具体是否使用表格、代码或流程图取决于内容，不设置固定配额。

## 分轮推进

第 2—6 轮是主题阶段，每个阶段可以分多个小批。每批先读完相关原文（包含延迟加载的代码、表格与图片），再对照源码和现有正文。默认选择 2—5 个有关联的主题成批交付；内容较重时缩小批次。目录差额继续独立核查，不阻塞已有来源的主题。

| 轮次 | 工作与产物 | 验收重点 |
| --- | --- | --- |
| 0：建立迁移基线 | 完成本轮已确认的 MFA、支付和 Nacos 文档修复，保留定向验证证据 | 修复结果与正文一致；并行工作不混入 |
| 1：全库对账 | 核查 59/64 差额，确定目录中每篇的初步去向与处理方式；固定 JDK、Boot、Wind 版本及导航；全文随主题批次读取 | 已识别条目都有去向，差额单列追踪；不能把目录盘点标成迁移完成 |
| 2：日常后端开发 | HTTP 客户端、签名、查询/游标、上下文、审计、幂等；补强已有服务端说明 | 开发者知道前提、接线方式、结果与失败边界；示例使用当前 API |
| 3：异步与跨项目能力 | 线程/并发装饰器、MQ、分片任务、序号；补 Excel、IM 与专属项目主题 | 公共抽象、实现与宿主责任明确；状态和重复执行语义准确 |
| 4：部署、观测与诊断 | Actuator、Arthas、容器、云效、Kubernetes、JIT 预热，串联配置、Trace 和日志 | 通用路径与供应商路径分清；命令、生命周期、诊断结果有适用条件 |
| 5：测试、协作与前端 | Jacoco、H2 函数、工程规范、Git 流程；前端开发与发布材料 | 历史实践不自动变成新制度；前端材料不冒充后端模块功能 |
| 6：逐篇对账与总验收 | 补齐纳入范围的来源差异；检查全库导航、重复内容与遗留事项 | 每个来源都有已承接、待核或明确忽略的状态；版本、验证和未验证项可对账 |

当前版本的适用性仍随每个使用示例核对；不再单独同步已排除的升级教程。

## 每轮如何审阅与对账

主笔先按原文和实现成稿，源码审阅者检查配置、接口与执行过程，接入开发者沿步骤检查缺失前提与结果，编辑再检查衔接、详略和导航。重要认证、支付、隔离或配置时机由独立审阅者核对证据。发现实现缺陷时单列修复，不通过改写文档掩盖。

逐篇记录四种不同状态：目录已识别、全文已读取、源码已对齐、迁移已验收。每轮交付明确改了哪些页面、哪些原文得到承接、如何验证、还剩什么；不把链接检查、编译或单测说成真实云环境通过。

图片和附件先确认其解释作用及适用版本，再决定保留、重绘或改成文字。示例中的真实账号、地址和凭据引用需要核对，公共指南使用能说明含义的示例值。语雀当前作为读取来源；修改或删除原文、发布到外部站点另行安排。

## 逐篇来源与初步去向

以下 64 条已核实标题、链接和当前去向：2026-12-01 补入四篇项目规范子页，2026-12-02 补入 Git 日志压缩清理脚本。各条状态按分批承接与验收记录更新，不再使用首轮目录差额判断进度。当前 5 篇排除，58 篇已有承接记录，《平滑部署》的可见内容已承接，OSS Secret 加密块按用户决定单独保留待核。各批证据见文末，源码和运行验证的边界沿对应记录保留。

| 主题 | 语雀原文 | 负责位置 | 初步承接与处理 |
| --- | --- | --- | --- |
| 基础与入门 | [Quick Start](https://www.yuque.com/suiyuerufeng-akjad/wind/wua5a6g571qpmk9m) | Middleware | 全文、八个代码块及 Catalog／端口参考已对账；保留现有操作步骤，补仓库与规范入口，见 5-R |
| 基础与入门 | [Wind 一个企业级开发框架](https://www.yuque.com/suiyuerufeng-akjad/wind/uo9kf5s1277vi3cg) | Middleware | 全文、23 个代码块及七张表已逐项核去向；入口保留定位与导航，Redis／DTP／查询参数归既有专题，见 5-R |
| 基础与入门 | [Features](https://www.yuque.com/suiyuerufeng-akjad/wind/frg18n25vz07swqu) | Middleware | 全文、两段代码及两张表已对账；校正模块归属与 Javet，补应用事件指南，见 5-R |
| 配置与中间件 | [从配置中心加载配置启动应用](https://www.yuque.com/suiyuerufeng-akjad/wind/lb2kacr9ch1l70td) | Middleware | 全文、十段代码、三张表与 IDEA 图已对账；校正旧键及解密回退，补客户端配置与导航，见 5-R |
| 配置与中间件 | [Mybatis-Flex-Extends](https://www.yuque.com/suiyuerufeng-akjad/wind/bluiaqx0oy14krfn) | Integration | 全文、33 个代码块与 23 张表已对账；查询、隔离和诊断归既有三篇指南，旧消费者专用代码与通用语义分别处理；见 5-P |
| 配置与中间件 | [数据库相关](https://www.yuque.com/suiyuerufeng-akjad/wind/az5bsbqop0r6g3gd) | Middleware（连接池配置） | 全文仅六项 HikariCP 属性，已并入 `guides/nacos-config.md` 的连接池小节；见 5-J 记录 |
| 异步与任务 | [Dynamic Thread Pool 集成](https://www.yuque.com/suiyuerufeng-akjad/wind/is2iu6bhpfgp0liq) | Middleware | 已并入 `guides/async-tasks.md` 的可选 DTP、配置发现与兼容条件；见 3-A 记录 |
| 异步与任务 | [Sentinel 集成 & 扩展](https://www.yuque.com/suiyuerufeng-akjad/wind/rzhymfyxz14v6x8g) | Middleware | 九个代码／输出块已完整读取，新增 `guides/flow-control.md` 承接资源、存储轮询及指标；保留 HTTP／Nacos／MQ 使用入口，见 5-I 记录 |
| 异步与任务 | [RocketMq 集成](https://www.yuque.com/suiyuerufeng-akjad/wind/bc0n3009718yipp7) | Middleware | 已并入 `guides/rocketmq.md`，含命名、环境、发送消费与流控；见 3-B 记录 |
| 异步与任务 | [Elasticjob 集成](https://www.yuque.com/suiyuerufeng-akjad/wind/naysf7lkyxzy9h6e) | Middleware | 已并入 `guides/scheduled-jobs.md`，含注册、分片、参数及执行职责；见 3-B 记录 |
| 跨项目组件 | [对象存储 （OSS）集成](https://www.yuque.com/suiyuerufeng-akjad/wind/pc1gu9ukxahqwqe1) | Integration | 正文与七块代码已完整对账，含展开的客户端及桶模板接口；公共概念由 `guides/common-apis.md` 承接，操作与限制补入 `guides/alibabacloud/oss.md`，见 5-N |
| 跨项目组件 | [KMS （秘钥管理）集成](https://www.yuque.com/suiyuerufeng-akjad/wind/re1g3mtumxczglfe) | Integration | 概念、方法表与十七块代码／配置已对账；公共概念、认证迁移、KMS 与文本包装各归既有指南，纠正旧默认顺序和能力泛化，见 5-N |
| 观测与诊断 | [Wind-Tracer](https://www.yuque.com/suiyuerufeng-akjad/wind/mrzvfd5pz4e8fgd3) | Middleware | 正文、五块代码、接口表和原图已对账；按当前 ScopedValue／run／call API 校正，见 5-Q |
| 观测与诊断 | [Trace 相关介绍](https://www.yuque.com/suiyuerufeng-akjad/wind/hbxwcuu4hym4887q) | Middleware | 概念表与父子／兄弟 span 图已对账，区分日志关联和完整观测平台能力；见 5-Q |
| 接口与安全 | [数据脱敏支持](https://www.yuque.com/suiyuerufeng-akjad/wind/oa8ikxo30elb0t0v) | Middleware | 正文、五块代码与原图关系已对账；新增 `guides/data-masking.md`，HTTP／日志保留各自接线；见 5-Q |
| 接口与安全 | [多因素认证（MFA）支持](https://www.yuque.com/suiyuerufeng-akjad/wind/bgcf8hcd1ga1sxq0) | Security | 全文、28 个代码／流程块、三张表及两处相同流程图已对账；在 `guides/captcha-and-mfa.md` 与模块参考中补绑定、状态与接线边界，见 5-O |
| 接口与安全 | [通过签名方式访问接口](https://www.yuque.com/suiyuerufeng-akjad/wind/zl1ygpq3pitl00qp) | Middleware | 已并入 `guides/request-signing.md` 的双端协议与接入流程；见 2-C 记录 |
| 接口与安全 | [摘要签名](https://www.yuque.com/suiyuerufeng-akjad/wind/yfc5dmdpnxrtsmfu) | Middleware | 已并入同页 HMAC 文本、算法与示例章节；见 2-C 记录 |
| 接口与安全 | [Sha256 With Rsa 签名](https://www.yuque.com/suiyuerufeng-akjad/wind/soqzi3epvmbau6fr) | Middleware | 已并入同页 RSA 文本、密钥与验签章节；见 2-C 记录 |
| 观测与诊断 | [Logback 日志脱敏支持](https://www.yuque.com/suiyuerufeng-akjad/wind/yot7d1065gzc60kh) | Middleware | 正文与两块代码已对账，校正显式规则、容器与各层失败输出；见 5-Q |
| 观测与诊断 | [Logback日志写入 Kafka](https://www.yuque.com/suiyuerufeng-akjad/wind/gsmux788atxgbghc) | Middleware | 正文、五块配置及九个参考入口已对账，补字段、路由和队列边界，保留 JVM 启动参数；见 5-Q |
| 接口与安全 | [操作（审计）日志记录支持](https://www.yuque.com/suiyuerufeng-akjad/wind/hlgnav5g047zfccb) | Middleware | 已并入 `guides/web-server.md` 的审计流程、表达式与持久化职责；见 2-D 记录 |
| 构建与测试 | [Jacoco 测试覆盖率采集](https://www.yuque.com/suiyuerufeng-akjad/wind/fs5w4ahlinrw17gm) | Middleware | 两段完整 XML 已承接到 `development/testing.md`，补 agent 参数、采集／合并／报告与排查；见 5-H 记录 |
| 构建与测试 | [H2 Mysql 数据库模式自定义函数](https://www.yuque.com/suiyuerufeng-akjad/wind/ul1xwnvczi1oernw) | Middleware | 两段代码和一张接入图已承接到测试指南，补函数注册、SQL 结果、扩展和初始化范围；见 5-H 记录 |
| 接口与安全 | [SpringBoot 国际化支持](https://www.yuque.com/suiyuerufeng-akjad/wind/vzoygfi6ehphzhvh) | Middleware | 全文、12 个代码／配置块、配置表与目录图已对账；现有 `guides/i18n.md` 承接，补模板缓存、缺失回退与字段处理边界；见 5-M 记录 |
| 接口与查询 | [Spring HTTP Interface Client 使用](https://www.yuque.com/suiyuerufeng-akjad/wind/ph4eoqcmpa73zbcq) | Middleware | `guides/http-clients.md`；首批已迁移并验收，见文末记录 |
| 接口与查询 | [数据查询支持](https://www.yuque.com/suiyuerufeng-akjad/wind/suxgsog84hzlt1m9) | Middleware／Integration | 已并入 `guides/pagination-and-cursors.md`；持久层接法补入 Integration `guides/mybatis-flex.md`，见 2-B 记录 |
| 接口与查询 | [游标查询处理大表分页查询](https://www.yuque.com/suiyuerufeng-akjad/wind/wp1gkztr78le04sw) | Middleware／Integration | 已并入同一分页指南，包含前后翻页、排序与结束判断；见 2-B 记录 |
| 异步与任务 | [并发与限流任务装饰器使用](https://www.yuque.com/suiyuerufeng-akjad/wind/oa03yskghzk6mc7r) | Middleware | 已并入 `guides/async-tasks.md` 的线程池、并发与速率控制；见 3-A 记录 |
| 接口与查询 | [业务幂等通用工具](https://www.yuque.com/suiyuerufeng-akjad/wind/gm6ogkwsv8429t5o) | Middleware | 已并入 `guides/web-server.md` 的通用调用、存储与 HTTP 回放章节；见 2-D 记录 |
| 异步与任务 | [自增序列号生成支持](https://www.yuque.com/suiyuerufeng-akjad/wind/ozehkbx049vmkxpo) | Middleware／Integration | 已并入 `guides/sequence-generation.md`，Redis 接法补充 Integration `guides/infrastructure.md`；见 3-C 记录 |
| 接口与查询 | [控制器方法参数注入支持](https://www.yuque.com/suiyuerufeng-akjad/wind/lrvdwhq9fpdy0nmh) | Middleware | 已并入 `guides/web-server.md` 的可信上下文、参数注入与执行顺序；见 2-D 记录 |
| 跨项目组件 | [Excel 处理支持](https://www.yuque.com/suiyuerufeng-akjad/wind/bybcrpnoq5g9tq9t) | Integration | 已并入 Integration `guides/excel.md`，统一入口已连接；见 3-D 记录 |
| 跨项目组件 | [即时通讯(IM) 支持](https://www.yuque.com/suiyuerufeng-akjad/wind/uvy1wi99vbi4nqy2) | Integration | 已并入 Integration `guides/instant-messaging.md`；模型、连接与事件接线及宿主职责见 3-E 记录 |
| 观测与诊断 | [请求链路 、日志Trace](https://www.yuque.com/suiyuerufeng-akjad/wind/cwozn40mr41f4ea7) | Middleware | 正文、三块代码及参数表已对账；补跨线程／分派和仅传 traceId 的边界；见 5-Q |
| 观测与诊断 | [SpringBoot端点暴露、监控](https://www.yuque.com/suiyuerufeng-akjad/wind/tuy0lhfmgmxl0ace) | Middleware | 已并入 `operations/observability.md`，与服务端端点接线互引；见 4-A 记录 |
| 观测与诊断 | [挂载 Arthas 排查问题](https://www.yuque.com/suiyuerufeng-akjad/wind/kift6fmdh9fhzar8) | Middleware | 已并入 `operations/troubleshooting.md`，保留附加前提与诊断路径；见 4-A 记录 |
| 镜像与部署 | [Graalvm 镜像构建 Dockerfile](https://www.yuque.com/suiyuerufeng-akjad/wind/gx44t1ybl7uig1lp) | Middleware | 已并入 `operations/java-base-images.md`，保留 Ubuntu 构建路线与历史 Java 21 差异；见 4-C 记录 |
| 镜像与部署 | [OpenJdk 构建 Dockerfile](https://www.yuque.com/suiyuerufeng-akjad/wind/xv9oubpxqknhrr1w) | Middleware | 已并入 `operations/java-base-images.md`，补齐 Temurin 公共运行层及 JDK 25 输入条件；见 4-C 记录 |
| 镜像与部署 | [使用云效构建 Java 镜像](https://www.yuque.com/suiyuerufeng-akjad/wind/rr8r1tm99x8h15y0) | Middleware | 已并入 `operations/aliyun-devops.md`，承接基础镜像流水线的输入、路线选择与镜像输出；见 4-D 记录 |
| 镜像与部署 | [容器应用安全相关](https://www.yuque.com/suiyuerufeng-akjad/wind/sqm1cvlz36iaoylq) | Middleware | 已并入 `operations/java-base-images.md`，区分工具裁剪、实际出口控制与阿里云适用条件；见 4-C 记录 |
| 镜像与部署 | [SpringBoot 项目镜像打包](https://www.yuque.com/suiyuerufeng-akjad/wind/gws9ob2crzlk5tw3) | Middleware | 已并入 `operations/container-images.md`，区分当前构建与历史 JVM／镜像用法；见 4-B 记录 |
| 镜像与部署 | [滚动更新、优雅停机](https://www.yuque.com/suiyuerufeng-akjad/wind/pyai8zd7ycibgldh) | Middleware | 已并入 `operations/kubernetes.md`，串联探针、摘流、关闭与发布验证；见 4-B 记录 |
| 镜像与部署 | [通过云效部署应用到 K8s](https://www.yuque.com/suiyuerufeng-akjad/wind/iohfighh8z37pza3) | Middleware | 已并入 `operations/aliyun-devops.md`；通用 JVM 内容补入 `operations/container-images.md`，见 4-D 记录 |
| 镜像与部署 | [应用启动时 JIT 预热](https://www.yuque.com/suiyuerufeng-akjad/wind/mg6du3o45igngi7v) | Middleware | 已并入 `operations/startup-warmup.md`；完整承接两段探针配置，区分启动宽限、就绪与实际预热，见 4-E 记录 |
| 前端工程 | [平滑部署](https://www.yuque.com/suiyuerufeng-akjad/wind/eikxnugxphc3646a) | Middleware（工程实践） | 可见正文、配置、脚本和目录图已并入 `frontend/deployment.md`；OSS Secret 加密块未读，2026-12-10 用户确认保留待核、不影响其余交付；见 5-F 记录 |
| 前端工程 | [云效发布部署流水线](https://www.yuque.com/suiyuerufeng-akjad/wind/grxglqie07hp07zl) | Middleware（工程实践） | 已并入 `frontend/deployment.md`，保留容器／资源发布职责、参数及备注要求；见 5-F 记录 |
| 前端工程 | [多 UI (皮肤)开发模式](https://www.yuque.com/suiyuerufeng-akjad/wind/kd8g9pl4y750euc4) | Middleware（工程实践） | 已并入 `frontend/theming.md`，按构建选择、运行时品牌、主题版本及页面定制组织；见 5-E 记录 |
| 前端工程 | [Service Worker](https://www.yuque.com/suiyuerufeng-akjad/wind/wc3wdivc2besrvhf) | Middleware（工程实践） | 正文与两组代码已读取，承接到 `frontend/service-worker.md`；见 5-F 记录 |
| 规范与协作 | [Java 统一开发规范](https://www.yuque.com/suiyuerufeng-akjad/wind/ige4fpkymhaw5o4h) | Middleware | 已并入 `development/conventions.md`；保留明确规范、IDE 设置与上游阅读范围，见 5-A 记录 |
| 规范与协作 | [项目开发规范](https://www.yuque.com/suiyuerufeng-akjad/wind/pk6lctpf38x823iv) | Middleware | 已并入 `development/conventions.md` 与 `development/testing.md`，区分当前实现和旧样例；见 5-A 记录 |
| 规范与协作 | [查询字段命名规范 v1.0（推荐标准）](https://www.yuque.com/suiyuerufeng-akjad/wind/ggbylk3r2kgtc1ol) | Middleware | 已并入 `development/conventions.md` 查询字段章节，明确命名与条件装配的区别；见 5-B 记录 |
| 规范与协作 | [内网 API 命名及安全规范](https://www.yuque.com/suiyuerufeng-akjad/wind/lynoufptdg3ml6bs) | Middleware（通用规范） | 已并入 `development/internal-apis.md`，通用分级与责任留本项目，组件接线链接所属项目；见 5-B 记录 |
| 规范与协作 | [服务层划分与命名规范](https://www.yuque.com/suiyuerufeng-akjad/wind/dmvqtwk48qcmtg1c) | Middleware | 已并入 `development/service-design.md`，区分完整分层方案与现有简单服务结构；见 5-B 记录 |
| 规范与协作 | [服务层查询方法命名规范](https://www.yuque.com/suiyuerufeng-akjad/wind/dnu8ggfuslaego84) | Middleware | 本轮完整读取，已并入 `development/conventions.md` 查询契约章节；见 5-A 记录 |
| 规范与协作 | [日志打印规范](https://www.yuque.com/suiyuerufeng-akjad/wind/zfxdtuea1doh3nxx) | Middleware | 已并入 `development/logging.md`，与日志组件接入分开；见 5-C 记录 |
| 规范与协作 | [前端开发规范](https://www.yuque.com/suiyuerufeng-akjad/wind/gqxigd2aanwlg7sk) | Middleware（工程实践） | 已并入 `frontend/conventions.md`，保留强制／建议分级与适用条件；见 5-E 记录 |
| 规范与协作 | [Git 开发协作流程简述](https://www.yuque.com/suiyuerufeng-akjad/wind/lzlu3zy821p1amvr) | Middleware | 已并入 `development/git-workflow.md`，完整承接分支流程与发布责任；见 5-C 记录 |
| 规范与协作 | [Git 日志压缩清理脚本](https://www.yuque.com/suiyuerufeng-akjad/wind/wtqz7vau2q7f95vh) | Middleware（工程维护） | 正文、安装命令与 39 行脚本已承接；2026-12-10 确认原失败提示仅为 GitHub 书签预览，无缺失正文，关闭该待核项；见 5-D 记录 |
| 前端工程 | [react-awesome-query-builder 集成说明](https://www.yuque.com/suiyuerufeng-akjad/wind/llqrdbaaemhrbnq7) | 忽略 | 2026-12-03 用户明确排除；已删除迁入正文和公开导航，不再迁移或补写 |
| 升级与故障 | [从 Java21 升级到 25](https://www.yuque.com/suiyuerufeng-akjad/wind/vh8ehz7rtopv9fig) | 忽略 | 2026-12-03 用户排除升级教程，不再同步；未创建正文 |
| 升级与故障 | [Springboot 3.5.x 升级到 4.x](https://www.yuque.com/suiyuerufeng-akjad/wind/qq0qvki5w2oz4lb9) | 忽略 | 2026-12-03 用户排除升级教程，不再同步；未创建正文 |
| 升级与故障 | [从 Java8 升级到 Java21](https://www.yuque.com/suiyuerufeng-akjad/wind/ib8uk5q1i4twyc7p) | 忽略 | 2026-12-03 用户排除升级教程，不再同步；未创建正文 |
| 升级与故障 | [SpringApplicationUtils 使用踩坑记录](https://www.yuque.com/suiyuerufeng-akjad/wind/sndou2fqzmxw0g4i) | 忽略 | 2026-12-10 用户明确排除历史 Bug 修复记录；未迁入公开正文，不再整理或取证 |

## 尚待核清

- 2026-12-10 按逐篇账本核对：64 个来源，5 篇明确忽略；纳入范围的 59 篇中，58 篇已有承接记录，1 篇《平滑部署》仍含未读的 OSS Secret 加密块。用户已确认该块保留待核、不阻塞其余文档交付；以后取得允许使用的脱敏内容时再补充。Git 书签预览待核项已关闭。此统计复用各批验收记录，不代表本轮重新验收全库。
- 前端文章对应的实际工程、依赖与版本，以及旧 Java 21 镜像和当前 JDK 25 的承接方式；这些工程实践的正文归本项目。
- Trace、日志和脱敏已按 2026-12-09 当前源码完成来源对账（5-Q）；相关 Maven 构件的远程发布和消费者运行状态不在本轮验证范围。

## 分批进度

2026-11-28 已确认模块专属内容按原项目分工执行，规范、最佳实践和通用工程经验统一归本项目，无法判断的分类向用户确认。目录方案经过独立审阅。状态如下：

| 批次 | 已完成内容 | 证据与边界 |
| --- | --- | --- |
| 0：修复基线 | MFA 目标方法及接口注解解析；微信可选金额与内外流水号；支付宝退款编号、单次金额及未知状态；Nacos 初始连接参数与日志提示 | 14 项 MFA 代理回归、37 项支付回归通过并独立复核；变更已写回工作区，未提交；未验证真实通道和部署 |
| 1：目录对账 | 59 篇标题、链接和初步去向；八组导航主题；逐轮执行与验收方式 | 已逐条核对目录清单；与首页 64 篇统计的差额仍待核清 |
| 2-A：HTTP 客户端 | 完整阅读原文及延迟代码；新增“调用下游 HTTP 服务”，接入首页、模块参考和来源表 | 4 个 Java 文件及调用片段提取编译；本地模拟 HTTP 验证查询参数、分页 DTO、Trace、业务/HTTP 错误、空正文与 I/O 异常；技术与读者视角独立复核通过 |
| 2-B：数据查询与游标 | 完整阅读两篇原文及折叠代码；合并为“分页查询与游标翻页”，补充 Integration 的 Mapper 执行章节并连接导航 | 两份完整 Java 示例提取编译并验证输出、分页 JSON 类型、查询条件变化；以当前源码与 H2 验证执行方向、前翻恢复和满末页；技术与读者视角独立复核通过 |
| 2-C：请求签名 | 完整阅读三篇原文、图解、表格与延迟代码；合并为“对 HTTP 请求加签与验签”，连接首页、客户端、服务端和项目分工入口 | 三份完整 Java 类及调用片段提取编译；文档配置的真实拦截器到过滤器验证正确 JSON 和篡改拒绝；独立核验三种算法、过期重签及编码/异常/重放路径，技术与读者审阅通过 |
| 2-D：参数、审计与幂等 | 三篇说明完整读入并补充现有服务端指南；首页和模块参考直达对应章节；开发者 Wiki 去除语雀引用 | 三个完整 Java 类和直接参数方法从文档提取编译；真实 Spring 代理验证可信值覆盖、审计与返回捕获；顺序幂等示例验证两种调用及完成但结果为空；独立技术和读者审阅通过；未验证生产存储或真实部署 |
| 3-A：异步任务 | 两篇原文完整读取，新增“异步任务与执行限制”，同步首页、模块参考和 Nacos 说明 | 四个 Java 代码块从文档提取编译，主例实际提交并等待五个任务；独立探针验证许可释放、令牌行为、组合与 Future 拒绝路径；DTP 仅验证描述符发现，未验证完整运行 |
| 3-B：消息与分片任务 | 两篇来源的九个代码块、两张图及命名/参数信息完整承接为 RocketMQ 和定时任务指南；同步导航、模块与 Nacos | 六个 Java 类提取编译；发送/消费接线、流控规则、注册配置、参数和分片回调本地验证；独立技术与读者验收通过；真实服务与多实例未验证 |
| 3-C：业务序号 | 完整承接 JDBC 来源的表字段与取号流程，补充公共生成器/时间计数模型，并完善 Integration 的 Redis 章节 | 四个完整 Java 示例提取编译；H2 验证实际 DDL、装配与事务边界；25 项 Redisson 替身测试通过；独立技术与读者审阅通过；真实数据库/Redis 未验证 |
| 3-D：Excel | 原文九个代码块完整承接到 Integration Excel 指南，补充当前动态列/CSV/多 Sheet 及资源责任，更新双方入口 | 七个 Java 块提取编译；真实 XLSX 往返、MockMvc 导入导出与失败行文件、两 Sheet 布局回读；独立技术和读者审阅通过；IM 未成文 |
| 3-E：IM | 完整承接四组代码、五张表及三幅关系/时序/状态图，新增 Integration 即时会话指南并更新双方导航 | Java 提取编译、JS 语法检查、真实 JSON 解析与事件入口、显式 Spring Bean 图验证；技术与读者审阅通过；真实服务与投递未验证 |
| 4-A：监控与诊断 | 两篇来源的八个代码块完整读取，新增 Actuator 与 Arthas 指南；补 Wiki 运行入口及目录说明 | Boot 4.1 精确配置绑定、真实 MockMvc 端点与日志级别恢复验证通过；Arthas 依据官方手册及 Shell 静态语法核验，未安装或附加 JVM；独立技术与读者审阅通过 |
| 4-B：镜像与滚动发布 | 两篇来源的 24 个代码块完整读取，新增应用镜像和 Kubernetes 指南；补首页、贡献说明和监控互链 | XML、Shell、Lua 与 YAML 静态检查通过，JDK 25 参数接受／拒绝结果已验证；独立技术与读者审阅通过；未构建镜像或操作集群 |
| 4-C：基础镜像与运行约束 | 三篇来源完整读取，两份长 Dockerfile 与两条容器约束合入基础镜像指南；与应用打包正文分工并更新导航 | 新页六个代码块提取核对，Shell／Docker RUN 语法及入口 JSON 检查通过；源码与读者独立审阅通过；未构建镜像或验证网络规则 |
| 4-D：云效构建与部署 | 两篇来源的四个代码块、三张配置截图和三张表完整承接；新增云效指南，通用内存参数回归应用镜像页 | 源码与读者独立审阅通过，新增 Shell 静态检查及六次有界 JVM 参数观察完成；公开两页脱敏检查通过；未执行流水线或部署 |
| 4-E：启动阶段与预热 | 完整承接两段历史存活探针配置，结合现有启动流程说明准备工作的位置、失败责任及收益核验 | 两块 YAML 与来源一致并通过解析；Boot 4.1 与 Wind 源码时序核对、独立读者及脱敏审阅通过；没有实际预热或性能结论 |
| 5-A：Java／项目规范与测试 | 三篇正文、29 个代码块及 10 张截图的信息合入开发规范和测试指南；补识别四篇子目录文档 | 六个 Java 块在编译夹具中通过 JDK 25 编译及 MapStruct 生成，测试命令只检查语法；独立来源、读者与脱敏审阅通过；未运行应用、测试或 IDE 插件 |
| 5-B：查询字段、服务层与内网 API | 三篇正文、表格和延迟示例完整读取，补开发规范并新增服务职责与内网 API 指南 | 新 Query DTO 提取编译、16 后缀覆盖和旧示例保留检查通过；源码、独立读者及安全边界审阅通过；未执行查询或真实安全请求 |
| 5-C：日志与 Git 协作 | 两篇正文、两组日志示例和一张分支流程图完整承接；新增两篇规范并纠正旧日志指南的 Trace 接入描述 | 两个日志代码块提取编译，图的 13 条有向关系核对完成；源码与独立读者审阅、脱敏和链接检查通过；未执行 Git 写入或日志服务验证 |
| 5-D：Git 仓库维护 | 新增历史清理指南，完整保留可见安装命令与旧脚本，解释路径匹配、备份、失败及恢复条件 | 原脚本逐字比对、静态语法、技术与独立读者审阅、脱敏及导航检查通过；原页一处不可读取嵌入仍待核，未执行清理或改写 |
| 5-E：前端规范与多 UI | 两篇来源合入前端规范和主题／页面定制指南，统一构建与浏览器配置，保留旧完整配置说明 | 7 个 TS／TSX 示例提取编译，8 个纯配置场景通过；源码语义和独立读者审阅完成；未运行真实 Umi 构建或浏览器应用 |
| 5-F：前端发布与浏览器缓存 | 三篇来源的可见内容合入发布指南与 Service Worker 指南，保留模板参数、资源目录、流水线和缓存策略 | 技术与独立读者审阅通过，Shell／JS 静态检查及四组纯夹具验证通过；加密 Secret 未读取，未运行真实发布、Nginx 或浏览器缓存 |
| 5-G：查询构建器（已取消） | 用户明确忽略该篇，已删除迁入正文和公开导航 | 已从迁移范围排除，不再作为已交付页面或待补项 |
| 5-H：覆盖率与 H2 函数 | 两篇原文完整承接至现有测试指南，补覆盖率流程、注册与扩展方式 | 三组隔离 Maven 采集条件、真实 H2 及文档代码验证通过；技术与读者审阅完成；未改 POM／实现，未运行全仓或 MySQL |
| 5-I：Sentinel 规则与观测 | 完整承接九个块，补资源概念、存储轮询、规则生命周期和实际指标名称，连接既有接线页 | 五个真实数据源场景、文档配置类编译及实际指标对象验证通过；未连接 Nacos／数据库、运行 HTTP／MQ 或修改实现 |
| 5-J：HikariCP 连接池 | 将“数据库相关”原文六项配置合入现有 MySQL 共享配置说明，并补本地配置入口与参数因果 | 当前库绑定与默认值核对、读者审阅及导航检查；不新建数据库架构页，不验证数据库连接或负载 |
| 5-K：独立本地启动说明 | 按用户补充要求新增本地启动指南，借鉴企业参考的可见流程并以当前代码核对，连接入门导航 | Middleware 与跨项目技术回读、独立读者／隐私审阅；命令仅静态校验，未启动业务应用或连接外部资源 |
| 5-L：三仓综合审查与修订 | 全文审查 68 篇公开文档，按事实、操作路径、检索与文风修正十项问题 | 16 篇正文定向修订、独立复核及链接检查完成；历史内容保留，未运行真实应用或外部资源 |
| 5-M：国际化来源对账 | 完整读取来源，对照本地／远程消息、异常与响应字段翻译；在原页和 FAQ 修正必要边界 | 当前 Wind 与本机框架源码核对、技术与读者独立回读完成；代码示例未变，未运行应用或 Nacos |
| 5-N：OSS／KMS 来源对账 | 两篇来源完整读取，补公共概念、对象操作、密钥／凭据与扩展职责，更新 Integration 五篇既有指南 | 独立复核、应用指纹与定向链接检查通过；保留原代码块及多身份示例，未访问云资源或修改实现 |
| 5-O：验证码／MFA 来源对账 | 完整读取 MFA 原文及流程图，结合当前验证码与 MFA 实现更新 Security 指南和模块参考 | 独立验收、原示例保全与落地指纹通过；未发送验证码、扫码绑定、运行服务或修改实现 |
| 5-P：MyBatis-Flex／数据隔离来源对账 | 全文及表格、代码逐项核去向，更新查询、隔离和诊断三篇现有指南 | 原示例保留，新增查询片段编译与独立验收通过；未运行数据库或业务权限流程 |
| 5-Q：Trace／日志与脱敏来源对账 | 六篇正文、代码、表格与三张图逐项核去向；新增通用脱敏指南并修订追踪、日志及相关入口 | 独立审阅、示例编译凭据与链接检查通过；未运行应用、发送 Kafka 或修改实现 |
| 5-R：入门／能力入口与配置中心来源对账 | 四篇来源完整核去向；补事务后事件、Redis 客户端与 DTP 告警配置，维护已有入口 | 入口与契约独立验收、代码块保全及 XML／YAML／链接检查通过；未运行模板、服务或外部资源 |

HTTP 首批保留原文声明式接口和客户端组配置的主线，以当前 API 模块处理分页泛型，去掉原例中返回 null 的签名提供者和私有项目包名；可选签名、日志的前提另行说明。未进行真实下游、TLS、完整应用扫描或可选组件组合验证。

2-B 保留原文推荐的业务条件与分页选项分离，补齐页码和游标默认值、前翻方向、摘要范围和总数语义；不沿用“千万条以下适用页码”及“游标总能保证一致结果”的泛化表述。两种分页方式都需应用提供实际查询与可信访问范围，复合游标的通用原理不写成 Wind 当前内置能力。

本批发现并复现的实现限制：`CursorPagination.withQuery(total, emptyRecords, query)` 丢弃已知 total、页大小和 queryType；Integration 的游标 `COUNT_TOTAL` 及查到空页的 `QUERY_BOTH` 因此丢失统计结果。两份指南已说明当前行为与可用计数方式，源码未修改。真实数据库索引、并发读取和 HTTP 往返不在本批验证结论内。

2-C 纠正了原文混用的 Access-Key／Access-Id、旧业务头名、MD5 Base64／十六进制以及 RSA 段落误写 HMAC 的问题。保留签名提取、算法计算、请求头传递、服务器重建与诊断主线；服务器时间接口为应用示例，不写成 Wind 自动提供的能力。

本批复现并披露的实现问题：查询整串解码再分项存在参数边界歧义，客户端与服务端的解码层次也不一致；编码加号和编码路径可导致未篡改请求失败，不同查询结构也可能通过同一签名。另核实 nonce 没有去重、部分正文类型不参与签名、缺失或错误签名格式未统一转为 400，验签失败日志可能包含正文及查询内容。文档主例限定普通路径、无查询串的 JSON POST。以上问题未修改源码，双端小样例通过不等于任意输入或生产部署已验收。

2-D 将“控制器方法参数注入支持”“操作（审计）日志记录支持”“业务幂等通用工具”合并进现有服务端指南。三篇正文、延迟代码、注入示例截图与幂等流程图已完整读取。可信主体 → 参数注入 → 控制器 → 审计 → 结果捕获以同一个预览接口串联；通用幂等包含完整的存储实现、初始化、有返回值与 void 调用、方法引用和重复执行结果。Tenant 注解默认覆盖、记录器 write 方法及审计结果变量按当前源码修正，不沿用旧示例的不一致。

### 2026-11-28 回顾与独立使用检查

按用户要求移除三项目公开 Wiki 中的语雀来源表和页尾引用。既有 HTTP、分页、签名正文已有操作步骤；本次补回签名时间校准的偏差计算、缓存用途和网络误差限制，保留旧请求头的升级提示。Nacos 的 KMS 外链改为 Integration 的完整接入指南，并明确初始化凭据的先后关系。旧 Nacos groupId 的升级信息继续保留在 Integration 首页。

此次回顾时，“SpringBoot 项目镜像打包”尚未完成迁移：当时只承接仓库部署模板及 JDK 兼容提示，正文中的 19 个代码块尚未逐个展开核对。该缺口已在 2026-12-01 的 4-B 批次关闭，完整承接 repackage、编码、JVM 内存与旧 CMS 参数、分层镜像、启动脚本、构建与运行、Arthas、Java 8 Alpine/TLS 等信息，并区分历史与当前用法；完成依据不是删除公开外链。

本批技术核验另发现：上下文注入失败发生在审计捕获范围之外；审计存储失败可能在业务已经执行后重试记录并向调用方抛错；幂等检查、执行与保存没有原子占用；HTTP 幂等只保存捕获对象，不保留原状态和响应头，未捕获结果时可能把首轮 HTTP 400 重放为 HTTP 200 成功响应。临时 Spring 代理、并发及过滤器探针已复现，文档说明限制，源码未修改。

后续继续第 3 轮异步与跨项目能力，并在第 4 轮补齐部署与诊断。59/64 目录差额继续独立核查，全库迁移仍未完成。

本轮收尾检查覆盖三个项目的 42 个开发者页面：语雀引用为 0，548 个本地链接及锚点、16 个跨项目链接目标、25 个 XML 与 6 个 JSON 代码块检查通过。跨项目链接按本地仓库文件核对，不代表已发布到 GitHub。三个项目的文档差异空白检查通过；本轮未提交或推送。

### 2026-11-30：3-A 异步任务与执行限制

本批合并“并发与限流任务装饰器使用”和“Dynamic Thread Pool 集成”。两篇正文、配置表、五组代码及并发/速率组合流程图已完整读取；源图的失败分支误连执行步骤、旧类型名及“漏桶严格匀速”的描述按当前实现纠正。开发者正文仍不引用语雀。

主笔负责 `guides/async-tasks.md`，技术核对者负责当前源码和本地行为探针，读者审阅者检查接入前提、因果、信息保留和导航；最终由主代理更新首页、模块参考、Nacos 承接段及本台账。并行的 Trace、日志和脱敏改造不在本批写入范围。

技术探针已确认并发许可在任务异常后归还、速率拒绝默认只告警并跳过任务、组合时先占并发许可再等令牌、默认速率等待为 500 ms、`leaky` 初始满桶且按周期补充，以及同名不同规则的令牌桶相互独立。另复现 Spring `setTaskDecorator` 包装 `submit` 内部 FutureTask 时，拒绝可使 Future 一直未完成；示例采用先装饰业务 Runnable 再交给 JDK ExecutorService.submit，使拒绝进入 Future 的失败结果。源码未修改。

Dynamic TP 仅核验当前 Wind 配置发现：使用本地真实 DTP 1.2.2-x 与 Nacos 构件可生成 Tomcat、common、executor 三份 DYNAMIC_TP 描述符。上游运行环境说明列 JDK 8—21、Spring 4/5/6 和 Boot 2/3；未证明本分支 JDK 25／Boot 4.1 下的线程池注册、配置中心连接及动态刷新。正文将配置读取和实际运行分别说明，不把 classpath 探测成功当作集成通过。

原始阅读记录及示例验证保存在临时目录 `/private/tmp/wind-async-guide/`，独立源码探针与 12 文件哈希在 `/private/tmp/wind-async-review/`。文档四个 Java 代码块已提取编译，主例执行五个任务并取得结果。独立技术与读者审阅覆盖示例、源码边界和逐项信息承接；标题、429 错误码及限流器生命周期措辞在审阅后修正。

本批最终检查：三项目 43 个开发者页面无语雀引用，559 个本地链接及锚点、26 个 XML 和 6 个 JSON 代码块检查通过，12 个相关源码文件未发生漂移。文档空白检查通过。下一批继续 RocketMQ 与 ElasticJob 的消息及后台任务说明；全库迁移和目录差额仍未关闭。本批未修改生产源码、未提交或推送。

### 2026-11-30：3-B 消息与分片定时任务

完整读取“RocketMq 集成”和“Elasticjob 集成”，包括九个代码块与两张接口/注册器截图；公开 Wiki 正文不引用语雀。两位主笔分别整理消息和作业，独立审阅者核对源码、原始阅读记录及接入步骤，主代理负责整体回读、导航和配置文档承接。

RocketMQ 指南保留命名规范、调试组后缀与消息 Tag 的区别、命名空间和手动环境后缀、明确消费重试次数、发送状态检查，以及 SENTINEL 分组下的规则示例。补齐当前 `spring.rocketmq` 配置与上游注解旧前缀之间的映射、监听器 Bean、消费生命周期和流控数据源。发送、消息投递与业务完成分别说明。

ElasticJob 指南保留六个注册中心属性并纠正 `maxs-sleep` 拼写，以显式注册中心、注册器和作业 Bean 承接旧 starter 方式。旧上下文类型改为当前访问器，保留参数字符串、JSON DTO/Map/数组、分片映射及默认值说明。Simple/Dataflow、注册器默认配置、线程策略、misfire/failover 与业务幂等按当前实现梳理，不把调度清理当作业务成功。

本批确认的实现限制没有修改源码：RocketMQ 消费容器读取消息 traceId 却没有绑定该值；ElasticJob 注册器创建 Trace 包装仅用于取配置，传给 bootstrap 的仍是原作业；Wind SINGLE 执行器拒绝只记日志，丢弃分片可能使上游等待无法完成。指南在对应使用处说明，相关业务修复另行安排。

本地证据包括：RocketMQ 实际 Spring 生命周期与监听器调用、前缀绑定、业务失败和 Sentinel 阻断返回重新消费（网络消费者以替身隔离）；ElasticJob 注册器构造参数与默认配置、真实 Dataflow 执行器单批行为、JSON 参数访问及手工三分片回调（外部 bootstrap 构造隔离）。这些验证未连接 NameServer、Broker 或 ZooKeeper，不证明真实投递、集群重试、调度分片、故障接管或业务恢复通过。

来源对账在 `/private/tmp/wind-message-job-migration/source-notes.md`，两份指南示例和验证在 `/private/tmp/wind-rocketmq-guide/`、`/private/tmp/wind-scheduled-guide/`，独立消息探针在 `/private/tmp/wind-rocketmq-review/`。六个 Java 示例与文档逐字核对，提取编译通过。独立技术与读者审阅通过，无遗留文档必改项。

本批收尾覆盖三项目 45 个开发者页面：语雀引用为 0，580 个本地链接及锚点、28 个 XML 和 7 个 JSON 代码块检查通过；新文档空白与来源承接检查通过。未修改生产源码、未提交或推送。下一批继续序号生成及其存储实现，仍按所属项目维护专属内容；全库迁移和目录差额继续跟进。

### 2026-11-30：3-C 业务序号与存储

完整读取“自增序列号生成支持”的建表语句和旧 JDBC 实现两组代码。新指南保留原表字段、name 唯一索引、仓库构造与四 SQL 的扩展方式，去掉接入示例中的 DROP，不沿用旧 `version = version` 谓词。当前实现以 seq_value 做条件更新，默认 name 独立于 groupName，失败直接抛错；事务传播和 Integer 容量在使用处说明。

当前源码补充了内存数字、日期格式、时间工厂与随机序号的选择边界：默认时间计数键不含真实日期，跨周期不会自动归零；静态计数器替换影响已有生成器；日期前缀和底层计数键可能分别取时。Redis 专属正文仍在 Integration，补齐 Spring 初始化顺序、共享键及系统时区、512 计数间隔的异步条件过期、已有 TTL 不延长、重启与恢复条件。

文档验证覆盖三个 Middleware Java 类、完整 DDL 和一个 Redis 配置类。当前 sequence-core/jdbc 八份源码预先快照编译，H2 验证同名跨组共享、外事务回滚后复用编号、并发条件更新失败和 Integer 上限；实际文档 DDL 与 Spring 装配取号通过。Redis 实现和既有测试按当前源码重编，25 项通过，示例 Bean 接线与两次取号验证通过，均使用 Redisson 替身。未验证真实 MySQL 的隔离/负载、Redis 持久化或跨节点恢复。

独立技术与读者验收已完成。Integration 补丁仅改 `docs/guides/infrastructure.md` 序号段，经文件前后哈希检查及工作区权限批准应用，其他已有修改保留。示例和日志位于 `/private/tmp/wind-sequence-guide/`、`/private/tmp/wind-sequence-review/` 与 `/private/tmp/wind-sequence-migration/integration/`。

收尾检查覆盖三项目 46 个开发者页面：语雀引用为 0，589 个本地链接及锚点、19 个跨项目链接目标、30 个 XML 和 7 个 JSON 代码块检查通过，文档差异空白检查通过。未改生产源码、未提交或推送。下一批继续 Excel、IM 等跨项目共享能力，全文仍归所属项目；全库迁移及目录差额尚未完成。

### 2026-11-30：3-D Excel 导入导出

本批完成 Excel，IM 仅作前置只读梳理，未生成正文。完整读取“Excel 处理支持”的正文与九个代码块（含折叠的任务元信息与分页接口），将依赖、双向行转换、任务信息、导入回调、分页导出、MVC 同步下载、Multipart 上传、失败行下载及异步结果发布归入 Integration `docs/guides/excel.md`。旧 Maven groupId、旧方法签名及先写响应体后设头的示例按当前实现修正；应用继续负责校验、事务、持久化与对象存储结果发布。

补充当前动态列、CSV 与多 Sheet 布局用法。说明表头按位置映射、默认成功转换 1000 条写一批、回调集合随后清空、分页导出 count 未参与、XLSX 与 CSV 输出流关闭行为不同。模板组件创建新工作簿布局并汇总 Sheet 数据，不冒充读取已有占位模板或全流程流式输出。

已复现并在对应使用位置说明：部分失败、取消或中断可能被基类最终 COMPLETED 覆盖；导入取消不停止 Reader，导出检查终止前仍可能取写一批；前批成功写入不会自动回滚。正文依据失败行、条数、异常及业务结果说明验收，未修改实现。

七个 Java 块（六个完整类/接口及一个动态列片段）从文档提取编译。生成 XLSX 后读回业务值；真实 MockMvc 调用文档 Controller 验证下载、成功导入、混合导入的一条成功记录及失败行 XLSX，业务服务仅为验证替身；两 Sheet 布局产物回读通过。独立探针覆盖读写、批次、任务状态、流关闭与模板转置。首次非 headless 本机 JVM 写出异常退出，无图形模式重跑通过；该环境差异不当作源码修复。

源码快照和探针在 `/private/tmp/wind-excel-review/`，来源记录、文档提取与端点验证在 `/private/tmp/wind-office-im-migration/`。技术与读者分别验收通过。经前后哈希检查和工作区权限批准，写入 Integration 的新指南、首页及模块参考，Middleware 增加统一入口。CSV 的模块归属修正为 wind-office-excel。

最终三项目 47 个开发者页面无语雀引用，600 个本地链接及锚点、31 个 XML 和 7 个 JSON 代码块检查通过；33 个相关源码哈希未漂移。未验证真实数据库事务、生产内存负载、对象存储发布及后台任务恢复。未改生产源码、未提交或推送。下一入口为 IM；全库迁移与目录差额仍待完成。

### 2026-11-30：3-E 即时消息会话

完整读取“即时通讯(IM) 支持”，包括四个接入代码块、五张组件/事件/SPI表、连接结构图、连接时序图及连接状态图。正文以连接身份、业务会话与成员、持久化与广播、ACK、撤回、离线和跨节点路由组织，旧 Manager/SPI 名称对应到当前类型；五个事件、前端依赖与代理、Socket.IO namespace/path 和重连重试语义均在指南内承接。

应用需提供真实会话、成员、消息仓库、撤回与认证能力。示例在监听注册入口核对已认证用户、连接会话、当前成员及 ACTIVE 状态，重建可信发送者和服务端时间，并明确原消息撤回资格和幂等仍由业务 SPI 保证。默认处理器信任 payload、保存先于广播且不等 Future，ACK 不等于终端收到或已读；底层默认自动 ACK 的影响用显式 MANUAL 模式区分。

最初的条件配置导入示例经实际 Spring 容器验证缺少 SocketIOServer/Runner：Factory 注册时机晚于条件判断。仅调整文档为显式连接工厂、会话注册器、服务器及 Runner 四 Bean，重新验证装配通过；提醒已有 com.wind 扫描的应用排除原条件配置，避免重复装配。生产配置未修改。

验证使用当前 51 个源码快照和 272 个类路径文件，隔离外部依赖复现消息身份、广播未完成即 ACK、会话查询失败、JWT String/Map/空值、撤回等组件行为。文档 Java 与提取文件一致；实际 Socket.IO JsonSupport 解析前端消息/撤回形态，经已注册入口进入真实处理器与存储替身；合法、伪造身份、挂起、服务端字段及出站 JSON 均有断言。显式 Spring Bean 图已验证，Runner 未启动；两个 JavaScript 代码块语法检查通过。

技术与读者分别验收通过。经目标哈希检查与工作区权限批准，写回 Integration 新指南、首页和模块参考，Middleware 增加统一入口。来源与示例验证位于 `/private/tmp/wind-im-migration/`，独立组件证据在 `/private/tmp/wind-im-review/`。未验证真实 Socket.IO/Redis/跨节点 HTTP、真实 Token 状态分区、持久化与前端完整往返。

本批收尾三项目 48 个开发者页面无语雀引用，605 个本地链接及锚点、32 个 XML 和 7 个 JSON 代码块检查通过，文档差异空白检查通过。未改生产源码、未提交或推送。下一批转入部署与诊断，从 Actuator 监控与 Arthas 排查整理；全库迁移和目录差额继续跟进。

### 2026-11-30：4-A 监控与运行时诊断

完整读取“SpringBoot端点暴露、监控”的六个代码块，以及“挂载 Arthas 排查问题”的两段 Shell，正文无额外图表。Actuator 指南保留管理端口、十类端点、健康检查和详情、构建资源路径与六字段、动态日志级别和 shutdown 功能；主例使用精确 HTTP 暴露及 read-only access，写操作单列并补恢复步骤。新旧 enabled/access 的兼容、互斥和授权层区别按本机 Boot 4.1 源码核对。

原 Git 插件坐标经当前 POM 核对仍为 pl.project13.maven:git-commit-id-plugin:4.9.10，不为迁移升级依赖。gitinfos 资源缺失会返回空属性，读取提交不代表版本正确。Prometheus 端点、Kubernetes 抓取注解与真正的采集目标分别说明；readiness/liveness、固定停机标记与实际关闭流程也分别说明。

Arthas 指南保留 /opt/arthas 常规入口和 Linux HotSpot PID1 历史处理方式，将后者限定为已查明普通附加失败且权限/命名空间符合的手动步骤。Shell 使用短路条件，避免标记创建失败后仍发送信号。增加按症状观察 dashboard/thread/jvm、核类来源、有限 watch/trace 与 reset/quit/stop 的操作路径，按官方当前 JDK25 支持声明和具体目标版本区分兼容性；未声称本次做过附加。

Actuator 已用真实 Boot 4.1 自动配置及当前重编的 JarGitInfosEndpoint 做无监听端口 MockMvc 验证：默认暴露、精确 access/exposure、健康组状态、metrics/Prometheus/gitinfos 响应、loggers GET/POST/恢复继承均通过。主配置从文档原样提取后绑定通过；未验证真实安全链、管理网络、Prometheus 抓取、shutdown 或 /tmp/8899。Arthas 无可用本地分发包，本批只核官方语义、目标配置和 Shell 语法，没有安装、附加用户 JVM 或执行信号。

两篇经过独立技术与读者审阅。证据在 `/private/tmp/wind-observability-migration/`、`/private/tmp/wind-troubleshooting-guide/`，来源记录在 `/private/tmp/wind-operations-migration/`。相关实现与构建/部署事实未漂移；contributing.md 仅因本批新增 operations 目录说明而变化。最终 50 个开发者页面无语雀引用，623 个本地链接及锚点、32 个 XML 和 7 个 JSON 代码块检查通过，文档差异空白检查通过。

本批未修改生产源码、未提交或推送。下一批继续镜像构建、启动参数与 Kubernetes 生命周期，将此前尚未完整迁入的部署内容合并梳理；全库迁移与目录差额仍待完成。

### 2026-12-01：4-B 应用镜像与滚动发布

完整读取“SpringBoot 项目镜像打包”的 19 个代码块和“滚动更新、优雅停机”的五个代码块。镜像指南按可执行 JAR、基础镜像与应用镜像、启动参数、资源预算和结果核对组织；保留原文八档内存参考、CMS 及其他 JVM 参数、Java 8 Alpine／TLS／加密提供方等历史信息，并标明适用条件。旧构建命令、finalName 位置和脚本文件名不一致之处按实际语义说明，没有照搬为当前可用方案。

当前 Middleware 使用 JDK 25，Archetype 的 Java 21 编译配置和相邻镜像仓库的 Java 21 基底不能直接当作已验证的 JDK 25 部署。指南要求应用先对齐工具链、显式配置 repackage，再使用已经验证的基础镜像；目录、UID、可写日志和诊断工具分别说明。独立审阅发现父 POM 默认跳过测试，打包命令已显式启用测试并禁止忽略失败，同时说明独立测试模块不在该模块选择范围内。

Kubernetes 指南保留两种滚动更新策略、启动／就绪／存活探针、服务转发、停机与请求验证。固定健康标记、现有 prestop 脚本和平台 TERM 的职责分开说明；45 秒是包含 preStop 的共同终止预算，Spring 的每阶段关闭超时不等于整个关闭流程上限。原 wrk 示例改为低并发起步并统计状态码和传输错误，不打印响应正文，不用单次压测承诺无损发布。

两位主笔分别承接镜像和 Kubernetes 内容，独立审阅者核对来源覆盖、源码契约与读者操作路径。镜像七个代码块从最终正文提取核对，XML 与 Shell 语法通过；本地 JDK 25 接受当前参数，拒绝旧 CMS 与 PrintGCDateStamps。Kubernetes 两个 YAML 片段及替换示例值后的两份仓库模板解析通过，选择器、端口和数值字段一致，Shell／Lua 语法通过。两组实现与参考文件快照分别为 16 份和 11 份，未发生漂移。

证据保存在 `/private/tmp/wind-container-images-migration/`、`/private/tmp/wind-kubernetes-guide/`，完整来源摘录在 `/private/tmp/wind-deployment-migration/source-notes.md`。这些检查不包含实际 repackage、Docker 拉取／构建／运行、Kubernetes API 校验、部署、停机或请求负载。最终三项目 52 个开发者页面无语雀引用，646 个本地链接及锚点、33 个 XML 和七个 JSON 代码块检查通过，新增正文与文档差异空白检查通过。

本批只修改文档，未提交或推送。GraalVM／OpenJDK 镜像、容器安全、云效构建与部署、JIT 预热的独立来源仍待逐篇迁移，不能因两篇指南已存在而标记完成。下一入口为基础镜像与容器运行约束，随后处理云效和预热；59／64 目录差额及全库迁移仍未关闭。

### 2026-12-01：4-C 基础镜像与容器运行约束

完整读取“Graalvm 镜像构建 Dockerfile”“OpenJdk 构建 Dockerfile”及“容器应用安全相关”。前两篇各一份长 Dockerfile 均读至末尾，第三篇为工具裁剪和公网控制两条说明，无额外图表。新增 `operations/java-base-images.md` 面向基础镜像维护者，按版本与架构、构建输入、两条路线、运行条件和交付核对组织；应用打包页继续面向应用开发者，只压缩基础层重叠段并互链。

两条构建路线共用工具、用户、目录、字体、locale 和时区配置，GraalVM 单列 Ubuntu JDK 层。保留原文 Java 21 版本、构建后缀、双架构映射、系统链接和 alternatives、多阶段复制、脚本及权限的含义；当前 JDK 25 示例要求使用方明确发行包、工具版本和校验值。原文采用 Ubuntu 是维护经验选择，没有转述为 Oracle Linux 不兼容；JVM 运行与 Native Image 编译也分别说明。

源码核对确认旧 `jdk.sh` 会覆盖 GraalVM 的 JAVA_HOME，构建 context 必须包含公共脚本，应用覆盖 ENTRYPOINT 后不会自动执行基础镜像的证书初始化。原三阶段示例只设 locale 环境变量，当前仓库 JDK 层已有 locale-gen，两者未混写。UID、GID、所有权、挂载及部署安全上下文分别说明；工具移除不承诺网络隔离，阿里云防火墙须覆盖实际公网资产且规则生效，应用与构建器／节点的出口职责分开。

文档主笔、源码核对者和独立读者审阅者分工完成。审阅修正两处可执行细节：root 拥有的 home／run 目录显式设为 0755，保证运行用户可进入；两次依赖构建用 `&&` 连接，防止前一步失败后误用旧候选镜像。新页六个代码块与提取文件一致，Shell 与 Docker RUN 语法、入口 JSON、本地链接及锚点检查通过；应用页原七个代码块逐字保留。只对修改的两个代码块补做语法检查。

证据位于 `/private/tmp/wind-base-images-migration/`：`source-notes.md` 记录完整来源信息，`source-facts.md` 和 `verification.log` 记录源码锚点、旧 profile 的受控变量覆盖观察及 COPY 输入路径，`doc-validation.json` 和 `final-scope-check.json` 记录最终文稿与范围。11 份实现、模板及仓库说明未漂移；应用文档的变化属于本批预期调整。最终三项目 53 个开发者页面无语雀引用，655 个本地链接及锚点、33 个 XML 和七个 JSON 代码块检查通过，新增正文及文档差异空白检查通过。

本批只修改文档，未提交或推送；未拉取、构建或运行 Docker 镜像，未安装发行包或工具，也未验证实际 CA 导入、跨架构运行、卷权限、网络规则或集群部署。下一入口为云效构建与部署，再处理 JIT 预热；全库迁移及 59／64 目录差额仍待完成。

### 2026-12-01：4-D 云效构建与部署

完整读取“使用云效构建 Java 镜像”和“通过云效部署应用到 K8s”。前者是基础镜像流水线，包含两张配置截图；后者包含完整 Deployment、三组 JVM 参数、一张部署变量截图及三张参数／场景表。截图中的操作和字段转为正文与表格，公开 Wiki 不依赖原图。用户追加脱敏要求后，本批公共示例统一使用无关联的应用名、命名空间和仓库域名，保留配置键与字段含义；不发布原始截图、实际业务标识、连接信息或凭据。

新增 `operations/aliyun-devops.md`，区分基础镜像交付与应用构建／发布。保留历史 `buildType`、`jdkVersion` 的名称和选择含义，说明旧 Java 21、BuildKit 和目录约定的适用范围。主例将打包、准备 context 和镜像构建放在同一任务，另说明跨任务的文件归档、变量传递和准确镜像输出；流水线变量、Docker ARG、模板变量与容器环境分别接线。现行 Flow contextPath 规则及有效官方文档已核对，未继续依赖失效帮助链接。

部署部分完整承接 namespace、资源请求与上限、启动参数、管理端口和探针。镜像推送、集群提交和 Pod 拉取分别说明身份与网络条件。旧 `appName` 与当前 `application` 选择器不能直接混换，已有 Deployment 的选择器变更不被写成普通模板替换；原两组探针的历史数值也保留用于识别旧配置。首页、贡献说明、Kubernetes 和应用镜像指南同步导航。

通用内存内容合入 `operations/container-images.md`：保留 Java 8 CMS、Java 21 固定堆和百分比堆三组原参数、八项参数含义及四类历史经验区间，纠正单位与无条件性能承诺。依据当前 JDK 说明区分初始堆与最小堆、显式堆参数优先、G1 自适应 IHOP、引用处理和字符串去重、预触页成本及元空间上限；百分比以 JVM 识别的限制为基准，不能拿 Kubernetes requests 代替，也不承诺 JVM 运行时自动随限制变化重算最大堆。

源码核对者在 macOS 上使用已安装 JDK 25 完成六次有界参数观察：以 `MaxRAM=512m` 模拟基准，固定堆覆盖及预触页使用小堆，其余收集器的去重开关也仅验证参数接受。未直接运行历史大堆与预触页组合；未验证 Linux cgroup、真实容器、GC 停顿、去重收益或容量。原 Java 8 CMS 拒绝结果复用 4-B 证据，未重复执行。

文档主笔、源码核对者与独立审阅者均完成本批职责。最终两页的 12 个代码块与提取内容一致，Shell 语法、本地链接及锚点、空白检查通过；脱敏定向检查无发现，两页均未嵌入原图。证据在 `/private/tmp/wind-aliyun-devops-migration/` 的 `source-notes.md`、`source-facts.md`、`jvm-facts.md`、`jvm/observations.json`、`doc-validation.json` 和 `redaction-check.json`。七份实现与构建／部署模板未漂移，三份旧文档的导航或正文变化属于本批调整。

最终三项目 54 个开发者页面无语雀引用，669 个本地链接及锚点、33 个 XML 和七个 JSON 代码块检查通过。本批只修改文档，未提交或推送；未运行 Maven 构建、云效流水线、Docker 推送、kubectl 或真实服务。下一入口为 JIT 预热；前端云效来源仍按前端工程批次处理，全库迁移及目录差额继续核对。

### 2026-12-01：4-E 启动阶段与预热

完整读取“应用启动时 JIT 预热”。阅读前预期含有实际预热用法，原文却只有两段六行 liveness 配置：首次检查延后 60 秒、周期 10 秒，以及连续失败阈值 5、周期 10 秒，均访问端口 8080 的 `/health`。因此本批按实际内容迁移，不把标题当作 Wind 已提供 JIT 预热能力的证据，也没有新增预热框架或虚构性能收益。

新增 `operations/startup-warmup.md`，保留两段 YAML 并解释启动宽限、就绪条件和实际执行预热的区别。当前 startup/readiness/liveness 参数与接线继续引用 Kubernetes 指南，新增内容说明准备工作要计入探针预算，等待固定秒数不能保证准备完成。外部预热还需确认目标新实例，不能因经过 Service 或负载均衡的一次请求成功便认定新实例已经预热；缓存、连接准备与 JIT 效果也分开观察。

依据本地 Spring Boot 4.1.0、Spring Framework 7.0.8 与 Wind 当前源码，说明默认同步 Started 监听、Runner、Ready 监听和最终可接流量状态的顺序。同步 Runner 失败会进入启动失败处理，提交后台任务后返回不会自动等待；Ready 监听器内临时发布拒绝状态可能被 Boot 后续接受状态覆盖。Wind 系统初始化的注册、排序与事务细节复用服务端指南，只补其异常处理为何不能直接保证“准备失败就不就绪”。readiness 不是业务端口的请求拦截器，ready 指标也不包含该事件同步监听器自身的执行耗时。

主笔负责新页，源码核对者提供时序和异常锚点，独立审阅者检查来源完整性、读者路径及脱敏。两段 YAML 与原文逐字一致，使用系统 Ruby Psych `safe_load` 解析通过；新增正文无原图、语雀引用或真实业务标识／凭据。最后两处地址表达和目标实例说明为纯文字修订，沿用已有 YAML 解析证据。首页、监控、Kubernetes 和应用镜像页面补充互链。

证据位于 `/private/tmp/wind-startup-warmup-migration/` 的 `source-notes.md`、`source-facts.md`、`extracted-manifest.json`、`doc-validation.json` 和 `scope-verification.json`。11 份实现与本地源码 JAR 未漂移，监控与 Kubernetes 参考文档的变化为本批导航调整。最终三项目 55 个开发者页面无语雀引用，678 个本地链接及锚点、33 个 XML 和七个 JSON 代码块检查通过，文档空白检查通过。

本批只修改文档，未提交或推送；未启动应用、发出预热请求、操作集群、生成 Java 测试或执行 JIT 性能验证。部署主题清单中的来源已逐篇承接，仍不等于全库迁移完成。下一入口进入第 5 轮的 Java／项目开发规范，再按日志、Git 协作和前端实践分批整理；升级教程及 59／64 目录差额仍待核清。

### 2026-12-01：5-A Java／项目开发规范与测试

完整读取“Java 统一开发规范”和“项目开发规范”，包括 13 个延迟加载代码块及 10 张 IDE／源码截图。类模板图片最初经浏览器资产工具读取失败，后用相同公开图片地址取得，独立审阅者补齐目视核对；没有将未读截图当作已承接。截图中的模块、枚举、转换器、代码生成、测试基类及资源信息转为本地文字和示例，不在公开 Wiki 中保留真实项目名、包名前缀、人员或目录标识。

新增 `development/conventions.md` 与 `development/testing.md`。前者按职责、命名、模块依赖、接口模型、数据访问、时间与数据库变更、IDE 和审阅组织；后者单独说明测试范围、命名与断言、按需上下文、H2、测试资源和实际执行证据。原六项设计原则、应用名与 Maven 坐标、公共表字段、插件采用要求、99／99 导入阈值、类型模板及日志脱敏等均有承接，示例与文字不一致的部分按规则含义校正。第三方图书、旧 PDF 与相关阅读是参考资料，正文承接本库明确的约定，并提供官方维护入口；不声称递归搬运了整本外部手册或外部知识库。

本批目录补出四篇规范子页。为避免把父页旧 `queryXxxById` 规则继续用作所有新接口默认，额外完整读取“服务层查询方法命名规范”的 16 个代码块与正文，按专篇统一 `get`、`find`、`query`、`exists`、`count`、`stats`／`summary`。原示例与自身参数规则冲突处已修正，对外不暴露持久实体，旧接口保留返回与异常兼容，不借文档调整直接改源码。查询字段、服务层划分和内网 API 三篇目前只识别目录，尚未迁移。

当前模板事实与原团队规则分开说明：Archetype 为七模块且实现放 `biz`，没有独立 `common` 或完整领域包骨架；当前缺少旧 `DescriptiveCodeEnum` 定义，只保留稳定编码语义并使用实际可用类型。时间格式限定 WindJson 或显式注册时间模块的映射器，不声称所有 Controller 默认一致；`JsonFormat` 不代替 URL 参数绑定。MyBatis-Flex 五类写入的 null 语义限定 BaseMapper，按主键分支也不冒充数据库原子 upsert。新增必填字段要求兼容默认或回填，不虚构业务值；公共字段限定采用 Wind MySQL 约定的新表。

测试篇保留原 JUnit 5 与集中 `tests` 的来源背景，同时说明当前 Boot 4.1.0 管理 JUnit Jupiter 6.0.3、组件本地测试和 `Test`／`Tests` 现状。H2 SQL 资源有明确加载配置，当前服务基类有测试事务而旧截图没有；异步和独立事务等仍需验证实际副作用。Controller 测试扫描包与模板包名的差异就近指出。每例有效断言不被误解成机械只许一个断言，VisibleForTesting 也不改变访问权限或成为公开私有方法的理由。

主笔和测试主笔分别拥有两份文件，独立审阅者核对来源、阅读路径与脱敏。规范页六个 Java 块提取后，在临时目录补齐明确属于应用的编译模型，使用 JDK 25 重编当前断言与枚举接口，并完成 MapStruct 1.6.3 注解处理；这些只是语法、API 与生成接线证据，不是业务运行。测试页两段 Shell 只做语法检查，四项 H2 初始化属性与模板逐条匹配，未执行 Maven、数据库或测试。类型模板的创建时间放在 Javadoc 标签之前，避免并入 author 标签。

证据在 `/private/tmp/wind-development-conventions-migration/` 的 `source-notes.md`、`image-notes.md`、`source-facts.md`、`api-facts.md`、`testing-validation.log` 和 `conventions-validation/doc-validation.json`。两组相关文件快照分别为 33 份和 19 份，读取后的实现与依赖未漂移，不能将重叠快照相加当作不同文件总数。最终三项目 57 个开发者页面无语雀引用，698 个本地链接及锚点、33 个 XML 和八个 JSON 代码块检查通过，公开两页的脱敏与空白检查通过。

本批只修改文档，未提交或推送；未安装 IDE 插件、改格式设置、执行测试或修改生产源码。当前清单为 63 个唯一文档链接，仍需重新核对首页统计及目录完整性。下一入口先处理新识别的查询字段、服务层划分与内网 API 规范，再推进日志、Git 协作和前端实践；全库迁移与升级教程仍未完成。

### 2026-12-02：5-B 查询字段、服务层与内网 API

完整读取三篇新识别规范的正文、操作符及职责表、包结构、调用关系和延迟代码。查询字段并入 `development/conventions.md`；服务职责与内网 API 分别新增 `development/service-design.md`、`development/internal-apis.md`，首页提供直接入口。公开文档继续使用示例对象与路径，不引用语雀或原始截图。

查询部分保留默认等值和 16 种操作符后缀、范围包含性、类型与示例字段，纠正原文前缀 `minXxx` 与后缀规则的歧义。空集合、Boolean、Between 形态、冲突条件与 AND 组合明确标为本页示例契约，需应用实现和验证；不能把字段名称当作框架默认解析。今日源码确认 WindQuery、NameRefs 与 MybatisQueryHelper 的职责不含通用运行时后缀解析，同时保留代码生成模板对部分日期 Min／Max 的有限支持，不作全仓完全无此处理的过强否定。

服务部分完整承接基础服务、领域写、领域读和场景应用服务的职责、方向、命名与包组织。完整分层的依赖约束与当前 Archetype 的简单 face／biz 示例分别说明。基础服务仍保护实体自身完整性、唯一性与并发条件，不能将原文“薄、无业务语义”解释成不承担不变量；复杂度的两表阈值、实体／场景四维计数保留为判断背景，不作为自动拆分算法。已有方法契约示例明确未预设分层，避免旧查询接口名与新命名表互相冲突。

内网部分保留 `/inc` 路径组成、basic／secure 与公网 API 的区分、接口示例，以及原 Spring 分支与 Gateway 三要素的含义。basic 省业务签名的选择以身份、授权和入口控制已落实为条件；有副作用的任务触发按 secure 示例说明。原验证器和 InternalSignatureVerify 只有示意，没有被写成可运行的内置安全链。组件存在、路径常量、签名成功与实际认证、权限、防重放、对象访问范围分别说明，引用所属项目接线正文。

核对以当天三仓源码为准：内网路径常量不自动注册过滤链，验签不自动建立登录态，nonce 尚无去重；权限管理器、IP／代理来源与路径委托的允许或排除分支均在使用处交代。网关、应用和网络部署的控制及拒绝用例是使用方需要落实的条件，不从本次静态核对推定已在生产启用。原文“内网即可”与实际风险不符的表述已按可验证的访问责任校正。

规范主笔、源码核对者和独立读者／安全审阅者完成分工。新增 Query 模型从正文提取，使用本地 JDK 25 与 Lombok 注解处理器编译通过；已有规范的十个代码块保持原样。其余新页为职责与接线说明，没有虚构安全过滤器实现，也没有运行 SQL、业务测试或真实 HTTP 请求。证据保存在 `/private/tmp/wind-development-boundaries-migration/` 的 `source-notes.md`、`source-facts.md`、`writer-validation/doc-validation.json`、`wiki-check.json` 和 `final-verification.json`。

32 份相关源码快照未漂移，公开三稿脱敏与空白检查通过。原临时 Wiki 检查脚本已不可用，本轮在证据目录恢复同等链接、锚点、代码围栏及 XML／JSON 检查；最终三项目 59 个开发者页面无语雀引用，712 个本地链接及锚点、33 个 XML 和八个 JSON 代码块检查通过。并行日志改造保留，本批没有修改生产源码或提交 Git。

下一入口为日志打印规范与 Git 开发协作；前端实践、升级教程及目录统计对账仍待继续，不能以本批通过替代全库迁移完成。

### 2026-12-02：5-C 日志编写与 Git 协作

中断后按用户要求恢复 Wiki 工作，未继续旁支代码评估。完整读取“日志打印规范”和“Git 开发协作流程简述”：日志正文有两组 INFO／ERROR 示例；Git 正文没有代码块，含一张带原始 drawio 模型的流程图。图的全部节点与 13 条有向关系已独立核对，未画完整的热修复发布顺序由原正文承接，未据图臆造部署成功或组织门禁。

新增 `development/logging.md`，保留键值使用冒号或等号、变量留空格、英文逗号后空格的可读性要求，以及错误摘要和异常堆栈同在的目的。旧示例拼写及非 Java 占位字样已纠正，异常摘要不再无条件读取可能含敏感内容的 getMessage；同时说明 Throwable 自身仍需检查，消息脱敏不能自动覆盖异常链。新增内容围绕日志级别、记录责任、敏感字段、Trace 关联与异步输出结果组织，不把日志调用当作可靠审计。

新增 `development/git-workflow.md`，保留功能、个人开发、可选 PR、bugfix、主干和标签的分工，明确 develop 小节实际是个人 dev 分支。当前仓库用 main，原 master 名称按主干角色解释，不要求改名。原文先用 15 个文件描述小提交，后给出 20 个文件的规模建议，两者没有清楚划定 commit／PR 边界；正文按共同的小而完整目标解释，避免创造两套硬门槛。禁止 force push、频繁同步、小批评审、冲突还原双方意图和分支清理责任均保留。

发布说明区分源码提交、产物和标签；热修复实际发布提交 A 与合回主干的提交 B 可能不同，标签不能冒充另一个产物。回退采用保留历史的反向提交思路，并区分代码、数据库、配置、消息和部署恢复。没有把本地可见分支或未找到 CI 文件推成远端保护状态，第三方相关阅读不被宣称已递归迁入。

旧 `guides/kafka-logging.md` 做了必要事实校正：保留旧组件的配置参考，补新 wind-logging 替换及两实现互斥条件；当前 ScopedValue Trace 在事件读取点合并上下文，不再写成必然复制原生 MDC。编码器是否传递提供及滚动参数覆盖按使用版本核对，未把并行未提交 POM／XML／README 改动写成已发布保证。原 Kafka 启动参数时机、最终 topic 值及旧组件滚动数值继续保留。

日志规范主笔与源码核对者、独立读者分工完成。两个日志块提取后以文中参数包装，使用 JDK 25 和本地 SLF4J 2.0.18 编译通过；本地源码确认最后 Throwable 的参数语义，没有实际输出日志、发送 Kafka 或执行业务。Git 文档没有执行建分支、提交、打标签、合并、推送或删除。证据在 `/private/tmp/wind-logging-git-conventions-migration/` 的 `source-notes.md`、`source-facts.md`、`source-manifest.json`、`git-flow-source.drawio`、`writer-validation/doc-validation.json`、`wiki-check.json` 和 `final-scope.json`。

最终三项目 61 个开发者页面无语雀引用，733 个本地链接及锚点、33 个 XML 和八个 JSON 代码块检查通过；本批三篇日志／协作文档的脱敏与空白检查通过。相关源码和并行日志工作区保持本轮读取时的状态，预期变化限本批文档。此次未改生产源码、未提交 Git，也未运行并行新增的日志测试。

目录补出“Git 日志压缩清理脚本”，当前累计 64 个唯一来源链接；该篇尚未读取或执行，数量相同不代表全文迁移完成。下一入口先核此维护脚本的适用与恢复边界，再进入前端规范、部署与缓存实践；升级教程及全库逐篇对账仍待继续。

### 2026-12-02：5-D Git 仓库维护与历史清理

完整读取“Git 日志压缩清理脚本”的可见正文、Homebrew 安装命令和 39 行脚本。原页面另有一处“未能获取内容”的嵌入提示，没有可确认的正文或附件，仍需回查，不能宣称该嵌入内容已保存。已读取部分没有图片或表格。原脚本按原有命令、注释和顺序保留，不另建可执行脚本。

本批围绕仓库维护者的实际任务组织：对象维护、撤销提交与历史文件删除分别说明；旧脚本集中作为历史示例。Git 协作约定继续禁止 force push，原脚本的末尾提示不改变这一约定，也不表示已经操作远端。

依据上游手册和实现，确认 `--path` 使用字面路径，原 `*.zip`／`*.log` 不会通配普通扩展名文件，根目录的 `node_modules` 也不覆盖嵌套同名目录；路径重命名须另外识别。备份变量在改变工作目录后重新按相对路径解析，不能称为仓库同级备份；复制工作树也未必携带独立对象库。三处 `|| true` 会吞掉过滤失败，`set -e` 和最终成功提示不能证明删除成功。

默认完整 `git-filter-repo` 自身就包含移除 origin、更新工作树、过期 reflog 和回收对象等动作，不能把脚本最后的 gc 当作唯一恢复分界。`--force` 绕过新克隆保护；`refs/original` 不是该工具承诺的恢复副本；清理后的恢复依赖实际还存在的对象或独立可还原副本。`--partial`／`--refs` 的差异只用于解释默认行为，没有据此提供另一份未经演练的破坏性脚本。

取证与验证材料保存在 `/private/tmp/wind-git-history-migration/`：`source-notes.md`、`original-script.txt`、`script-facts.md`、`syntax-check.json`。原脚本通过 `bash -n` 静态语法检查，未执行脚本、安装工具、复制仓库、改写历史、清理对象或进行 Git 写操作。原有 staged／unstaged 并行改动保持各自归属。

新增 `development/git-history-maintenance.md`，并接通 Wiki 首页与 Git 协作指南。文档主笔、命令语义核对和独立开发者审阅分别完成；最终两份审阅均无必须修改项，审阅对象 SHA256 为 `32debbfc90d9ec8dff7c54ec897225cf4dfe309c415e4922f4d767cdfbe0356c`。公开页中的脚本与已读取原文逐字一致，安装信息、脱敏和空白检查通过。审阅及校验见 `technical-review.md`、`independent-review.md`、`document-validation.json`、`wiki-check.json`。

三项目 62 个开发者页面无语雀引用，738 个本地链接及锚点、33 个 XML 和八个 JSON 代码块检查通过。这些证据不包含真实仓库的清理、备份或恢复演练。本批仅修改文档，未暂存、提交或推送。

下一入口为前端开发规范、部署与缓存实践，再处理升级教程。当前已识别 64 个唯一来源链接，但全库逐篇对账及本页失效嵌入仍待核查，整体迁移未完成。

### 2026-12-03：5-E 前端规范与多 UI 定制

完整读取“前端开发规范”和“多 UI (皮肤)开发模式”的正文、目录与代码示例。多 UI 的长 `config.ts` 按滚动后的连续代码区读至结尾，页面中的图片是链接预览或图标，没有独立架构图。前端规范引用的外部规范库和分享属于延伸阅读，未将第三方知识库递归迁入，也不以链接卡片代替本篇要求。

新增 `frontend/conventions.md`，保留全局样式、ESLint、AnyScript、三目表达式、组件规模、组件复用、CR、保护分支、Husky 和文件命名约定。200 行为带新增功能例外的建议，400 行为单组件强制要求；前端共享 develop 与原协作页个人 dev_* 的角色区别明确，不据本地配置推定托管平台保护已经启用。

新增 `frontend/theming.md`，以构建时选择 UI、共享纯配置、注入浏览器常量、页面定制和服务端品牌资料组织主线。统一原文混用的 TENANT／TENANT_NAME／UI_NAME，补集合具名导出、未知 UI 校验与声明文件；区分构建默认标题和服务端品牌覆盖、静态配置选择与运行时切租户。默认／具名组件导出、动态 import 条件、控制与展示分离、原布局尺寸及全部长配置选项均在对应正文或附录承接；实际业务名称和私有 schema 地址已泛化。

按当前官方文档及上游实现校正 Umi／Ant Design 语义：define 自行序列化，theme 对应 Less 变量；当前 Umi 不允许 UMI_ENV=dev，示例移除该项并说明自定义配置名称。旧 Ant Design 4 的 variable 入口与新版 Token 分开。原像素换算配置把单位设为 rem，但工具仍按视口宽度计算，只替换后缀，不能直接称为正确的 rem 适配。长配置按用途集中说明，不要求接入皮肤必须安装所有旧插件。

本地候选工程仅用于核对不同年代的配置机制，未将其实现、精确版本或运行状态归为 Middleware 能力。Context7 查询失败后改查官方文档及上游源码；没有用另一套模板的锁文件冒充原文版本。取证与验证入口为 `/private/tmp/wind-frontend-practices-migration/` 的 `source-notes.md`、`candidate-facts.md`、`candidate-source-sha256.json` 和 `technical-facts.md`。

文档主笔、技术核对与独立读者分工完成。读者审阅补回品牌配置的 `menuHeaderRender`／`collapsed` 定位，并压缩回顾旧文的措辞。主题页 7 个 TS／TSX 块逐字提取，通过已有 TypeScript 7.0.2 的 strict 检查；8 个纯配置场景验证缺省、空值、default、example 一致选择，以及未知名称、原型键、继承键和空白被拒绝。代码提取、命令及结果见 `theming-validation/extraction.json` 与 `verification.json`。

缺少真实 Umi Max 依赖，验证中使用 defineConfig 恒等替身、最小 Node 环境声明以及应用前提所需的默认主题和页面夹具。这些结果只证明示例的类型、相对路径和纯配置传值，不证明真实 Umi 配置校验、define 替换、Less 编译、完整产物、品牌接口或浏览器行为；未安装依赖、启动应用或操作部署。本轮只修改两篇正文、首页导航和本台账，未修改业务源码、暂存、提交或推送。

三项目 64 个开发者页面的 744 个本地链接及锚点、33 个 XML 和九个 JSON 代码块检查通过；公开页无语雀引用，两篇新页人工及定向脱敏检查通过。检查记录为 `wiki-check.json`、`document-check.json`，技术与读者结论另见 `technical-review.md`、`independent-review.md`。64 个公开页面与 64 个来源条目是不同统计，不代表逐篇迁移完成。

下一入口为前端平滑部署、云效发布流水线和 Service Worker，再处理查询构建器及升级教程。全库对账、Git 清理来源的失效嵌入仍保留待核。

### 2026-12-03：5-F 前端发布与浏览器缓存

读取“平滑部署”的全部可见正文、长 Deployment、卷配置、Nginx 配置、容器脚本、变量表及 OSS 目录截图；脚本滚动至最后一行并以截图确认末尾确实缺少 esac。OSS Secret 是密码保护块，本轮未解锁、未读取，不猜测其字段或凭据。另完整读取“云效发布部署流水线”的正文、参数表及运行配置截图，以及“Service Worker”的正文与两组代码。公开文档不复制含私人租户、桶名、业务域名和流水线标识的原截图，改用完整的文字映射与示例目录。

新增 `frontend/deployment.md`：先解释非覆盖发布的通用条件，再说明云效容器部署与资源发布两条职责，以及 OSS 包目录、租户站点映射和多副本更新。预发／生产强制备注、环境和租户参数、线上／线下分支角色，以及只有用户端和租户端支持既有多租户流程均已保留。私有流水线链接改为用途和结果说明，不作为操作依赖。

原脚本的 start、update、rollback 接口和拼包路径完整说明：-t 是版本段而非完整路径；按修改时间选包不等于上一成功版本；单个包不会产生另一回退版本；叠加解包没有入口原子切换或副本一致性。原 Pod 中残留的旧 chunk 在新 Pod 只解最新包时会丢失。缺 esac、帮助选项需参数、缺省租户只在 -d 分支设置等问题明确列出，没有将旧脚本修补成新的生产发布工具。

原 Kubernetes、PV／PVC 和 Nginx 参数全部按用途承接。修正了端口就绪／恒定健康页与内容可用的混淆、postStart 时序假设、只读访问模式与实际权限的混淆，以及 /null 回退不等于 404、统一十分钟缓存、Set-Cookie 不会给已有 Cookie 批量添加属性等问题。新增小型站点片段明确假设哈希资源位于 assets 目录，不能不看实际产物直接复制。

来源取证与官方核对在 `/private/tmp/wind-frontend-deployment-migration/` 的 `source-notes.md`、`candidate-facts.md`、`candidate-source-sha256.json`、`technical-facts.md`。旧 SW 模板仅用于识别不同实现，不冒充本篇 GenerateSW 的源码或运行实例。Context7 失败后读取官方文档和明确版本的上游实现。

新增 `frontend/service-worker.md`，保留 GenerateSW、sw.js、自动激活与接管、三类运行时缓存及全部数量／天数／状态码。纠正“只缓存 API”的注释，补预缓存优先匹配、带查询串与跨域正则限制、十秒阈值不终止网络、缓存过期不保证离线完整、cleanupOutdatedCaches 不清所有运行缓存等边界。注册代码补上已错过 load 时直接注册的分支；明确安全上下文、同源与 scope、注册成功和实际控制的区别，以及旧页面混版本与多账号内容限制。

文档主笔、技术核对与独立读者审阅均完成，无剩余必改项。Shell 命令结构只运行 bash -n；两段 JS 按原文稿提取并通过 node --check。另用四组纯夹具调用示例 chainWebpack 捕获配置、验证正则与查询串，并验证页面已加载和等待 load 时的注册调用。插件和 registration 都由替身承接，不加载真实 Umi／Workbox、不注册真实 Service Worker、不访问网络、不写入或删除浏览器缓存。Nginx 未安装，因此没有 nginx -t 或 HTTP 运行证据，亦未操作集群、CSI、解包或部署。

证据在 `deployment-validation/`、`sw-validation/`、`deployment-technical-review.md`、`service-worker-technical-review.md`、`independent-review.md`。最终发布页 SHA256 为 `5fc5e358d4ca87a0cdf1e9e75c4a4528edfec247b9535a6d9f7d1cfa7e12ceb4`，缓存页为 `6d070376dc34258523b0692bd721c9abb437f5ef51200d5bb4a55ac73050e73a`，审阅与验证均对应这些文件。

三项目 66 个开发者页面无语雀引用，759 个本地链接及锚点、33 个 XML 和九个 JSON 代码块检查通过；两篇公开页人工及定向脱敏检查通过。结果记录为 `wiki-check.json`、`document-check.json`。本轮只修改两篇新正文、首页导航与本台账，未修改业务源码、暂存、提交或推送。

下一入口是查询构建器集成，再进入 Java／Spring Boot 升级教程和全库对账。Git 清理文章的失效嵌入、此次加密 OSS Secret 块均保留未取证状态，不因可见内容迁入就声称整库迁移完成。

### 2026-12-03：5-G 查询构建器排除与下一入口

用户明确要求忽略“react-awesome-query-builder 集成说明”，若已同步则删除。已删除迁入正文和 Wiki 首页入口，来源清单标为忽略；后续不再迁移或补写该篇。此前未修改后端实现，本次也不涉及业务代码或 Git 写操作。

后续用户继续排除了三篇升级教程，原升级批次建议取消。当前转为盘点测试指南和组件使用说明的缺口，具体建议见后续记录。Git 清理文章的失效嵌入、前端部署的加密 OSS Secret 块仍单列未取证，不猜测或补造。

### 2026-12-03：排除升级教程后的可处理事项

本轮按用户要求调整同步范围，并只读核对当前三项目 Wiki 和来源台账，没有开始新的正文同步或实现工作。候选状态不能直接解释为“没有文档”：例如测试指南已经承接项目规范中的 H2 和测试要求，但 JaCoCo、H2 自定义函数两篇专门来源尚未逐篇核对。

建议下一批先补现有 `development/testing.md`：JaCoCo 的采集、合并、报告位置和阅读步骤；H2 MySQL 模式下的自定义函数、注册／调用及差异。之后对照 Sentinel 原文核扩展能力遗漏，复用现有 HTTP 拦截器、Nacos 规则及消息消费章节。

国际化、MyBatis-Flex／数据隔离、OSS／KMS、验证码／MFA 均已有较完整的使用主线，优先做来源差异复核，只补缺项。“数据库相关”尚未确定原文范围，先读取并判断是否已有内容覆盖；通用规范归 Middleware，专属组件细节仍归所属项目，不因缺少同名文件就新建页面。

日志、Trace 与脱敏后续按已确认的改造基线统一对齐；入门、项目定位和模块参考在整体对账时复核。排除项不再回到待同步清单，失效嵌入和加密块继续单列未取证，不以链接检查或目录数量代替内容验收。

### 2026-12-03：5-H JaCoCo 覆盖率与 H2 自定义函数

完整读取 JaCoCo 原文的根 POM、tests POM 两段 XML，以及 H2 原文的初始化器、函数集合两段代码和一张接入截图。原配置项及用途全部在测试指南承接，旧 provider、profile 注释、方法名和初始化时机与当前实现分开说明。未复制作者标识、业务包名或依赖原截图补全步骤。

覆盖率章节按 agent 参数进入测试 JVM、生成执行数据、查看单模块报告、合并与聚合组织。原三种 agent 属性名称的差异起初被静态核对视为可能断链；三组真实隔离 Maven 验证纠正了判断：自定义属性为空时仍能采集，显式晚期引用也能采集，只有非空自定义 JVM 参数未保留 agent 的条件出现测试通过但缺少数据和报告。正文采用实际结果，不再宣称默认一定失败。

H2 章节说明默认 FIND_IN_SET 的 1 基位置、0、null 与 Java split 行为，补测试依赖、CREATE ALIAS、注册前后顺序和自定义函数。当前初始化标记按类加载器共享，成功后不自动为第二数据库或新增函数注册；失败只记录日志，需用实际 SQL 确认。旧源码方法全名和截图中的 PostConstruct／ORM 混用按当前测试基类校正，没有修改实现。

两位技术核对者和独立读者完成审阅。JaCoCo 使用现有工具在临时 Maven 夹具中进行三个独立状态的验证，每次一项测试通过；前两份报告包含一类且有已覆盖／未覆盖分支，覆盖参数被替换的一组没有 exec。此夹具没有继承原工程，也没有运行原仓库、Failsafe、merge／aggregate 或报告插件的重复生命周期。H2 三份当前源码在临时目录重编后，以真实 H2 2.4.240 验证初始化和函数；文档两段 Java 再提取编译，四条 SQL 返回 2、0、0、NULL，自定义函数返回 8。没有运行 MySQL 或 Spring 服务，未安装依赖。

证据在 `/private/tmp/wind-testing-guide-migration/`：`source-notes.md`、`jacoco-facts.md`、`jacoco-verification.json`、`jacoco-review.md`、`h2-facts.md`、`h2-verification.json`、`h2-technical-review.md` 和 `independent-review.md`。读者最后仅补回 Jupiter 扩展自动发现参数名和值，未改变已验证代码。三项目 66 个公开页面、765 个本地链接及锚点、34 个 XML 和九个 JSON 代码块检查通过，公开页脱敏和空白检查通过。

本轮只修改测试指南、首页介绍与本台账，未修改源码／POM、暂存、提交或推送。用户另要求参考 GitHub 文档存放方式，已核官方说明：源码仓库 docs 与独立的项目名.wiki.git 是不同载体；本轮没有移动目录、创建 Wiki 仓库或发布站点。下一批仍按已确认范围处理 Sentinel 来源差异。

### 2026-12-03：5-I Sentinel 规则来源与指标

完整展开并读取“Sentinel 集成 & 扩展”的九个块：依赖 XML、七份 Java 实现／配置和一份指标输出，没有独立图表。原文推荐配置中心，同时包含存储轮询、资源属性、HTTP 阻断处理和 Micrometer 扩展；这些内容不全属于 Nacos，因此新增按任务组织的 `guides/flow-control.md`，保留现有 HTTP、Nacos 和 RocketMQ 接入步骤并互链。

新页说明资源名、上下文、来源、IN／OUT、资源类型、参数与标签分别表达什么；保留按方法与 MVC 匹配路径命名的方式，原登录用户标签和业务统计拦截器不成为通用依赖。存储来源说明 Supplier 返回完整 JSON、构造时加载、默认五分钟／可调毫秒刷新、五类工厂和关闭行为。原旧类型名与源码全文转为当前用法和职责，不按类名拆页或复制实现。

规则中心数据源以同一实例汇总多文件，按顺序拼接而非覆盖；同类多个源会接管监听。五个隔离场景使用当前重新编译的数据源、WindJson 和真实 Sentinel 1.8.9 验证：多文件合并、空数组清空、刷新失败保留、第二源初次失败接管并清空、关闭仅退订。仓库接口用本地替身，无真实 Nacos 或数据库。存储 Bean 代码从文档逐字提取编译，未等待真实周期轮询或启动 Spring 应用。

指标章节保留原五类名称与完整示例快照，并明确当前 HTTP 收集器的 `http_api_` 前缀、异常计数、默认关闭开关和注册／暴露条件。真实当前 collector 与 Prometheus registry 验证确认：1000 毫秒输入被按微秒记录成 0.001 秒，线程 Gauge 的读取会改变值。正文明确这两项不能直接用于延迟／并发告警，未修实现。全局扩展不按前缀筛选资源、重复注册可能重复计数、无参 exit 的完成回调不会自动保留入口标签、success 不是业务成功等结论按精确源码说明，没有把对象探针当 HTTP／MQ 运行验收。

证据在 `/private/tmp/wind-sentinel-wiki-review/`：`source-notes.md`、`source-facts.md`、`consumer-facts.md`、`metrics-facts.md`、`datasource-verification.json`、`datasource-review.md`、`metrics/direct-verification.log`、`metrics/direct-prometheus.txt` 和独立审阅记录。新页最终 SHA256 为 `d37b744b2b520674739b7acbccef66c2cd57465bbb160109c2713bf65490e9e4`；来源、消费者与指标的技术核对和开发者读者审阅分别完成。

三项目 67 个公开页面无语雀引用，782 个本地链接及锚点、35 个 XML 和九个 JSON 代码块检查通过；脱敏和空白检查通过。只修改新指南、Nacos／HTTP 的必要说明及互链、首页、模块参考与本台账；未修改实现／POM、安装依赖、暂存、提交或推送。下一入口是“数据库相关”来源的范围与归属核对，再复核国际化等已有正文；明确忽略的查询构建器与升级教程不再同步。

### 2026-12-04：5-J HikariCP 连接池配置

完整读取“数据库相关”：只有 HikariCP 标题、两条外部阅读链接和一个 12 行 Properties 块，正文无图表，图片是链接图标。实际内容为六项连接池属性，不涉及表设计、MyBatis 扩展或新数据库架构。因此合入本仓 `guides/nacos-config.md` 的共享 MySQL 配置之后，并在首页增加直达入口，不新建页面或修改 Integration。

保留三个毫秒值 30000／600000／1800000、最大池大小 10、最小空闲数 10，以及 `ps${spring.application.name}` 命名；用规范连字符属性名展示。说明连接等待不等于 SQL 超时、最小空闲等于最大池大小时不按 idle-timeout 缩池、连接寿命不会强行中断借出连接、各实例与各数据源需要分别计入数据库连接预算。名称只用于识别，配置共享不等于连接池共享。

首段明确实际 Hikari 数据源与 Spring Boot 绑定前提，同时支持本地 application.properties 和 Nacos MYSQL 配置来源。末段说明启动参数、配置发布、已建连接池更新分别由谁负责，未新增刷新能力、连接池监控系统或调优流程。原文的外部文章不递归迁入，必要参数语义由官方 HikariCP 文档及当前依赖核对。

本轮重新读取的项目父版本为 Boot 4.1.3，管理 HikariCP 7.0.2，未沿用上轮 Boot 4.1.0 的缓存判断；未因此展开已排除的升级教程。技术核对仅使用现有依赖的 Binder 和 HikariConfig，不构造 HikariDataSource、不启动连接池或访问数据库。取证入口为 `/private/tmp/wind-hikari-wiki-review/` 的 `source-notes.md`、`technical-facts.md` 和 `binding-verification.json`。

四项基础绑定与默认值检查通过。首次使用的超时值恰好等于库默认，不能独立证明旧属性名被识别；随后仅补一组非默认值对照，原 connectionTimeOut／camelCase 与连字符写法均正确绑定，相关记录为 `non-default-binding-verification.json`。最终正文据此说明当前 Boot 宽松绑定能识别旧写法。技术与独立读者回读通过，六项原值、脱敏及导航检查通过；未修改源码、POM 或执行 Git 写操作。

### 2026-12-04：5-K 本地启动与调试

用户指出本地启动说明分散，要求参考其提供的企业知识库文档。登录需要钉钉扫码，发起浏览器接管后用户完成登录，随后读取页面可见正文、代码及截图可读字段；启动参数和环境变量两块仍加密，未解锁或推造。截图含敏感内容，公开文档不保存原图、企业账号／凭据、业务包名、内部地址或私有文档链接，也不递归访问内部资源目录。

新增 `getting-started/local-development.md`，集中说明实际消费应用的主类与启动模块、工具链、事务与日志装配、IDEA 三类参数输入、本地配置／Nacos 两路线、本地关闭 Kafka、按需组件准备、云身份覆盖以及启动结果与排查。Middleware、Integration、Security、Payment Plugin 以组件库的角色说明，没有要求启动四个独立服务，也没有生成新的示例工程。

参考资料的 gRPC 偏移 100 保留为特定端口映射示例，企业验签开关不推广为 Wind 属性。当前 Nacos 初始化入口未使用常见关闭键跳过初始化；本地配置路线明确不包含该入口。日志开关只认 JVM 系统属性，Kafka 地址／topic 放启动参数，topic 使用最终字符串。云身份区分全局覆盖、残留 OIDC 字段、产品独立身份及 KMS 初始身份；ElasticJob、Security 和支付均按真正消费配置的组件解释，未以 profile 名推断功能全部关闭或自动切入沙箱。

技术回读沿当前源码：JDK 25、Boot 4.1.3，必要版本文字同步根 README、Quick Start 和 Maven 入门页；Wind 版本仍为 4.1.0-SNAPSHOT。期间根 POM 与日志文档由并行工作更新，重新核对相关版本和日志依赖说明，未覆盖该工作。纯本地应用名改放 application.properties 或 JVM 参数，Nacos 启动参数显式提供应用名；编译命令注明实际模块选择，普通 JAR 不冒充可执行包。

证据在 `/private/tmp/wind-local-startup-guide/`：`reference-notes.md` 为脱敏来源记录，`middleware-facts.md`、`cross-project-facts.md` 与相应源码指纹记录当前接入条件；两份技术回执及 `independent-review.md` 记录最终审阅。Shell 块逐字提取后仅做 bash -n，未执行 Maven 构建、启动应用、发送 HTTP 请求、连接配置中心／数据库／云资源或调用支付渠道。最终正文 SHA256 为 `de22d46bdbabc9207f00dd2e3103bfdf10ef8a12ec93b5fee4407730fb871454`；语义核对不代表完整业务应用已在本机运行通过。

新增页已从根 README、Wiki 首页、Quick Start 接入，并链接各项目已有接入指南，专属正文仍由所属项目维护。本轮无部署、外部文档写入、安装或 Git 写操作；被排除的查询构建器与升级教程继续忽略。后续回到国际化等已有正文的来源差异复核。

### 5-L 三仓综合审查与修订

按开发者能否找到入口、理解职责、完成操作并判断结果，全文审查 Middleware 42 篇、Integration 19 篇、Security 7 篇公开文档。先核跨项目职责和操作条件，再检查目录、检索与文字；保留原有三仓分工与专题结构，不以统一模板或删减必要限制代替改进。

用户确认修复后，三组主笔分别处理入门与事实、日志与运维、兄弟仓接入条件，共修改 16 篇公开文档。配置说明统一为只读新公共前缀属性；测试和打包对齐 Boot 4.1.3；补齐短信独立配置键、IM 撤回重试前提。Quick Start 调整为先装配后运行，各仓补直达链接；Trace 总览明确原生 MDC 覆盖与清理规则；日志按任务分节，历史探针和镜像参数完整后置，启动文字改为读者操作说明。

独立复核发现本地启动页仍只给数据库属性、缺少依赖装配，随后在原页补充真实 MySQL JDBC 路线：Starter、运行时驱动、测试库、环境变量及数据源／事务自动配置条件；已有 ORM、JTA 或自定义配置继续复用。两位独立审阅者核对修订与源码，最终无本轮必修遗留。兄弟仓六份候选先审阅，再经限定文件写入许可应用，应用后指纹与审过内容一致。

证据位于 `/private/tmp/wind-wiki-audit-20261204/` 与 `/private/tmp/wind-wiki-fixes-20261204/`。68 篇公开页面的 819 个本地链接／锚点、37 个 XML 块、9 个 JSON 块检查通过；54 个跨仓 GitHub 链接映射本地目标通过，未确认远程发布状态。历史示例代码、表格和原锚点对账通过。未运行业务应用、数据库、消息、云或支付渠道，未修改源码／POM 或执行 Git 写操作。期间检测到 Integration 数据隔离源码的并行变化，保留且未纳入本轮修复；本轮结论不代表该并行工作已验收。

本次收口限于十项文档修订，不代表来源库迁移全部完成。后续仍从国际化等既有正文的来源差异复核继续，已排除的查询构建器及升级教程不恢复。

### 2026-12-08：5-M 国际化来源差异对账

完整读取“SpringBoot 国际化支持”的可见正文、12 个代码／配置块、配置表及资源目录图。页面代码随滚动延迟加载，分段读取到完整 Advice 的方法末尾和最后的 DTO 示例；无未读加密块或附件。来源的本地配置、消息键匹配、中文原句、远程配置、占位符、异常／断言、注解、数据库译文查询及按端限制均在现有指南中有去向。私有应用名称和上下文类型改以通用场景承接，不复制到公开正文。

保持指南结构与所有代码示例，仅补充中文资源文件选项，区分进程启动与国际化初始化成功，将缓存对象准确写为 MessageFormat 模板，并说明强制格式化的无参数查询同样受缓存影响。字段翻译补充缺失结果、可写对象及容器遍历边界，FAQ 同步缓存条件。独立技术回读指出本地缺英文仍可能回退基础中文，最终明确只有消息源及回退资源都缺键时，示例才会把键写回字段；不把字段初值当成统一回退机制。

证据位于 `/private/tmp/wind-i18n-reconciliation-20261208/`：`source-coverage.md` 对账来源信息，`source-contract.md` 与 `source-sha.json` 核对当前 Wind，`framework-evidence.txt` 保存本机 Boot 4.1.3／Spring Context 7.0.11 源码依据，`technical-review.md` 与 `reader-review.md` 绑定最终文稿。25 项生产源码、测试源码与配置无变化；两个现有测试报告期间另有更新，不作为本轮运行证据。指南 19 个代码块及 FAQ 的代码块保持原样，未新增测试或示例工程。

最终定向检查通过：两篇公开页面的 24 个本地链接／锚点有效，20 个代码块与本批修改前一致，JSON 解析、脱敏标记和差异空白检查无错误，正文指纹与两份审阅记录一致。结果见同目录 `final-check.json`，不是全站新一轮运行验收。

本批只修改国际化指南、相关 FAQ 和迁移记录，未改实现、POM、Git 暂存状态或外部文档，也未启动应用、查询 Nacos 或执行其他真实服务操作。国际化来源对账完成后，下一入口是 OSS／KMS 来源与所属 Integration 指南的差异核对；并行变化中的主题待基线确认后定向复核，已排除的文章不恢复。

### 2026-12-08：5-N OSS／KMS 来源差异对账

浏览器完整读取“对象存储（OSS）集成”和“KMS（秘钥管理）集成”。OSS 七块代码包含两段默认折叠的完整接口，展开后逐段读至结尾；KMS 十七块代码／配置及方法表按可见页面核对。两篇未见正文图片、加密块或未读附件。来源中的扩展设想与现有能力分开承接，未将旧类名、旧依赖、OIDC 优先伪流程、延迟初始化必然避免启动失败或自动合规等表述复制成当前承诺。

Integration 的 `common-apis.md` 补对象／Bucket、密钥与凭据托管的概念及平台职责；`alibabacloud/index.md` 增加旧 KMS 创建与解密入口的现行对照。OSS 页补桶管理、复制、单页列举、用户／原生元数据及 stat 字段边界，明确普通 URL 不含授权、自定义域名不能直接套用地址辅助方法。KMS 页补 VersionId、上下文参数、异常诊断、客户端复用与凭据轮换、数据库加密密钥读取时机；分片格式和 Base64 组合限制留在 `infrastructure.md`，产品页互链。认证和多实例代码示例保持不变。

两位专项源码核对者分别查 OSS 与 KMS，主笔整理来源去向；候选由未执笔者独立验收。通过后以五文件白名单、原文件指纹和候选指纹校验，经工具层限定许可写入兄弟仓，未覆盖其既有改动。应用后五篇正文与独立审阅指纹一致，41 个相关非文档源码／配置文件未变。

证据位于 `/private/tmp/wind-oss-kms-reconciliation-20261208/`，包含 `source-coverage.md`、两份专项契约及源码／SDK 清单、`acceptance-review.md`、`candidate-check.json`、`applied.json` 和 `final-check.json`。五篇文档的 75 个本地及跨仓映射链接／锚点检查通过，27 个原代码块逐字保留；没有新增或运行测试，也没有取密、加解密、上传下载、云资源或生产操作。远程发布状态未验证，Git 暂存状态未改。期间 Middleware 的测试文件迁移属于并行工作，保留且未纳入本批准出结论。

本批两篇来源完成对账，整体迁移仍按剩余来源逐篇收口。下一入口为验证码／MFA 来源与 Security 指南的差异复核；已排除文章不恢复。

### 2026-12-09：5-O 验证码／MFA 来源差异对账

浏览器页面仅显示标题，重载仍未返回正文；通用抓取也失败。随后读取同一公开页面及其实际引用的 reader 脚本，按文档自身的只读接口取得完整 Lake 正文，未使用账号凭据、编辑接口或权限绕过。完整读取 28 个代码／流程块、三张表及两处流程图；两图字节相同，经视觉核对承接绑定验证与登录挑战两条路径。无未读加密块或附件。

Security 的现有指南补充 MFA 与额外因子校验的区别、TOTP 默认时间步和窗口、绑定二维码的保存副作用、待确认与重绑流程。默认状态期限、应用／租户隔离、并发、撤销及因子适用策略均明确归宿主；按当前 AOP 区分状态键和 IP 限流参数，保留实际请求上下文条件。源码没有自动消费成功 TOTP，也不默认要求所有因素逐个通过，原文的固定五分钟、默认 TOTP 和安全性绝对排名未写成实现保证。

验证码部分补接收方规范化、发送失败保留已写状态、裸 Base64 图片展示和二维码生成器手动装配，以及缓存 TTL、验证码有效期和原子消费的区别；保留 SMS 现名及 mobile-phone 配置前缀。异常说明限定到实际限流执行块，未将前置上下文失败或后续业务异常说成全部经过同一包装。模块参考同步默认装配范围，原有 Advisor、HTTP、JSON 与 BOM 示例全部保留。

两位源码核对者分别核验证码与 MFA/TOTP，独立 Checker 全文回读候选、来源和流程图，并对关键事实重新读源码。验收后以两个文件白名单、修改前指纹及审阅后指纹，经工具层限定许可写入 Security。最终两页与审阅内容一致，五个代码块未变，五个本地及跨仓映射链接／锚点检查通过，63 个相关源码／配置／归档文件指纹无漂移，差异空白检查通过。

证据在 `/private/tmp/wind-mfa-reconciliation-20261209/`，包括 `source-coverage.md`、完整读取材料、两份源码契约及指纹、`acceptance-review.md` 和 `final-check.json`。本批只修改 Security 两篇文档与本迁移记录，未修改实现、安装依赖、运行测试、发送短信／邮件、扫码绑定或执行 Git 写操作；不代表实际业务认证或部署通过。下一入口是 MyBatis-Flex／数据隔离来源与 Integration 现有指南的差异复核。

### 2026-12-09：5-P MyBatis-Flex／数据隔离来源差异对账

读取指定公开页面及其文档只读接口，取得完整 Lake 内容，标题、文档标识和知识库匹配。完整对账 33 个代码块、23 张表和全部正文；未见图片、加密块或附件。来源中的查询、树处理、字段转换、插入监听、隔离、缓存及诊断分别由现有三篇指南承接，不重新合成一篇长文。

旧业务项目的专用范围类、注册代码与当时的接线状态不作为 Wind 当前 API 迁入，也不背书该消费者仍按原例运行。工单处理人与实际提交人、独立目标租户、当前任职半开区间、部门树在请求准备阶段解析等通用语义用匿名场景保留；业务专属名称与代码处置逐项记在临时来源对账中。无绑定、空范围和解析失败继续按宿主契约区分，不把旧消费者行为推广为 Wind 默认授权。

查询页对齐 Boot 4.1.3，并明确环境值取 `spring.profiles.active` 完整字符串。隔离页更新可信关系条件对 NOT／IS NOT TRUE、最多两层及直接父层关联的支持，保留原业务 SQL 的独立限制；新增完整分组复用、NULL 补集和本次查询附加条件的用法。异步说明改为执行时继承所捕获父上下文的变量，不再承诺提交时冻结归属快照。诊断表及现有测试入口同步。审查中将“旧构造兼容”误认为无参构造的判断已撤回，最终仅澄清普通有参构造的兼容范围。

三篇候选经独立审阅通过，保留 37 个原代码块、原锚点及必要条件，新增一个按实际 QueryContext 编译条件并计数的片段。片段逐字提取后仅补最小声明包装，使用现有 target/classes 和本地依赖，以 JDK 25 javac 编译通过；没有运行片段、Maven、H2 或真实数据库。三篇文档的 78 个本地及跨仓映射链接／锚点、差异空白和来源／隐私标记检查通过。限定三文件应用后指纹与审过版本一致，54 个相关非文档源码／配置文件未漂移，Git 暂存状态未变。

证据位于 `/private/tmp/wind-mybatis-reconciliation-20261209/`：`source-coverage.md` 逐项记录来源去向及旧消费者内容处置，专项契约与指纹记录当前实现，`compile/receipt.md` 说明编译范围，`acceptance-review.md`、`applied.json` 和 `final-check.json` 记录验收及落地。未修改源码、POM、权限规则或业务数据，也未提交或推送。后续对账进入 Trace／日志及脱敏来源，先核其当前基线；已排除文章不恢复。


### 2026-12-09：5-Q Trace／日志与脱敏来源差异对账

完整读取六篇来源，共 20 个代码／配置块、三张表、三张图和九个参考书签。两张 Trace PNG 已视觉核对；脱敏 SVG 读取原 XML 及嵌入图模型，核对全部文字与 15 条关系，没有将源模型解析记作栅格视觉审阅。未发现未读的加密块或附件。来源中的概念、使用条件和可用示例按当前实现承接；旧 API、过时 XML 和示意图错误不作为当前契约复制。

`guides/request-tracing.md` 补齐父子与兄弟 span、Servlet 重新分派、原生 MDC 的线程边界及异步快照时机，修复测试链接。明确请求头仅传 traceId，普通方法调用不自动建 span，日志关联不等于已经提供采样、耗时和导出器。源码仍保留已弃用、包内可见的 ThreadLocal 实现，本轮据当前文件说明，没有沿用旧记录中“已删除”的判断。

`guides/kafka-logging.md` 补齐 JSON 字段、Producer 参数、应用／中间件文件路由、异步队列及 key 策略。Kafka 地址与最终 topic 继续使用 JVM 启动参数；分别说明 XML 读取已加载 Environment 和 Java 缺值补取的时机。脱敏失败按转换器、对象打印器与反射分支区分，避免把所有失败写成同一种回退。九个原有参考入口保留其用途，不把旧文中的依赖或配置当成 Wind 当前方案。

新增 `guides/data-masking.md` 承接独立的字符串、JSON、Map 和 DTO 处理任务，说明替换策略、手动／注解规则、原地修改与复制，以及容器、路径和异常的实际范围。明确裸 `@Sensitive` 默认不隐藏值，字段注解无需空类标记，`MapObjectMasker` 以 Map 为根。HTTP、日志、开发规范和两处导航只补必要接线及互链，不重复铺开通用规则。

三位独立审阅者分别核对 Trace／脱敏、日志契约及静态链接与保全。审查发现的 Map 根类型歧义与失败输出泛化均已修正。三个新 Java 示例按文中代码提取，已用 JDK 25 与本机 target/classes 编译通过；本轮没有运行示例、测试、服务或 Kafka，也没有把本地 target 与当前源码的等同性当作已证明。源码结论另由只读核对支持。

本批限定七份公开文档和本迁移记录，公开正文没有语雀依赖，保留此前已有内容及不相关改动。来源、配图、代码块、契约、编译凭据与独立审阅记录位于 `/private/tmp/wind-trace-logging-reconciliation-20261209/`；落地指纹与最终检查见该目录验证记录。没有修改源码、POM、运行配置或 Git 暂存区。后续优先对账 Quick Start、项目介绍、Features 与配置中心四篇入口来源；未读的故障记录和此前受限嵌入内容仍单独保留，不据本批验收关闭全部迁移。


### 2026-12-09：5-R 入门、能力入口与配置中心来源差异对账

完整读取 Quick Start、项目介绍、Features 与配置中心四篇原文，共 43 个代码／配置块、12 张表和一张 IDEA 截图。读者操作、配置字段与概念逐项核对到现有专题，来源专用名称脱敏。原图中的运行配置入口、主类、classpath、profile 和 VM options 已由本地启动指南承接；旧 JDK 8 与私有项目名称不随截图发布。Features 原有四个 NUL 空段不作为内容迁入。

Quick Start 的已有步骤已覆盖主要需求，本轮仅补 Middleware 仓库、已有工程与开发规范入口及背景参考资料。概览和项目导航补工程规范、部署实践与独立脱敏入口；模块参考按当前构件说明异常、表达式及 Javet，保持 Security／Integration 专属正文归属。没有把介绍中的全部示例集中堆入首页，也没有新建 examples 工程。

来源对账发现四项实质遗漏。新增 `guides/application-events.md`，说明普通事件的立即／提交后／异步时机，按当前实现纠正“最后一次去重”为“首次”，并明确回滚残留、嵌套事务、持久事件与宿主恢复职责。Nacos 指南补 Redisson 单节点 YAML、依赖与文件到客户端的过程，按当前 Redisson 4.0.0 与 Spring Data 40 适配核对，不继续推荐旧 35 适配器；MyBatis 的 fetch-size 与本地缓存两项作为可选配置保留，不当作 Wind 默认。DTP 指南补完整通知示例，按当前 1.2.2-x 用 silencePeriod／period／count 替代旧 interval 及次数 threshold，区分公共默认与 Tomcat 专属设置，保留实际兼容和热更新尚未验证的限制。

配置中心原文的自定义 ALIBABA_CLOUD 分组、旧键迁移、全局与提供方配置顺序均有承接。当前解密实现仍在新键为空白时回退 WIND_SAE_KEY，因此修正“已停止读取”的旧结论，说明 JVM 同名值优先及表达式失败的整份文本回退。Kafka broker 与最终 topic 继续使用 JVM 启动参数，未改成依赖后加载的 Nacos APP 配置。

本批八份公开文档分别经过入口／事件和配置契约的独立验收；静态检查复用两份验收中已经通过的结果，合入前另核文件指纹和工作区范围。当前源码、模板和本机固定版本依赖作为依据。原代码块和旧锚点保留，新增 XML／YAML 语法及本地／跨仓映射链接通过。未编译或执行新增事件调用片段，未生成模板、启动 Spring、访问 Redis／Nacos／Kafka、发送告警或进行生产验证。POM 和源码均未修改，Git 暂存区保持进入本轮时的状态。

证据位于 `/private/tmp/wind-entry-reconciliation-20261209/`：`source-inventory.json` 与原文快照记录来源，四组 coverage 及 event-coverage 记录实际去向，专项 evidence、entry-acceptance、config-acceptance、static-aggregate 与最终落地记录限定验证范围。继续保留上批未提交改动。下一入口是尚未读取的 SpringApplicationUtils 故障记录；前端加密块与 Git 文章受限嵌入内容仍待核，不以本批通过宣布全部来源迁移完成，也不恢复用户已排除的查询构建器和升级教程。


### 2026-12-10：文档层面收尾验收

按用户最新要求，本轮只检查文档，不继续历史 Bug 分析，也不重新开展实现审查。用户确认 OSS Secret 加密块保留待核，不影响其他文档交付；只有以后取得允许使用的脱敏内容时才继续该项。SpringApplicationUtils 历史修复记录维持忽略，其他既定排除项不恢复。

两名独立审阅者分别核对阅读结构和静态链接。三仓共 70 份公开 Markdown：Middleware 44、Integration 19、Security 7，包含根 README，排除内部 design 记录。已有工程与新建服务入口、三项目正文归属、阿里云适用条件及新增事件／脱敏主题的导航均通过；没有需要重写、合并或新增的正文。937 个本地与跨仓映射链接及目标锚点有效，356 个代码围栏成对；各仓根 README 均可到达所属公开页，没有孤页。

本轮仅更新迁移台账，公开正文保持进入本轮时的内容，保留三仓已有未提交及暂存改动。静态路径核对不证明远程 main 已同步；141 处外部参考链接未联网验证，未执行文中示例、测试或服务。运行状态、兼容验证及来源加密块仍按已记录边界处理。

证据位于 `/private/tmp/wind-wiki-document-closeout-20261210/`：`navigation-review.md`、`link-review.md` 与 `link-check.json` 记录独立结论，`baseline.json` 和最终检查记录保护既有文档与改动。已纳入且可读取内容的迁移整理在此收口；后续按实际文档变更维护，无须为推进而逐轮重复审查。
