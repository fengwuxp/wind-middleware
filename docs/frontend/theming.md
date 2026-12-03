# 为不同品牌组织前端主题与页面

同一套业务服务可以对应不同品牌的颜色、图片和页面布局。先把差异分清：颜色与字体放进主题变量，Logo 和站点名称由应用提供品牌配置，只有结构确实不同的页面才单独实现。这样新增一种 UI 时，登录、查询等共用业务流程仍由同一处维护。

本文面向采用 Umi／React 的前端工程，整理构建时选择 UI 的接线方式。Wind Middleware 不提供这些前端目录或自动装配。示例中的 `default`、`example` 是 UI 名称；UI 选择不承担租户身份识别、权限判断或数据隔离。

## 先确定哪些差异在构建时固定

| 差异 | 放置方式 | 生效时机 |
| --- | --- | --- |
| 菜单颜色、主色、字体大小、行高等 | 每种 UI 的主题配置 | Less 方案通常在编译时生效；组件库支持的运行时主题另走其 API |
| 主题随附图片、专有页面与组件 | 对应 UI 目录，并经统一入口选择 | 本文在开发服务器启动或构建时选择 |
| Logo、站点名称等品牌资料 | 服务端返回的应用配置，前端统一读取 | 获取配置后更新；首次加载可先显示应用默认值 |
| 查询、提交与错误处理 | 共用业务控制层 | 不随配色或布局复制 |

`UI_NAME=example` 表示本次构建选择 example。把构建产物部署后，再修改服务器进程环境变量，不会改变已经生成的 JavaScript。一个产物需要随登录租户即时换肤时，必须另行提供运行时配置与切换流程；不能将本文的构建变量当作该能力。

## 让构建配置与页面使用同一份注册表

配置只保存前后端构建环境都能读取的普通值，不在其中直接访问 `window` 或 `process.env`。环境变量在构建入口读取，再把选定名称传给浏览器：

```text
config/
  config.ts             Umi 配置，使用选定主题并注入 UI_NAME
  ui.ts                 读取构建环境，确定本次 UI
ui/
  default/
    images/             随主题打包的图片
    theme.ts            主题变量
    index.ts            导出这一种 UI 的配置
  example/
    images/
    theme.ts
    index.ts
  index.ts              全部 UI 的纯配置注册表
src/
  ui/variables.ts       浏览器使用的统一配置入口
  typings.d.ts          构建常量的类型声明
  pages/Login/
    default/index.tsx
    example/index.tsx
    index.tsx           页面选择入口
```

组件也可按 `src/pages/Login/components/example/`、`components/demo/` 划分定制实现，再由 `components/index.ts` 统一导出。只需要不同颜色时，直接调整主题即可，不必复制整页。

以 Less 主题为例，`ui/example/theme.ts` 可以导出：

```ts
export default {
  'menu-bg': '#fff',
  'menu-color': '#666',
  'primary-color': '#1890ff',
};
```

这些键对应 Less 的 `@menu-bg`、`@menu-color`、`@primary-color`。自定义变量要在样式中实际引用；仅登记变量不会自动改变所有组件。`ui/example/index.ts` 导出这一种 UI 的完整配置：

```ts
import theme from './theme';

export default { theme };
```

`default` 目录提供同样的导出结构。注册表 `ui/index.ts` 同时导出集合和查询方法，构建端与浏览器共用：

```ts
import defaultUi from './default';
import exampleUi from './example';

export type UiConfig = { theme: Record<string, string> };

export const UiConfigs: Record<string, UiConfig> = {
  default: defaultUi,
  example: exampleUi,
};

export function getUiConfig(name: string): UiConfig {
  if (!Object.prototype.hasOwnProperty.call(UiConfigs, name)) {
    throw new Error(`Unknown UI_NAME: ${name}`);
  }
  return UiConfigs[name];
}
```

新增 UI 时补目录和注册项。名称拼错应在构建时暴露，不能静默落到另一品牌；下面只在未设置或空字符串时选择 `default`。

`config/ui.ts` 在 Node.js 构建进程中读取环境变量：

```ts
import { getUiConfig } from '../ui';

export const UI_NAME = process.env.UI_NAME || 'default';
export const UIConfig = getUiConfig(UI_NAME);
```

把以下字段合入已有 `config/config.ts`，保留工程原有路由和插件：

```ts
import { defineConfig } from '@umijs/max';
import { UI_NAME, UIConfig } from './ui';

export default defineConfig({
  theme: UIConfig.theme,
  define: { UI_NAME },
});
```

Umi 的 `theme` 是 Less 变量配置；`define` 将公开常量替换进浏览器代码，并非让浏览器访问部署机器的环境变量。若已有 `define.ts` 按 `REACT_APP_ENV` 组织配置，应将 `UI_NAME` 合并进每个实际使用的环境，避免只在 dev 注入而生产构建缺值。密钥、内部凭据不能放进 `define`。[Umi 配置](https://umijs.org/docs/api/config)

在没有 import／export 的 `src/typings.d.ts` 中声明 `declare const UI_NAME: string;`，代替用 `@ts-ignore` 隐藏缺失声明；若文件本身是模块，则放进 `declare global`。类型声明本身不会产生运行时值，仍需要上面的 `define`，也不要再手工给 define 中的字符串做一次 `JSON.stringify`，Umi 会负责序列化。

`src/ui/variables.ts` 作为页面的统一入口：

```ts
import { getUiConfig } from '../../ui';

export const CURRENT_UI_NAME = UI_NAME;
export const UIConfig = getUiConfig(CURRENT_UI_NAME);
```

旧工程中可能把选择变量叫 `TENANT` 或 `TENANT_NAME`，把集合叫 `TenantConfigs`、主题字段叫 `ThemeVariables`，或把入口文件叫 `UiVariables`。迁入这套写法时，分别对齐到 `UI_NAME`、`UiConfigs`、`theme` 和 `src/ui/variables.ts`，同时更新导入处；不要混用三套名称，也不要从未导出的集合读取具名导入。

## 区分组件库的主题接口

上述 `theme` 接线适用于工程实际采用的 Less 样式。旧 Ant Design 4 工程还可能配置 `'root-entry-name': 'variable'`，配合该版本的 CSS 变量主题与 `ConfigProvider.config`；这条实验路线从 4.17.0-alpha.0 开始提供，须使用对应样式入口。只用静态主题时走相应的普通样式入口。这个选项不能直接替代 Ant Design 5 及之后版本的 `ConfigProvider theme.token`。

升级组件库时先核对版本和样式入口。主色、字体等需要映射到新版 Token，应用自有 Less 变量仍需保留自己的引用；`theme` 中的一项 Less 变量不等于新版组件库已经消费了它。[Ant Design 4 动态主题](https://4x.ant.design/docs/react/customize-theme-variable-cn) · [Ant Design 主题定制](https://ant.design/docs/react/customize-theme-cn)

## 页面定制只分开真正不同的展示

一种做法是每种 UI 提供页面，由入口统一选择。下面的两个页面已有相同的 Props 契约，并各自默认导出组件：

```tsx
import DefaultLogin from './default';
import ExampleLogin from './example';
import { CURRENT_UI_NAME } from '../../ui/variables';

const loginViews = { default: DefaultLogin, example: ExampleLogin };

if (!Object.prototype.hasOwnProperty.call(loginViews, CURRENT_UI_NAME)) {
  throw new Error(`No login page for UI_NAME: ${CURRENT_UI_NAME}`);
}

export default loginViews[CURRENT_UI_NAME as keyof typeof loginViews];
```

这里的导入位置以 `src/pages/Login/index.tsx` 为准。配置注册项和页面映射都要包含所需 UI；若项目约定共用默认页，应明确填写映射，避免把漏实现误认成回退策略。

旧写法使用顶层 `await import(\`./${TENANT_NAME}\`)`：默认导出要取模块的 `.default`；具名导出 `LoginView` 则取模块的 `.LoginView`，二者不能互换。它依赖构建器支持顶层 await、能枚举动态路径，并正确注入选择变量。上面的显式映射更容易核查候选页面；需要拆包时再按项目构建器使用显式动态导入。静态注册和选择并不保证其他 UI 的代码或图片不会进入产物，产物隔离需要单独检查。

另一种做法适合业务相同、布局不同的列表：控制组件负责查询、加载状态、失败处理和数据，展示组件接收数据与回调。展示扩展点可用 `renderHeader`、`renderItems`：控制组件调用 `renderHeader()`，再对结果逐项调用 `renderItems(item)`。列表项应提供稳定 key，异步查询要处理失败及页面退出后的结果；切换皮肤无需复制查询请求与提交逻辑。

品牌资料也应从统一入口使用。服务端返回 Logo、LogoText 和 SiteName 后，通过应用已有的运行时布局入口设置 `title`，在 `menuHeaderRender` 中按 `collapsed` 选择展示：折叠菜单只显示 Logo，展开时同时显示文字图；加载失败时保留明确的默认展示。旧样式例用 38px Logo、18px 高文字图、8px 左间距和 10px 上间距，这些是布局示例值，需按实际设计调整。构建期的 `title` 只能提供初始标题，不会自动跟随服务端返回值变化。

## 启动与构建使用同一个 UI 名称

在已安装 `cross-env` 和 Umi Max 的工程中，可在 `package.json` 使用以下开发命令：

```json
{
  "scripts": {
    "start:dev": "cross-env REACT_APP_ENV=dev UI_NAME=example MOCK=none max dev"
  }
}
```

`UI_NAME` 是本文的应用约定；`REACT_APP_ENV` 由工程代码选择代理或常量，`MOCK` 的效果取决于工程的 mock 接线。旧命令还写了 `UMI_ENV=dev`；当前 Umi 将 dev、prod、test 留作环境配置名称，不允许这样设置，因此上例已去掉。只有确需加载如 `config.staging.ts` 的自定义配置时才使用 `UMI_ENV=staging`，它不代替前两个应用变量。[Umi 环境变量](https://umijs.org/docs/guides/env-variables)

发布构建也要给实际构建命令传入相同的 `UI_NAME`，并检查该环境的 define 合并结果；`max dev` 启动成功不代表发布构建已经验证。

增加一种 UI 后，至少确认：不传值时得到 default，传 example 时主题和页面一致，未知值在构建入口报错；刷新页面仍保留相同 UI，品牌接口成功和失败都有合理展示。检查最终产物中的常量、样式与图片，而不是只查看 Node 进程里的环境变量。

## 旧完整配置中各项设置的用途

已有工程可能在同一个 `config.ts` 中包含下列配置。它们并非多皮肤的共同前提；接入时保留自己的有效配置，先核对已安装的 Umi、插件及组件库版本。

| 设置与原示例值 | 用途与接入时的区别 |
| --- | --- |
| `esbuildMinifyIIFE: true`、`hash: true`、`routes` | 压缩选项、产物哈希名称与路由表；哈希名称本身不保证平滑发布或缓存刷新 |
| `theme`、`title` | 原例从选定 UI 读取 `ThemeVariables` 与 `SiteName`；分别对应主题变量与构建默认标题 |
| `ignoreMomentLocale: true`、`fastRefresh: true` | Moment locale 体积选项与开发时快速刷新，不是皮肤选择开关 |
| `proxy[REACT_APP_ENV]` | 开发代理只对开发服务器生效；发布后由实际网关或服务地址处理 |
| `model: {}`、`initialState: {}`、`access: {}` | 数据模型、初始状态及前端权限展示；`access` 使用初始状态，不能代替后端授权 |
| `layout: { locale: true, ...defaultSettings }` | 布局默认值和菜单国际化；后展开的 defaultSettings 可以覆盖前面的值 |
| `moment2dayjs: { preset: 'antd', plugins: ['duration'] }` | 旧工程的日期库替换配置，应确认插件存在及业务使用的日期 API |
| `locale: { default: 'zh-CN', antd: true, baseNavigator: true }` | 默认语言、组件库语言及浏览器语言选择；这是旧例数值，按实际插件配置核对语言标识 |
| `antd: {}`、`request: {}`、`presets: ['umi-presets-pro']` | 组件库、请求能力及 Pro 预设；是否需要它们由应用决定 |
| `headScripts: [{ src: '/scripts/loading.js', async: true }]` | 加载已有启动展示脚本；文件要实际存在，也不能保证消除所有白屏 |
| `mfsu: { strategy: 'normal' }`、`requestRecord: {}` | 旧工程的依赖构建与请求记录插件设置；确认插件和版本后再使用 |
| `define[REACT_APP_ENV]` | 按应用环境合并公开常量，每个部署环境都要包含本次 UI 名称 |
| `chainWebpack` 中 `experiments({ topLevelAwait: true })` | 旧动态页面导入依赖的 Webpack 能力；不用顶层 await 的页面映射不需要因此增加它 |

原 OpenAPI 设置以 `@umijs/max` 的 `request` 作为生成客户端的请求入口，从应用自己的 `/v3/api-docs` 获取 schema，输出项目名为 `newApi`，`mock: false`；`customClassName` 把名称首字母转为大写。实际 schema 地址由接入者提供，不复用其他业务环境。回调参数使用插件要求的类型或明确的字符串类型，避免照搬 `any` 和 `@ts-ignore`。

原 PostCSS 示例使用 `postcss-px-to-viewport`，参数为 `unitToConvert: 'px'`、`viewportWidth: 1440`、`unitPrecision: 6`、`propList: ['*']`、`minPixelValue: 1`、`mediaQuery: true`、`replace: true`、`exclude: [/node_modules/]`、`landscape: false`。其中把 `viewportUnit`、`fontViewportUnit` 都写成了 `rem`。该工具仍按像素值除以视口宽度再乘 100 计算，只把单位后缀换成 rem，不会按根字号换算，因此不能作为正确的 rem 适配方案。需要 rem 时应另核所选工具及根字号策略。原例还留有未启用的 `viewportHeight: 1080`、`selectorBlackList: ['wrap']` 注释，不属于生效配置。主题定制本身无需引入像素换算插件。[插件实现与配置](https://github.com/evrone/postcss-px-to-viewport)

[前端开发规范](conventions.md) · [返回 Wiki](../README.md)
