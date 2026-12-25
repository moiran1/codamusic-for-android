# 更新日志（Changelog）

本文件记录 `codamusic-for-android` 的所有版本变更。GitHub Actions 发布 Release 时会自动提取对应 `## [vX.Y.Z]` 章节作为说明。

## [v0.1.0] - 2026-12-25

Milestone 1 首个可安装版本：基于 **Kotlin + Jetpack Compose + Media3 (ExoPlayer)** 从零搭建原生 Android 客户端，100% 沿用鸿蒙 `v0.8.4` 设计语言与插件生态。

### 新增
- **原生 Gradle 工程与自动构建发布流**：`com.coda.android`，最低 Android 9（API 28），目标 Android 15（API 35）；GitHub Actions 自动运行 JVM 单测并构建签名 `codamusic-for-android.apk`。
- **单离屏 `WebView` + 多 `<iframe>` 隔离沙箱**：直接复用鸿蒙版 `sandbox.html`、`plugin_preload.js`、`lx_preload.js`，完整支持 `.codaplugin` 平台插件（含 ZIP 解包、远程源索引安装、权限审核）与洛雪 2.0 自定义音源 `.js`。
- **音视频解密与加密桥接**：完整移植 QMC（map/rc4/TEA）、汽水（`play_auth` + AES-128-CTR）、KRC / QRC / LRCX 歌词解密及音频容器嗅探；JVM 原生 `MessageDigest` / `Mac` / `Cipher` / `RSA` / `Zlib` 桥接。
- **Media3 ExoPlayer + 真·边播边缓**：`SimpleCache` + `CacheDataSource` 实现同一条网络流边播边落盘（零双倍流量、秒拖不卡），配合 `MediaSessionService` 锁屏/蓝牙/前台通知控制与跨源自动换源。
- **全套 Compose 界面（对齐鸿蒙 `v0.8.4`）**：
  - 6 项一级导航响应式壳（平板横屏 `>= 840dp` 全宽悬浮双胶囊 / 经典左侧栏开关；手机与平板竖屏 `56dp` 底栏 + 迷你条零重叠抬升）；
  - 统一 `CodaSearchBar` 全胶囊（`42dp` 主搜索 / `34dp` 页内筛选）、全站居中弹窗与不透明整页叠层过渡（无模糊重影）；
  - 首页聚合发现、为你推荐、聚合搜索（Round-Robin 混排 + 平台筛选）、音乐库（本地我喜欢/歌单 + 5 大二级子页）、听歌统计（宽屏双栏独立滚动）、设置（5 大分组二级页：主题/布局/动效/音质/优先级/账号/插件/洛雪/存储日志）；
  - 统一详情页（模糊封面 Hero、宽屏双栏歌手页 + 完整简介弹窗）与全屏播放页（动态封面流光背景、黑胶唱片、**竖屏点击封面/胶片切换歌词页**、`33ms` 逐字歌词、队列与换源）。
