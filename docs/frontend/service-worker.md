# 用 Service Worker 缓存页面与资源

Service Worker 在浏览器中拦截受控页面的请求，按规则从网络或缓存取得响应。它可以改善重复访问和部分离线体验，但不能代替服务器保留旧版本资源：首次访问、缓存未命中或条目被清除时，浏览器仍要从服务器获取文件。解决旧页面请求旧 chunk 的问题，需要同时安排[资源发布与保留](deployment.md)。

本文展示 Umi 使用 webpack 时，通过 Workbox `GenerateSW` 生成 worker，再由浏览器注册的接线。它不是 Wind Middleware 自动启用的能力；采用 Vite 或其他构建器时，不能直接套用 `chainWebpack`。

## 先决定哪些内容可以缓存

下面的配置缓存公共导航页面、JS／CSS 和图片／字体，未设置业务 API 缓存规则。将入口 `index.html` 排除在预缓存之外，让导航请求优先走网络。对同名更新的运行时配置 `/config.js`，既要从 `GenerateSW` 的预缓存清单排除，也要让它先于通用 JS 规则走网络。只改其中一处，浏览器仍可能先读到旧配置。

这套配置适合已经确认可缓存的公共页面和静态资源。导航响应可能包含当前用户的私人 HTML，即使 HTTP 状态为 200，也不表示可以安全共享或离线保存。浏览器 Cache API 不会自动按 HTTP `Cache-Control: no-store` 排除这些写入；含私密内容的页面应从预缓存和运行时规则中明确排除，或另行设计并验证缓存边界，不能直接照搬宽泛的导航匹配。[Cache API](https://developer.mozilla.org/en-US/docs/Web/API/Cache)

缓存通常按请求 URL 等条件匹配，不会因为切换登录账号或租户就自动分区。相同 URL 返回不同用户内容时，需要应用明确处理；不要把登录态、权限和后端数据隔离交给缓存名称承担。

## 在 webpack 构建中生成 worker

项目需有与当前 Umi、webpack 和 Node.js 环境匹配的 `workbox-webpack-plugin`。先核对应用实际使用的构建器和锁定版本，避免重复启用另一套 PWA 插件来生成相同文件。出现 webpack 导入或插件实例不匹配错误时，应核对 Umi 实际加载的 webpack 与插件依赖，不能只补装一个不同版本的 webpack 就认为问题已解决。

将下面的 `chainWebpack` 合入应用现有构建配置，例如 `config/config.js`，保留原有配置字段。示例使用 JavaScript，不包含未导入的 TypeScript 回调类型；它沿用支持 `require` 的 Umi 配置加载方式。应用若采用其他模块加载方式，应按该版本调整导入。

```js
export default {
  chainWebpack(config) {
    const { GenerateSW } = require('workbox-webpack-plugin');

    config.plugin('GenerateSW').use(GenerateSW, [{
      swDest: 'sw.js',
      skipWaiting: true,
      clientsClaim: true,
      cleanupOutdatedCaches: true,
      exclude: [/\.map$/, /^manifest.*\.js$/, /(^|\/)index\.html$/, /(^|\/)config\.js$/],
      runtimeCaching: [
        {
          urlPattern: ({ url }) =>
            url.origin === self.location.origin && url.pathname === '/config.js',
          handler: 'NetworkOnly',
        },
        {
          urlPattern: ({ request }) => request.mode === 'navigate',
          handler: 'NetworkFirst',
          options: {
            cacheName: 'pages',
            networkTimeoutSeconds: 10,
            expiration: {
              maxEntries: 5,
              maxAgeSeconds: 3 * 24 * 60 * 60,
            },
            cacheableResponse: { statuses: [200] },
          },
        },
        {
          urlPattern: /\.(?:js|css)$/,
          handler: 'StaleWhileRevalidate',
          options: {
            cacheName: 'assets-cache',
            expiration: {
              maxEntries: 30,
              maxAgeSeconds: 7 * 24 * 60 * 60,
            },
            cacheableResponse: { statuses: [200] },
          },
        },
        {
          urlPattern: /\.(?:png|jpg|jpeg|svg|gif|webp|woff|woff2|ttf|eot)$/,
          handler: 'CacheFirst',
          options: {
            cacheName: 'image-font-caches',
            expiration: {
              maxEntries: 50,
              maxAgeSeconds: 15 * 24 * 60 * 60,
            },
            cacheableResponse: { statuses: [200] },
          },
        },
      ],
    }]);
  },
};
```

这里的 `skipWaiting: true`、`clientsClaim: true` 保留了自动激活、自动接管的选择。它可能让仍运行旧 JavaScript 的页面，后续请求由新 worker 处理；接入前需要确认应用允许这种版本组合。它们不会自动替换已加载的页面代码，也不保证旧页面安全更新。需要用户确认后更新的应用，应另行设计等待、通知和刷新流程，不能把本例当成那种策略。

运行时规则默认处理 GET 请求，按下表顺序匹配。状态 `[200]` 只限制可写入缓存的响应状态，认证和授权仍由应用负责。

| 匹配对象 | 策略与缓存名 | 容量／时间 | 使用含义 |
| --- | --- | --- | --- |
| 同源 `/config.js`，含带查询参数的请求 | `NetworkOnly` | 不写入 Cache Storage | 跳过后续缓存规则。HTTP 缓存仍按服务器响应头处理，离线时无缓存回退 |
| `request.mode === 'navigate'` | `NetworkFirst`，`pages` | 5 条、3 天，网络等待阈值 10 秒 | 优先网络，符合条件时更新缓存；网络失败或超过阈值时尝试缓存 |
| URL 以 `.js`、`.css` 结尾 | `StaleWhileRevalidate`，`assets-cache` | 30 条、7 天 | 有缓存时先返回缓存，同时请求网络更新；首次没有缓存时仍需网络 |
| URL 以列出的图片／字体扩展名结尾 | `CacheFirst`，`image-font-caches` | 50 条、15 天 | 有可用缓存时优先使用，否则请求网络并尝试缓存 |

入口和同名配置按[站点缓存头](deployment.md#配置入口与静态资源的缓存)设置 `Cache-Control: no-cache`，在线复用 HTTP 缓存前先重新验证。`NetworkFirst` 等待 10 秒仍未收到响应时，可以先返回 `pages` 中的旧页面，网络请求仍会继续。没有可用缓存时仍需等待网络。离线时即使能打开缓存的入口，`/config.js` 也没有离线回退。

如果每次导航都必须成功验证入口，将导航规则的 `handler` 改为 `NetworkOnly`，移除该规则的整个 `options`，仍排除入口预缓存。这样在断网时不会回退到旧 HTML。

数量与过期时间用于限制缓存，清理存在按访问触发的时机，浏览器还可能按配额清除存储；这些值不承诺所有页面和资源始终离线可用。[Workbox 策略](https://developer.chrome.com/docs/workbox/modules/workbox-strategies)

### 预缓存和 URL 匹配会改变实际命中的规则

`GenerateSW` 会生成 worker，并为选中的构建产物建立预缓存清单。Workbox 7 的生成实现先注册预缓存路由，再注册运行时规则，已命中清单的资源通常先走预缓存，不能据上表说“每个 JS 请求都采用 StaleWhileRevalidate”。当前官方配置说明的默认排除规则包含 source map 和部分 manifest 脚本，默认单文件预缓存上限为 2,097,152 字节；版本和自定义配置会影响最终清单，应检查实际构建产物及警告。[GenerateSW 配置](https://developer.chrome.com/docs/workbox/modules/workbox-webpack-plugin)

`exclude` 匹配构建产物名，合并时保留项目原有排除项。运行时的 `url.pathname` 匹配浏览器请求路径。部署到子目录或改用其他配置文件名时，要同时核对这两处和[站点缓存头](deployment.md#配置入口与静态资源的缓存)。若要离线使用与页面配套的配置，可以改用不可变的版本路径，让每版入口引用自己的配置文件。

后两条扩展名正则匹配完整 URL，所以 `/app.js?v=2` 不满足本例的结尾 `$`。普通跨域资源还要求正则从 URL 开头匹配，本例的扩展名正则不会自动缓存所有 CDN 资源。调整规则前先明确允许缓存的来源和 URL 范围。[Workbox 路由匹配](https://developer.chrome.com/docs/workbox/modules/workbox-routing)

`cleanupOutdatedCaches: true` 清理的是旧的、不兼容的 Workbox 预缓存，不会清除所有自定义运行时缓存，也不是退出账号时的用户数据清理方案。同源多个应用如果共用 `pages`、`assets-cache` 等名称，可能使用同一缓存；独立 worker 的作用域不会自动给 Cache Storage 分出独立命名空间。生产接入应按应用归属确定缓存名称与清理范围。

## 注册文件，再确认页面已被控制

构建后把生成的 `sw.js` 及所需 Workbox 资源随同应用产物发布。`swDest` 是产物路径，不会自动把文件部署到网站根目录；服务器需要在约定 URL 返回真实 JavaScript，而不是把缺失文件回退为 `index.html`。

下面将 worker 部署在同源根路径 `/sw.js`。在浏览器入口中执行，例如从 `src/app.js` 引入这段注册逻辑；使用 `src/app.ts` 时也可采用同样流程。不要把它放在服务器渲染或 Node.js 配置阶段运行。

```js
function registerServiceWorker() {
  navigator.serviceWorker.register('/sw.js')
    .then((registration) => {
      console.info('Service Worker 注册成功, scope =', registration.scope);
    })
    .catch((error) => {
      console.error('Service Worker 注册失败', error);
    });
}

if ('serviceWorker' in navigator) {
  if (document.readyState === 'complete') {
    registerServiceWorker();
  } else {
    window.addEventListener('load', registerServiceWorker, { once: true });
  }
}
```

直接等 `load` 的写法在注册代码晚执行时可能错过事件；这里先检查页面是否已经加载完成。成功回调只说明注册获得结果，不证明新 worker 已安装、激活或开始控制当前页面。需要区分以下阶段：

1. 构建生成文件，服务器能在预期地址提供它。
2. 浏览器注册 worker，下载安装所需资源；安装失败仍可能保留旧版本。
3. worker 激活，并在其作用域内控制页面；检查当前 controller 及 `controllerchange`，不要只看注册日志。
4. 后续发布产生新 worker，经历更新过程；页面代码、worker 和缓存内容是否一致需要实际确认。

Service Worker 要求安全上下文，通常是 HTTPS，本地可信开发来源另按浏览器规则处理。注册脚本与页面须同源；`/sw.js` 的默认作用域是 `/`。部署在 `/example/` 下时，应同时选择 `/example/sw.js` 与 `/example/` 的控制范围，并与构建资源路径一致。`Service-Worker-Allowed` 可以允许比脚本目录更宽的范围，但不允许跨 origin，也不应为省事让一个子应用控制其他应用。[注册与 scope](https://developer.mozilla.org/en-US/docs/Web/API/ServiceWorkerContainer/register)

## 发布和缓存一起验证

在允许测试的独立环境中，分别检查首次访问、已有缓存访问、网络慢或断开、从旧版本更新，以及退出账号后切换用户的结果。观察实际命中的 worker、缓存名称和响应来源，同时确认未命中缓存的旧 chunk 仍可从服务器取得；只看到 `sw.js` 或注册成功日志，不代表这条链路完成。

1. 确认新 worker 的预缓存清单没有 `index.html` 和 `config.js`。保留由旧 worker 控制的标签页和已有缓存，发布带可辨认版本值的新入口和配置。
2. 在线访问 `/`、`/index.html` 和实际页面路由。在**第一次普通刷新**时确认哪个 worker 控制页面，检查浏览器是否向服务器请求入口和配置，并核对页面实际使用的版本。不要先清缓存、强制刷新或绕过 worker。新 worker 接管后再复查，并验证仍打开的旧页面能否继续使用。
3. 对已访问的同一页面，分别模拟网络等待超过 10 秒和断网。`NetworkFirst` 有可用缓存时可返回旧入口，`NetworkOnly` 不应返回旧入口。单独检查 `/config.js` 的响应来源，确认断网时没有读到 worker 缓存的配置。

如果网络正常时首次刷新仍用旧入口或旧配置，后续刷新才正确，先前的 worker 可能仍在返回缓存。`skipWaiting`／`clientsClaim` 无法改写已返回的响应。上线前应解决首次访问的版本兼容问题，必要时改用版本化配置。需要清理时只针对本应用拥有的 registration 和缓存，等待异步操作结果，不能遍历注销同源全部 worker 或删除所有缓存。

缓存命中率、离线可用范围和版本兼容都以目标环境结果为准。服务端保留资源解决“旧页面还能否取得旧文件”，Service Worker 决定“浏览器这次采用哪个响应”，两者需要共同设计。

[资源发布与保留](deployment.md) · [前端开发规范](conventions.md) · [返回 Wiki](../README.md)
