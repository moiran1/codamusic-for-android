# HANDOFF.md — 当前交接状态

> 本文档随版本演进更新，长期规范见 [AGENTS.md](AGENTS.md)。

## 1. 当前基线
- **仓库**：https://github.com/moiran1/codamusic-for-android
- **分支**：`main`
- **当前版本**：`v0.4.1`（`versionCode: 40100`, `versionName: "0.4.1"`）
- **代码基线提交**：`03b0ab2`（`v0.4.1` 交互与性能打磨 `9a80782` + 日韩文歌词判定修正 `03b0ab2`）
- **签名状态**：已配置固定 Android Release 签名（GitHub Actions Secrets：`ANDROID_KEYSTORE_BASE64`、`CODA_STORE_PASSWORD`、`CODA_KEY_ALIAS`、`CODA_KEY_PASSWORD`），装过固定签名 `v0.1.2` ~ `v0.4.0` 的设备可直接覆盖升级并保留全部数据。
  - **证书公开指纹**：`SHA256: 8A:78:33:8D:3A:FC:2E:7B:A6:F1:4B:C6:E8:58:0C:21:9E:60:7D:D0:CD:94:E1:E8:FF:58:CA:D8:29:0F:A0:0D`
  - **本地备份路径**：`d:\antiwork\coda-android-keystore\coda-release.jks`（仓库外目录，请妥善留存；密码仅保存在同目录 `keystore-info.txt`，严禁入库或外传）。

## 2. CI 与发布记录
- **Push CI (`03b0ab2`)**：Run [`51804131856`](https://github.com/moiran1/codamusic-for-android/actions/runs/51804131856) — `success`（`JVM Unit Tests` 1m32s，`Build Signed Release APK` 2m54s）。
- **Release CI (`v0.4.1`)**：Run [`51804792937`](https://github.com/moiran1/codamusic-for-android/actions/runs/51804792937) — `success`。
- **Release 页面**：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.4.1
- **APK 产物**：`codamusic-for-android.apk`（`51,577,672` 字节 / 约 49.2 MB，`sha256:09d2340f2b0a31723b7d1af897f702b8dc3dd685e23184f49e04523f90d43169`，固定签名）。
- **历史版本**：
  - `v0.4.0`（`0031d40`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.4.0（固定签名，`51,495,752` 字节）
  - `v0.3.0`（`08a0aac`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.3.0（固定签名，`50,508,612` 字节）
  - `v0.2.0`（`d9f3180`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.2.0（固定签名，`50,164,548` 字节）
  - `v0.1.2`（`fe5d7ba`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.1.2（固定签名，`49,967,940` 字节）
  - `v0.1.1`（`c6d35df`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.1.1（临时签名，`49,918,508` 字节）
  - `v0.1.0`（`41e7952`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.1.0（临时签名，`49,902,128` 字节）

## 3. 本轮变更（v0.4.1）
- **交互与视觉修复**：
  - 新增 `noRippleConsumeModifier()` 无水波纹触摸拦截，挂载至 `NowPlayingSheet`、`DetailScreen`、`LibraryScreen` 与 `SettingsScreen` 二级子页、`CenteredModalContainer` 内层卡片及 `WebLoginDialog`，彻底修复点击空白处穿透误触底层列表。
  - `CodaProgressSlider` 新增精致 `compact` 模式（3dp 超细轨道 + 4.5dp 圆点），全面替换播放页宽屏音量条、播放页歌词缩放条与设置页歌词缩放条，消灭 Material3 默认大竖条滑块。
- **切歌歌词 0 延迟与全站并发极速加载**：
  - `PluginManager` 新增 `lyricsCache` 内存缓存、`looksForeignLyrics`（兼容日文汉字占比高的场景），原平台主歌词回来立刻上屏，外文缺译文仅后台异步补齐；`PlayerController` 在播放 3s 后同步预热下一首歌词。
  - 修复 `restoreAllAsync()` 假并发 Bug，改用 `async + Semaphore(4)` 真并发激活并增量刷新首页。
  - **为你推荐**仅查已登录平台 + 种子 × 平台轮转配对 + `4.5s` 超时 + 首批结果立刻上屏。
  - **首页 / 聚合搜索 / 音乐库 / 推荐设置 / 平台榜 / 歌手详情页 / 跨平台音源回退** 全面改为并发 + `4.5s~5s` 短超时 + 增量渲染（且缓存音乐库平台数据实现切页零刷新）。
- **单元测试**：新增 `looksForeignLyrics_distinguishesChineseAndForeignText`。

## 4. 下一步（后续候选）
- 真机/卓易通回归验证 `v0.4.1` 零穿透、滑块外观、切歌歌词秒出与各页加载速度。
- 后续大模块候选：WebDAV 云同步、桌面歌词悬浮窗、Android 桌面小组件、外接物理键盘快捷键、离线下载断点续传。
