# 本地网页浏览器

一个只读本地文件的安卓网页浏览器。把手机里的网页文件夹导入进来，离线也能翻，页面之间的跳转、图片、子文件夹都照旧可用。

- 默认不联网：申请了 `INTERNET` 权限，但默认一个外部请求都不发——总开关默认关，具体页面还要你单独允许。
- 联网只干两件事：「检查更新」读一次 GitHub 的公开版本号；你在某一页点开允许后，那一页的请求才真的出网。
- 只读本地：导入时把文件复制进应用私有目录，原文件删了也不影响。
- 不搜索、不上传、无账号。

最低系统：Android 14（API 34）。包名 `com.sugardeicing.localserver`。

## 功能

- 首页列出已导入的站点与单独导入的文件，点进去直接看
- 首页是两级的：一级按分组摆成卡片（自己导入 / 自定义分组 / 示例 / 未分组），点卡片进组；返回键回卡片页
- 首页顶部能搜所有条目（名字加内置页的别名，输入「教程」「说明书」也能命中）
- 长按条目可以「放到桌面」，做一个指向这一页的桌面图标：图标可以用一个字 + 底色，也能从相册里挑一张图（居中裁方、存进 App 私有目录）
- 支持整文件夹导入（保留目录层级与子文件夹）
- 内置六篇：五篇说明书（使用说明、导入守则、使用守则、常见问题、排错清单）+ 一个联网示例
- 设置里「获取更新」：显示当前版本、一键复制仓库地址；点「检查更新」会读 GitHub 的 `releases/latest` 拿最新 tag，连不上就照实说「查不到（网络问题）」
- 深色 / 浅色 / 跟随系统三种主题
- 网页默认锁死缩放，可在设置里放开
- 环境自检：启动时可查 8 项运行环境
- 日志：最近 1000 条，超过 512 KB 自动截断，可导出

## 联网

页面默认不能联网，开关分两层，都在你手上：

- 设置 → 网页 → 「允许网页联网」：总开关，默认关
- 阅读页顶部那条细状态条：「此页未允许联网 · 点此允许」。点一下只放开当前这一页（内置页按目录、导入站点按站点、单独导入的文件统一算一类）

两个都开，页面的请求才真的出网；否则 WebView 里发往外网的请求会被拦成 403，一个字节都不出去。

页面拿到的自身地址是 `https://localassets.local/`，请求由 App 从本地文件读出来交给 WebView。所以页面里的相对路径、`fetch` 写起来和普通站点一样，不用再绕 `file://`。

给页面用的取数接口（自己不依赖 CORS）：

```js
window.LocalNet.fetchJson("https://example.com/api.json", "onData");
function onData(data) {
  if (data.error) { /* NET_DISABLED / TIMEOUT / ... */ } else { /* data 就是那个 JSON */ }
}
```

只认 https，10 秒超时，响应上限 512 KB。错误码：`NET_DISABLED`（本页未允许联网）、`NOT_HTTPS`、`BAD_REQUEST`、`TIMEOUT`、`TOO_LARGE`、`HTTP_ERROR`（带 `status`）、`NETWORK_ERROR`、`BAD_JSON`（带 `body`）。

## 编译

需要 JDK 17 与 Android SDK 35。

```
gradle assembleRelease
```

产物在 `app/build/outputs/apk/release/`。

签名信息不写进仓库：在根目录 `local.properties`（已被 `.gitignore` 忽略）里填
`RELEASE_STORE_FILE` / `RELEASE_STORE_PASSWORD` / `RELEASE_KEY_ALIAS` / `RELEASE_KEY_PASSWORD`，
或用同名环境变量。没有配置密钥时 release 会退回调试签名，仅供本机测试，**不可用于发布**。

## 目录

```
app/src/main/java/com/sugardeicing/localserver/   源码
app/src/main/assets/builtin/                      内置页面六篇（guide / rules-import / rules-use / faq / troubleshoot / net-demo）
app/src/main/res/                                  布局、颜色、图标
```

## 许可

MIT，见 LICENSE。
