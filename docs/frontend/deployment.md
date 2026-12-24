# 发布前端资源并保留旧页面可用

用户打开页面后，浏览器可能很久不重新获取 HTML。发布新版时，这个旧页面仍会按旧入口中的地址加载异步路由和图片；如果部署同时删掉旧文件，切换路由就会出现 chunk 404。问题并不只来自浏览器缓存，已经运行的旧代码也持有旧资源地址。

平滑发布要同时满足两件事：新访问得到完整的新版本，已打开的页面仍能取得它需要的旧资源。Kubernetes 滚动更新只管理 Pod 的替换，不能单独保证这两件事。

## 先上传资源，再切换入口

静态文件使用内容哈希或不可变版本路径，新旧文件在一段时间内共同保留。先将新版所需资源放到全部实际可访问的位置，验证完整后再发布引用它们的 HTML；HTML、运行时配置和 Service Worker 脚本分别设置更新策略，不与哈希资源混用长缓存。

```text
构建确定版本 → 上传并验证新资源 → 切换 HTML／版本入口 → 验证新访问
                         └─ 保留旧资源，供已打开页面继续加载
```

保留多久由页面最长使用时间、离线策略和回退要求决定，不只看最近发布了几个版本。清理前确认资源仍被哪些入口引用；回退时恢复确定的旧入口及其依赖，不能只换回镜像标签。

不使用阿里云也可以遵循同一顺序：用自己的对象存储、CDN 或静态文件服务器保存版本化资源。若每个 Pod 都从镜像本地提供资源，滚动期间请求可能落到不同版本的 Pod，需要让每个服务节点都能提供仍有效的新旧资源，或把资源请求交给统一的版本存储。会话亲和不是资源完整性的保证。

## 区分两种发布动作

这里介绍的云效实践将 Nginx 容器与前端资源分开发布。它依赖 Kubernetes、Nginx、共享配置卷，以及通过阿里云 OSS CSI 挂载的资源包目录；这些是部署环境提供的设施，不是 Wind Middleware 自动创建的能力。

| 动作 | 输入 | 需要确认的结果 |
| --- | --- | --- |
| 部署 Nginx 容器 | 镜像、命名空间、副本数、站点配置、卷挂载 | 容器、站点及资源目录可用，实际流量能取得入口与资源 |
| 上传并发布前端资源 | 源码提交、构建环境、UI 名称、目标租户和版本包 | 包已上传，目标副本加载了指定版本，新旧访问都通过验证 |

原流程在开发／测试环境使用开发分支，在预发／生产使用主干 `master`。项目采用 `main` 等名称时对应实际主干，并记录确定的提交和产物；不要依靠发布时不断移动的分支名识别版本。[Git 协作与发布记录](../development/git-workflow.md)

**预发和生产运行流水线必须填写运行备注。** 备注说明本次改变、目标环境／租户、源码提交与资源版本；回退时注明目标版本。原运行表单的关键项是代码源、分支或标签、`env`、`tenantName` 和运行备注，这些信息应能对应到实际产物。

| 流水线参数 | 含义 | 示例及限制 |
| --- | --- | --- |
| `env` | 发布环境 | `dev`、`sit`、`pre`、`prod`；需明确映射到目标集群与命名空间 |
| `tenantName` | 资源所属租户目录 | 示例用 `default`；实际合法值由应用维护，新增租户要同步流水线变量和站点配置 |

每套环境分别维护 Nginx 部署，以及运营端、租户端、用户端的资源上传／发布任务。已有流程只有租户端和用户端支持多租户发布，不能据 `tenantName` 参数推定运营端也具备该能力。流水线内部如何构建镜像、传递产物和访问集群，参见[云效构建与部署](../operations/aliyun-devops.md)；资源构建的 UI 选择参见[主题与页面定制](theming.md)。

## 把域名、目录和资源包对应起来

部署环境先约定应用、租户和版本的映射，再将同一身份传给构建与发布环节。下面使用泛化名称说明原目录结构：

```text
OSS 桶内：dev/member-ui/default/member-ui-<version>.tar.gz
                         example/member-ui-<version>.tar.gz
Pod 挂载：/data/oss/dev/member-ui/<tenant>/
站点目录：/usr/share/nginx/html/<tenant>/
域名映射：app.example.com → /usr/share/nginx/html/default
```

资源包必须包含预期的租户顶层目录，才能在解压到 `/usr/share/nginx/html` 后进入对应站点。包的存放目录不会自动限制解压目标；发布前检查包内路径、入口及资源清单，不能仅凭外层文件名判断它属于哪个租户。

Nginx 在 `/etc/nginx/conf.d` 中按 `server_name` 将域名映射到站点目录，默认站点拒绝未匹配域名。域名与目录区分的是静态资源，不代替后端的可信租户身份及授权。`tenantName`、构建时 `UI_NAME` 和目录名可以有明确映射，但它们不是天然相同的值。

## 理解容器内叠加更新的能力与限制

旧容器约定使用 `/entrypoint.sh`，通过 `ENV`、`APP_NAME` 定位 `/data/oss/${ENV}/${APP_NAME}`，将资源解压到 `/usr/share/nginx/html`。它提供三个模式：

| 模式 | 原脚本行为 | 使用时必须看清的结果 |
| --- | --- | --- |
| `start` | 遍历应用下各租户目录，按 `ls -t` 选择最新的 `.tar.gz` 解压 | 新 Pod 只恢复每个租户一个包；若包只含当前版本，旧 chunk 不会被恢复 |
| `update -t <version> -d <tenant>` | 拼接 `<tenant>/<APP_NAME>-<version>.tar.gz` 并解压 | `-t` 是包名中的版本／时间戳部分，**不是完整包路径**；包内目录决定最终落点 |
| `rollback -d <tenant>` | 按修改时间排序，取前两个包中的第二个再解压 | 不等于最近一次成功上线的版本；只有一个包时还会选中同一个包 |

叠加解压不会主动删除未被覆盖的旧文件，因此可能让原 Pod 继续提供旧资源。但它不是原子切换：HTML 与静态文件可能在不同时间被覆盖，多个副本也可能更新到不同进度。Pod 重建只解出最新包时，原先积累的旧资源又会消失。需要可靠保留旧版本时，应让启动恢复流程与资源保留策略一致，或使用统一的不可变资源存储。

旧脚本还有明确的实现缺口：末尾 `case` 缺少 `esac`，原样不能通过 Bash 语法检查；`getopts ':m:t:d:h:'` 将帮助选项也定义为需要参数；`-d` 的默认值只在处理该参数时设置，未传入并不等于获得默认租户。它未完整校验参数、包路径与解压结果，路径也未统一引用，不能作为已经验证可执行的发布脚本。

因此，本页保留接口与行为供维护现有容器时对照，不另提供一份未经集群验证的替代脚本。实际发布实现应选择明确版本、校验包并传播失败，记录每个目标副本的结果；避免按文件修改时间推断上线历史。

已有正确实现的容器，可以由流水线向指定 Pod／容器传递参数。命令结构如下，使用前先确定全部目标副本：

```sh
kubectl --kubeconfig "$kubeconfig_path" -n "$namespace" \
  exec "$pod_name" -c "$container_name" -- \
  /bin/bash /entrypoint.sh -m update -t "$version" -d "$tenant_name"
```

这里 `pod_name` 是 Pod 名称，`container_name` 是其中的容器名。自动化不需要 `-it`；避免通过 `bash -c` 再次拼接输入。命令成功只代表该容器的脚本返回成功，仍需确认全部副本和访问结果。生产发布入口优先使用已维护的流水线，不能把手工操作一个副本当作整站已更新。

## 配置入口与静态资源的缓存

| 对象 | 缓存与路由原则 |
| --- | --- |
| 入口 HTML | 在线访问时向服务器重新验证。将 `index.html` 排除在 Service Worker 预缓存之外，按是否允许回退选择导航策略 |
| 同名更新的运行时公开配置 | 每次使用前重新验证。让 Service Worker 的预缓存和运行时缓存都跳过 `/config.js` |
| 内容哈希／不可变路径的静态文件 | 可以长缓存；相同 URL 的内容不能被后续发布改写 |
| `sw.js` | 保持稳定注册地址并允许更新检查；文件缺失必须返回真实 404，不能返回 SPA 的 HTML |
| SPA 页面路由 | 可以回退到 HTML，但不能把缺失的脚本和样式也返回为 HTML |

原租户站点监听 80，入口顺序为 `index index.html index.htm`；在整个 `location /` 上设置 `expires 10m`，使入口和静态资源都使用十分钟有效期。它还按 Accept 头把回退目标设为 `/index.html` 或 `/null`；`/null` 不是返回码，可能继续触发内部重定向。接入时需要把资源缺失与页面路由分开。

以下是站点配置片段，假设全部带内容哈希的静态资源已放到 `/assets/`。其他产物布局应调整匹配位置，不能把仍会覆盖的同名文件套上 immutable：

```nginx
root /usr/share/nginx/html/default;
index index.html;

location = /index.html {
    add_header Cache-Control "no-cache";
}

location = /config.js {
    try_files $uri =404;
    add_header Cache-Control "no-cache";
}

location = /sw.js {
    try_files $uri =404;
    add_header Cache-Control "no-cache";
}

location /assets/ {
    try_files $uri =404;
    add_header Cache-Control "public, max-age=31536000, immutable";
}

location / {
    try_files $uri $uri/ /index.html;
}
```

把片段放入站点的 `server` 块，检查真实产物中的脚本、字体等 URL 都被相应规则覆盖。Umi 的 `hash: true` 不意味着产物自动位于 `/assets/`。合并 `add_header` 时检查目标 Nginx 版本的继承行为，避免丢掉上层安全响应头。

`no-cache` 要求 HTTP 缓存复用响应前先向服务器验证。Service Worker 可以直接返回自己的缓存。公共页面允许网络超时或离线时显示旧入口，可用 `NetworkFirst`。每次导航都必须验证成功才能展示入口时，改用 `NetworkOnly`，网络不可用时放弃旧页面回退。

同名更新 `/config.js` 时，新旧页面都要能使用更新后的配置。若配置与页面版本必须配套，给配置文件加内容哈希，让各版 HTML 引用并保留各自的文件。发布时按 [Service Worker 验证步骤](service-worker.md#发布和缓存一起验证)检查旧页面第一次普通刷新实际加载的入口和配置版本。

修改 Nginx 配置后，对明确的集群、命名空间、Pod 和容器先执行 `nginx -t`，成功后再 `nginx -s reload`，最后验证站点。旧命令通过 Pod 名包含 `-ui` 批量重载，未固定命名空间且使用交互 TTY，容易遗漏或命中无关目标；应按应用标签和实际副本清单操作。重载配置不等于上传或更新资源包。

## Kubernetes 与共享卷配置参考

以下保留原部署配置的关键字段和值，便于核对现有模板。`${...}` 是流水线渲染占位符，Kubernetes 不会替它们读取 Shell 环境变量。部署前检查渲染结果；公共的镜像和探针流程见[Kubernetes 发布与下线](../operations/kubernetes.md)。

| 配置位置 | 字段与原值 | 作用及限制 |
| --- | --- | --- |
| Deployment 身份 | `apps/v1`；名称 `${APP_NAME}`，命名空间 `${K8S_NAMESPACE}`；标签 `app`、`env` | 应用与环境标签需和 selector、Pod 一致 |
| 副本与更新 | `replicas: ${REPLICAS}`；`maxSurge: 1`、`maxUnavailable: 0` | 允许额外一个 Pod，要求更新期间不主动减少可用副本；不保证静态资源完整 |
| 调度 | 偏好反亲和权重 `60`，按 `app` 匹配，`topologyKey: kubernetes.io/hostname` | 是偏好，不保证分布到不同节点；Pod 另有 `logenable: 'true'` 标签供环境消费 |
| 容器 | 名称 `${APP_NAME}`，镜像 `${IMAGE}`，`imagePullPolicy: IfNotPresent`；命名端口 `http: 80` | 镜像应能唯一定位，不以复用标签证明节点已取得新版 |
| 环境变量 | `APP_NAME`、`ENV`；`TZ=Asia/Shanghai`；`MY_POD_NAME` 来自 `metadata.name` | 供容器脚本与观测使用，前端产物不会据此自动重建 |
| 生命周期 | postStart 执行 `/bin/bash -c '/entrypoint.sh -m start'`；preStop 执行 `/usr/sbin/nginx -s quit` | postStart 与入口进程无先后保证；需要资源准备完成才接流量。quit 只是发起优雅退出，命令返回不等于请求已排空，还需核对后续停止信号和终止宽限 |
| 就绪探针 | TCP 80；初始延迟 `5s`、超时 `1s`、周期 `1s`、失败阈值 `2` | 只证明端口可连接，不证明租户入口和资源已经解压完 |
| 存活探针 | HTTP，端口 `80`，路径 `/healthcheck`；初始延迟 `5s`、超时 `5s`、周期 `30s` | 原健康端点恒定返回 `200 ok!`，不能替代内容就绪检查 |
| Service | `v1`，`${APP_NAME}-svc`，同命名空间；`ClusterIP`，`sessionAffinity: ClientIP`，TCP `80→80` | 原 selector 只有 `app: ${APP_NAME}`；同命名空间应用名须唯一，或补齐一致的环境选择条件 |
| 配置卷 | `${APP_NAME}-config-volume` 引用 `pvc-nas-${ENV}`，挂到 `/etc/nginx/conf.d` | 会覆盖该目录可见内容，卷中必须有需要的站点配置 |
| 资源卷 | `oss-data` 引用 `pvc-oss-${ENV}`，挂到 `/data/oss` | 启动与更新脚本都依赖这个路径 |

变量表中的 `K8S_NAMESPACE` 是命名空间，`APP_NAME` 可为 `member-ui`、`tenant-ui`、`admin-ui`，`ENV` 为环境，`IMAGE` 为镜像；模板还需要 `REPLICAS`。流水线的 `env` 与容器的 `ENV` 应显式映射，不依赖大小写碰巧一致。

生命周期执行顺序与探针结果应按实际镜像验证。[Kubernetes 容器钩子](https://kubernetes.io/docs/concepts/containers/container-lifecycle-hooks/) · [Nginx 停止与重载](https://nginx.org/en/docs/control.html)

共享配置 PVC 使用 `ReadWriteMany`、请求 `1Gi`；原例没有给出存储类及绑定过程，需由环境准备 NAS 或其他满足要求的存储。PVC 的命名空间统一对应应用，不要混用硬编码环境前缀。

OSS 卷保留如下绑定关系：

| 资源 | 配置 |
| --- | --- |
| PV | `pv-oss-${ENV}`，标签 `alicloud-pvname` 为同名；声明容量 `5Gi`、`ReadOnlyMany`、回收策略 `Retain` |
| CSI | 驱动 `ossplugin.csi.alibabacloud.com`，`volumeHandle` 与 PV 名一致；`nodePublishSecretRef` 引用目标命名空间中的 `oss-secret` |
| OSS 参数 | 由环境提供 `bucket`、区域与网络匹配的 `url`，挂载前缀 `path: /`；原挂载参数 `-o umask=022 -o max_stat_cache_size=0 -o allow_other` |
| PVC | `pvc-oss-${ENV}`，应用命名空间，`ReadOnlyMany`、请求 `5Gi`，`selector.matchLabels.alicloud-pvname` 匹配 PV，`storageClassName: ""` 用于静态绑定 |

`ReadOnlyMany` 是卷访问模式，不能代替挂载只读设置或 OSS 权限；`5Gi` 声明也不等于 OSS 桶的硬容量配额。CSI 驱动安装、Secret 的字段与认证方式、网络连通和文件可见性需要按部署环境核对。凭据通过集群的既有凭据管理流程提供，公开模板只保留引用，不写真实值。没有 OSS 时，采用自己存储平台的访问或挂载机制，发布顺序与资源保留要求不变。

卷的声明、绑定与数据访问权限需要分别核对。[Kubernetes 持久卷](https://kubernetes.io/docs/concepts/storage/persistent-volumes/)

## 原 Nginx 公共配置的适用条件

公共配置应结合站点流量与目标 Nginx 版本维护。下列值来自已有配置，保留用于迁移核对，不要求所有前端应用照搬：

| 配置 | 原值及说明 |
| --- | --- |
| 请求体与超时 | `client_max_body_size 1024M`，`client_header_timeout 600`，`client_body_timeout 600`；按实际上传场景与连接约束设置 |
| 信息与请求头 | `server_tokens off`，`server_names_hash_bucket_size 256`，`underscores_in_headers on`；注意各指令允许的配置层级 |
| 安全响应头 | `X-Frame-Options: SAMEORIGIN`；HSTS 为 `max-age=63072000; includeSubdomains; preload`，需确认全站及子域 HTTPS 条件与预加载影响 |
| Cookie | 原 `add_header Set-Cookie "Path=/; HttpOnly; Secure; SameSite=Lax"` 不会给已有 Cookie 批量追加属性；Cookie 应由设置它的服务生成完整名称、值及属性 |
| gzip 基础 | `on`，`gzip_min_length 1k`，`gzip_comp_level 6`，`gzip_buffers 16 64k`，`gzip_http_version 1.1`，`gzip_proxied any`，`gzip_vary on` |
| gzip 静态文件 | `gzip_static on` 依赖对应模块和预压缩文件；不会自行生成 `.gz` 文件 |
| gzip 类型 | `text/plain`、`application/javascript`、`application/x-javascript`、`text/css`、`application/xml`、`text/javascript`、`application/x-httpd-php`、`image/jpeg`、`image/gif`、`image/png`；已压缩图片再压缩通常无收益 |
| 旧客户端排除 | `gzip_disable "MSIE [1-6]\."`；是否保留按实际支持的客户端决定 |

原默认站点监听 IPv4／IPv6 的 `80 default_server`，`server_name _`，普通请求返回 400；`location ~ ^/healthcheck` 使用 `text/html` 返回 `ok!`，记录到 `/var/log/nginx/health_access.log` 的 `main` 格式。复用时应保证 `main` 格式已定义，并限制健康路径到实际需要的范围。默认站点中的静态目录不参与正常业务请求，它不能取代各租户站点的映射。

匹配与响应头配置可对照 [try_files](https://nginx.org/en/docs/http/ngx_http_core_module.html#try_files)、[add_header／expires](https://nginx.org/en/docs/http/ngx_http_headers_module.html)和 [Set-Cookie](https://developer.mozilla.org/en-US/docs/Web/HTTP/Reference/Headers/Set-Cookie)核查。

## 用新旧两种访问验收

发布前保留一个旧页面，发布后让它首次进入尚未加载的异步路由，确认旧 chunk 仍可取得；再用新会话打开入口，确认取得当前版本和正确品牌。随后分别检查全部副本、新建 Pod、实际域名和资源状态码，避免只在某一个 Pod 上验证。

回退验证要用记录中的明确版本，并检查入口、资源、运行时配置以及后端接口兼容性。存在 Service Worker 时，再验证新安装、等待更新、已受控旧页面和离线访问；这部分行为不会由流水线成功状态或 `nginx -t` 代替。

[Service Worker 缓存与更新](service-worker.md) · [主题与页面定制](theming.md) · [返回 Wiki](../README.md)
