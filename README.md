<div align="center">

<img src="assets/app-icon.png" alt="本地网页浏览器图标" width="110">

# 本地网页浏览器

**把网页文件夹导进手机，断网也能照样翻。**

默认不联网 · 导入即离线 · 逐页授权联网 · 无账号无上传 · MIT 开源

[下载 1.0 安装包（APK）](releases/local-web-browser-1.0-release.apk) · [使用说明](app/src/main/assets/builtin/guide/index.html) · [许可证](LICENSE)

</div>

## 它是什么

一个只读本地文件的安卓网页浏览器。把手机里现成的网页文件（一整个文件夹，或者单个 `.html`）导入进来，之后不用联网、不用装插件，就能像浏览普通网站那样在页面之间跳转——相对路径、图片、子文件夹都照旧可用。原文件删了也不影响，导入时已经复制进 App 自己的私有目录。

最低系统：**Android 14（API 34）**，包名 `com.sugardeicing.localserver`。

## 截图

| 首页（两级分组） | 添加文件 | 设置 |
|---|---|---|
| ![首页](docs/screenshot-1-list.jpg) | ![添加文件](docs/screenshot-2-add.jpg) | ![设置](docs/screenshot-3-settings.jpg) |

## 功能

- 首页两级：按分组摆成卡片（自己导入 / 自定义分组 / 示例 / 未分组），点卡片进组，返回键回卡片页
- 顶部搜索所有条目，内置页别名也能命中（输入「教程」「说明书」就有结果）
- 长按条目「放到桌面」：用一个字 + 底色，或从相册挑图做桌面图标
- 整文件夹导入保留全部层级；也能只导入单个 `.html`
- 内置六篇：使用说明 / 导入守则 / 使用守则 / 常见问题 / 排错清单 / 联网示例
- 深色 · 浅色 · 跟随系统三种主题；网页缩放可放开
- 环境自检 8 项；日志最近 1000 条、超 512 KB 自动截断，可导出

## 隐私：默认不联网

申请了 `INTERNET` 权限，但默认一个外部请求都不发。联网开关分两层，都在你手上：

1. 设置 → 网页 →「允许网页联网」：总开关，默认关
2. 阅读页顶部细状态条：「此页未允许联网 · 点此允许」：只放开当前这一页

两个都开，页面请求才真的出网，否则 WebView 里发往外网的请求会被拦成 403。联网只干两件事：检查更新时读一次 GitHub 公开版本号；你在某一页点开允许后，那一页的请求才出网。**没有账号，不上传任何本地文件，不统计，无广告无第三方 SDK。**

页面拿到的自身地址是 `https://localassets.local/`，请求由 App 从本地文件读出交给 WebView，所以相对路径和 `fetch` 写起来跟普通站点一样。给页面用的取数接口：

```js
window.LocalNet.fetchJson("https://example.com/api.json", "onData");
function onData(data) {
  if (data.error) { /* NET_DISABLED / TIMEOUT / ... */ } else { /* data 就是那个 JSON */ }
}
```

只认 https，10 秒超时，响应上限 512 KB。错误码：`NET_DISABLED`、`NOT_HTTPS`、`BAD_REQUEST`、`TIMEOUT`、`TOO_LARGE`、`HTTP_ERROR`（带 `status`）、`NETWORK_ERROR`、`BAD_JSON`（带 `body`）。

## 下载与安装

直接下载 [1.0 release APK](releases/local-web-browser-1.0-release.apk) 传到手机安装即可（Android 14+）。签名沿用历史发布签名，可与旧版/调试版共存。

## 编译

需要 JDK 17 与 Android SDK 35：

```
gradle assembleRelease
```

产物在 `app/build/outputs/apk/release/`。签名信息不写进仓库：在根目录 `local.properties`（已被 `.gitignore` 忽略）里填 `RELEASE_STORE_FILE` / `RELEASE_STORE_PASSWORD` / `RELEASE_KEY_ALIAS` / `RELEASE_KEY_PASSWORD`，或用同名环境变量。没配密钥时 release 会退回调试签名，仅供本机测试，**不可用于发布**。

## 目录

```
app/src/main/java/com/sugardeicing/localserver/   源码
app/src/main/assets/builtin/                      内置页面六篇
app/src/main/res/                                 布局、颜色、图标
design/                                           界面设计稿（HTML）
docs/                                             文档与截图
releases/                                         安装包
assets/                                           展示用图标
```

## 许可

MIT，见 [LICENSE](LICENSE)。
