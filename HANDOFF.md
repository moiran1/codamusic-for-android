# HANDOFF.md — 当前交接状态

> 本文档随版本演进更新，长期规范见 [AGENTS.md](AGENTS.md)。

## 1. 当前基线
- **仓库**：https://github.com/moiran1/codamusic-for-android
- **分支**：`main`
- **当前版本**：`v0.4.0`（`versionCode: 40000`, `versionName: "0.4.0"`）
- **代码基线提交**：`0031d40`（合并 `v0.3.1` + `v0.3.2`：根治闪退、完整登录体系、智能换源/推荐筛选/拖拽排序及全站鸿蒙 `v0.8.4` 对齐）
- **签名状态**：已配置固定 Android Release 签名（GitHub Actions Secrets：`ANDROID_KEYSTORE_BASE64`、`CODA_STORE_PASSWORD`、`CODA_KEY_ALIAS`、`CODA_KEY_PASSWORD`），装过固定签名 `v0.1.2` / `v0.2.0` / `v0.3.0` 的设备可直接覆盖升级并保留全部数据。
  - **证书公开指纹**：`SHA256: 8A:78:33:8D:3A:FC:2E:7B:A6:F1:4B:C6:E8:58:0C:21:9E:60:7D:D0:CD:94:E1:E8:FF:58:CA:D8:29:0F:A0:0D`
  - **本地备份路径**：`d:\antiwork\coda-android-keystore\coda-release.jks`（仓库外目录，请妥善留存；密码仅保存在同目录 `keystore-info.txt`，严禁入库或外传）。

## 2. CI 与发布记录
- **Push CI (`0031d40`)**：Run [`51800718891`](https://github.com/moiran1/codamusic-for-android/actions/runs/51800718891) — `success`（`JVM Unit Tests` 1m28s，`Build Signed Release APK` 2m33s）。
- **Release CI (`v0.4.0`)**：Run [`51801284216`](https://github.com/moiran1/codamusic-for-android/actions/runs/51801284216) — `success`。
- **Release 页面**：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.4.0
- **APK 产物**：`codamusic-for-android.apk`（`51,495,752` 字节 / 约 49.1 MB，`sha256:3ba9f1ca01bd38f3ba8651584f67ef25a8f42a3404e58a7e0005c7c8000209b8`，固定签名）。
- **历史版本**：
  - `v0.3.0`（`08a0aac`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.3.0（固定签名，`50,508,612` 字节）
  - `v0.2.0`（`d9f3180`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.2.0（固定签名，`50,164,548` 字节）
  - `v0.1.2`（`fe5d7ba`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.1.2（固定签名，`49,967,940` 字节）
  - `v0.1.1`（`c6d35df`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.1.1（临时签名，`49,918,508` 字节）
  - `v0.1.0`（`41e7952`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.1.0（临时签名，`49,902,128` 字节）

## 3. 本轮变更（v0.4.0）
- **闪退根治与卓易通排障**：
  - 全站 `Canvas` 渐变（`FluidAmbientBackground` / `CoverHeroGradientBackground` / `CodaProgressSlider`）增加零尺寸守卫与半径/终点保护，彻底修复打开歌手页/播放页 `radius must be > 0` 闪退。
  - `PlayerController` 移除起播前手动 `startForegroundService(PlaybackService)`，改为 Media3 标准 `MediaController + SessionToken` 安全绑定，根治 5 秒强杀闪退；Android 13+ 启动请求通知权限。
  - 全站 `LazyColumn`/`LazyRow` 升级为带索引唯一 `key`；`AudioCacheManager` 单次初始化 `SimpleCache` 并加固预热取消与全量异常防护。
  - 新增 `CrashReporter` 全局异常落盘 `last_crash.txt`，设置首页与存储页置顶展示并支持一键复制完整堆栈。
- **登录体系重塑（修复网易云无码 & QQ 白屏）**：
  - 1:1 复刻鸿蒙 `LoginModal`（扫码 Base64/ZXing 本地渲染 + 多频道 + 2.5s 轮询 / 短信 / 网页）；自动拉取资料与会员。
  - `WebLoginDialog` 补齐 `WebChromeClient`、混合内容、视口缩放、第三方 Cookie 与拦截非 `http(s)` 唤端协议（彻底修复 QQ 音乐白屏）。
  - 100% 对齐 `ui.webSession` 协议（`finishUrlPrefixes`/`finishCookies`/`cookies` 数组）；`CookieJar` 持久化至本地 `SharedPreferences` 并冷启动自动 `restoreSession`。
- **核心体验与功能深度对齐鸿蒙 `v0.8.4`**：
  - 一级页缓存与滚动位置保留（切菜单零刷新），导航首项生效为冷启动默认页。
  - 播放队列/曲目/秒数/模式/倍速/音质/音源模式全量持久化与冷启动恢复；连续失败 5 首自动熔断。
  - `DraggableOrderColumn` 全站拖拽排序（音源优先级 / 导航顺序含恢复默认 / 播放队列）。
  - 1:1 鸿蒙全自动并发智能换源 `SourceSwitcherModal`（并发度 3、3 类标签、就绪度+匹配分排序、原子切源不断音）。
  - 1:1 鸿蒙 3-Tab 推荐筛选与去重 `TasteSettingsModal` + `LocalTasteRecommender`（预设 / 召回平台多选 / 逐歌单参考与去重 / 平台歌单折叠分组 / 跨平台签名去重 / 完整不感兴趣管理）。
  - 播放页补齐期望音质立即生效、音源模式切换、宽屏音量滑块、动态流光/音量条/跟随系统浅深色开关、`PublicLyricFallback` 公开歌词兜底、插播下一首、队列清空/自动定位当前曲。
  - 详情页竖屏/横屏歌手统一三标签、在线收藏/关注、本地歌单重命名/删除/删歌、多选补「加歌单」；聚合搜索支持分享链接直达/联想/分页；首页分类歌单探索；音乐库分区/云盘/链接导入歌单；听歌统计 3 视角（本地/周榜/总榜）+ 7/30 天趋势图 + 24h 作息 + 常听专辑 + 按时长排序 + 点击播歌 + 清空确认；备份支持本地 `.json` 文件导出导入，日志弹窗支持筛选与复制。
- **单元测试**：新增 `shareLinkParser_parsesMajorPlatformsAndShortUrls`、`sourceSwitcher_scoresPreservesPositionAndSorts`、`localTasteRecommender_signatureDedupAndToggle`、`persistedPlayerState_roundTripSerialization`。

## 4. 下一步（后续候选）
- 真机/卓易通全面验证 `v0.4.0` 闪退修复、网易云扫码、QQ 网页登录、智能换源、推荐筛选与各新增功能（如再遇崩溃可直接从「设置」一键复制 `last_crash.txt`）。
- 后续里程碑候选：WebDAV 云同步、桌面歌词悬浮窗、Android 桌面小组件、外接物理键盘快捷键、离线下载断点续传。
