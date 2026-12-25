# Coda Music for Android

基于 **Kotlin + Jetpack Compose + Media3 (ExoPlayer)** 的原生 Android 音乐客户端，完整沿用 `codamusic-for-harmony` (`v0.8.4`) 设计语言，并 100% 兼容 `.codaplugin` 平台插件与洛雪自定义音源脚本（单离屏 `WebView` + 多 `<iframe>` 隔离沙箱）。

## 核心特性（v0.1.0 · Milestone 1）
- **真·边播边缓（零双倍流量）**：Media3 `ExoPlayer` + `SimpleCache` / `CacheDataSource`，同一条网络流边播边落盘，随机拖动毫秒级响应。
- **完整插件与洛雪音源兼容**：直接复用 `sandbox.html`、`plugin_preload.js`、`lx_preload.js` 与 QMC / QRC / KRC / LRCX / 汽水解密引擎。
- **一致性设计语言**：
  - 平板横屏（`>= 840dp`）全宽悬浮双胶囊底栏（左 6 项导航随层级自动隐显，右固定 `420dp` 迷你播控条）+ 经典左侧栏开关；
  - 竖屏 / 平板竖屏（`< 840dp`）`56dp` 底部导航栏 + 迷你条外层抬升 `64dp` / `16dp` 零像素重叠；
  - 全站统一 `CodaSearchBar` 全胶囊（`42dp` 主搜索 / `34dp` 页内筛选）；
  - 二级页 / 详情页 / 播放页统一采用「底层常驻 + 上层 100% 不透明整页滑入/滑出」；
  - 6 套主题配色、深空流光播放页、黑胶模式、竖屏点击封面/胶片切换歌词页、`33ms` 逐字歌词插值时钟（缓冲期自动停外推）。
- **后台与系统媒控**：Media3 `MediaSessionService` 前台通知、锁屏/蓝牙媒控、音频焦点打断与耳机拔出暂停。

## 构建与发布
本仓库通过 GitHub Actions 自动执行 JVM 单元测试并构建可安装签名 APK（`.github/workflows/build-apk.yml`）。

## 开源协议
AGPL-3.0-or-later
