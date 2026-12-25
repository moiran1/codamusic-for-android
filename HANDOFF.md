# HANDOFF.md — 当前交接状态

> 本文档随版本演进更新，长期规范见 [AGENTS.md](AGENTS.md)。

## 1. 当前基线
- **仓库**：https://github.com/moiran1/codamusic-for-android
- **分支**：`main`
- **当前版本**：`v0.1.0`（`versionCode: 10000`, `versionName: "0.1.0"`）
- **代码基线提交**：`41e7952`（修复未配置 GitHub Secrets 时签名密钥空环境变量回退默认值）
- **状态**：Milestone 1 首个可安装签名 APK 已构建并发布，Push CI 与 Release CI 均通过。

## 2. CI 与发布记录
- **Push CI (`41e7952`)**：Run [`51775092748`](https://github.com/moiran1/codamusic-for-android/actions/runs/51775092748) — `success`（`JVM Unit Tests` 1m13s，`Build Signed Release APK` 2m26s）。
- **Release CI (`v0.1.0`)**：Run [`51775655155`](https://github.com/moiran1/codamusic-for-android/actions/runs/51775655155) — 已上传签名 APK 至 GitHub Release。
- **Release 页面**：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.1.0
- **APK 产物**：`codamusic-for-android.apk`（`49,902,128` 字节 / 约 47.6 MB，`sha256:944b2ea51cdeba3beb1156be7398cb290b8ef94a1d19fd26f971908b802d1627`）。
- **前置修复记录**：
  - `2efbed9`：在 `settings.gradle.kts` 前置 Google Maven Central 镜像，解决 GitHub Actions 上 Maven Central `429`。
  - `5d56aa6`：修复 `ScriptPlatform.kt`、`WebViewSandboxHost.kt`、`WebLoginDialog.kt`、`StatsScreen.kt` 3 处 Kotlin 编译错误。
  - `41e7952`：修复 `app/build.gradle.kts` 中 `System.getenv(...)` 返回空字符串时未回退默认签名参数导致 `:app:packageRelease` 失败。

## 3. Milestone 1 已实现能力
- **原生工程与发布流**：Kotlin + Jetpack Compose + Media3 (ExoPlayer)，`com.coda.android`，`minSdk = 28`，`compileSdk/targetSdk = 35`，GitHub Actions 自动单测 + 签名 APK 发布。
- **单离屏 `WebView` + 多 `<iframe>` 隔离沙箱**：直接复用鸿蒙版 `sandbox.html`、`plugin_preload.js`、`lx_preload.js`，支持 `.codaplugin` 平台插件（ZIP 解包、远程源索引安装、权限审核）与洛雪 2.0 自定义音源 `.js`。
- **加解密与网络桥接**：完整移植 QMC（map/rc4/TEA）、汽水（`play_auth` + AES-128-CTR）、KRC / QRC / LRCX 歌词解密、音频容器嗅探及 JVM 原生加密桥接。
- **Media3 播放内核**：`SimpleCache` + `CacheDataSource` 实现真·边播边缓（零双倍流量、拖动毫秒级响应），`MediaSessionService` 锁屏/蓝牙/前台通知控制、跨源自动换源与 `LyricClock`（缓冲期自动停止外推）。
- **全套 Compose UI（对齐鸿蒙 `v0.8.4`）**：
  - 6 项一级导航响应式壳（平板横屏 `>= 840dp` 悬浮双胶囊 + 经典左侧栏开关；竖屏 / 平板竖屏 `< 840dp` `56dp` 底栏 + 迷你条零重叠抬升）；
  - 统一 `CodaSearchBar`（`42dp` 主搜索 / `34dp` 页内筛选）、全站居中弹窗与 100% 不透明整页滑入/滑出叠层；
  - 首页聚合发现、为你推荐、聚合搜索、音乐库（本地喜欢/歌单 + 5 大子页）、听歌统计（宽屏双栏）、设置（5 大分组子页）、统一详情页、全屏播放页（流光背景、黑胶、竖屏点击封面/胶片切歌词、`33ms` 逐字歌词）。

## 4. 下一步（Milestone 2 候选）
- 真机联调测试：导入常用 `.codaplugin` 与洛雪 `.js` 脚本，验证多平台搜索、登录、解密播放、歌词同步、拖动及后台锁屏表现。
- 离线下载管理（真·落盘文件管理、断点续传、空间统计与导入导出）。
- 为你推荐漫游续播与更细粒度数据源/歌单筛选同步。
- 桌面小组件（Widget）、系统通知样式细化与更多平板横竖屏边距精修。
- 正式签名 Keystore Secrets 配置（`ANDROID_KEYSTORE_BASE64`、`CODA_STORE_PASSWORD`、`CODA_KEY_ALIAS`、`CODA_KEY_PASSWORD`）以支持长期无缝覆盖安装升级。
