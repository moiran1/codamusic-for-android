# 更新日志（Changelog）

本文件记录 `codamusic-for-android` 的所有版本变更。GitHub Actions 发布 Release 时会自动提取对应 `## [vX.Y.Z]` 章节作为说明。

## [v0.3.0] - 2026-12-25

全方位对齐鸿蒙版 `v0.8.4`：**切歌/播放流畅性重构** + **补齐全部核心功能**。

### 播放与切歌流畅性重构
- **统一单一 `ExoPlayer` + `ForwardingPlayer` 系统媒控**：锁屏、通知栏、蓝牙耳机上一首/下一首 100% 联动多源队列切歌，拔耳机自动暂停。
- **秒切与预热流水线**：调优 `DefaultLoadControl`（1 秒极速起播）；稳定 `customCacheKey` 避免签名 URL 导致缓存失效；15 分钟解析缓存 + 播放 3 秒后自动预解析并预热下一首首段 `512 KB`（加密流提前解密落盘）。
- **柔和淡入淡出 & 倍速 & 睡眠定时**：支持 `0 / 2 / 4s` 淡入与防爆音短促淡出、`0.5x~2.0x` 倍速与 15/30/45/60 分钟/播完当前曲停止定时。
- **智能跨平台匹配解析**：原平台直取失败时，按优先级跨平台精准搜索同曲（歌名 + 歌手 + 时长评分），避免用 A 平台 ID 调 B 平台失败。

### 功能全面补齐
- **全屏播放页（1:1 对齐鸿蒙）**：封面/黑胶 `Crossfade` 丝滑过渡；宽屏右上 `[队列 | 评论 | 相似 | 设置]` 胶囊；新增睡眠定时弹窗、双 Tab 播放页设置弹窗（黑胶/频谱/淡入淡出/倍速/歌词字号缩放/偏移归零/译文/罗马音）、歌曲评论弹窗、相似歌曲推荐弹窗、多歌手选择弹窗、智能跨平台换源弹窗及离线下载按钮。
- **首页**：记住上次分区选择；真实接入 **私人漫游 FM**（`getPersonalFm`）并补齐 **排行榜 / 新碟上架 / 热门歌手** 横滑货架。
- **为你推荐**：规则卡片点击打开「推荐数据源设置」弹窗（独立开关红心/本地歌单/常听）；支持**推荐漫游续播**（队列快播完自动静默续接新推荐歌曲）。
- **音乐库**：升级为 6 宫格快捷入口（最近播放 / 已下载 / 收藏专辑 / 关注歌手 / 听歌统计 / 平台账号）；新增「已下载」「收藏专辑」「关注歌手」二级子页及主页「平台歌单」区块；播放已下载歌曲零流量秒开。
- **详情页**：歌手页补齐「音乐 / 专辑 / 相似歌手」三标签切换与二级入栈跳转；歌单/专辑/红心列表新增「多选」批量操作栏（抬升至迷你条上方绝不遮挡：播放 / 喜欢 / 下载）。
- **设置页（5 大完整入口）**：对齐鸿蒙 5 卡布局；新增「音源匹配优先级」排序、「平台账号管理」（网页登录/退出）、插件与洛雪音源**启用/停用 Switch**、**一键检查插件源更新与升级**，以及「存储、备份与日志」**剪贴板导出/恢复备份 JSON**。

## [v0.2.0] - 2026-12-25

全站视觉重塑：1:1 对齐鸿蒙版 `v0.8.4` 设计语言，并借鉴 **NeriPlayer / OuterTune** 的 Jetpack Compose 最佳实践，全面提升全 Android 版本及卓易通容器下的质感与流畅度。

### 视觉与交互升级
- **设计系统与 6 套主题（含日间浅色）**：精确还原鸿蒙 `Theme.ets` 全套色板（珊瑚玫红 / 极简纯白 / 冰川霓蓝 / 星夜紫韵 / 翡翠微光 / 晴空浅白），同步状态栏与导航栏图标深浅色，设置页新增带色块预览的主题选择卡片。
- **全兼容动态封面流体光晕背景**：新建 `FluidAmbientBackground`（Coil 低分辨率取色 + `Palette` + `Canvas` 多层缓慢呼吸径向渐变），100% 兼容 Android 9~15 与卓易通，彻底告别 `RenderEffect.blur` 失效与生硬黑底。
- **全屏播放页彻底重塑**：
  - 顶部下拉跟手收起、精致圆角封面与黑胶唱片（修复暂停角度归零问题，补齐 135° 五段光泽盘面、音轨环与拟物唱臂）；
  - 1:1 复刻封面下方居中对称珊瑚红跳动频谱条 `AudioWaveformVisualizer`；
  - 自绘超细轨道进度条 `CodaProgressSlider` + 鸿蒙标志性纯白高质感播放圆钮 + 宽屏三段黄金对称底控舱 + 音质切换弹窗；
  - 歌词区加入 `BlendMode.DstIn` 上下柔和渐隐遮罩、逐字卡拉 OK 高亮着色与 `[-0.1  0.0s  +0.1] [译] [音]` 悬浮胶囊。
- **全站页面信息密度与质感升级**：
  - **首页**：新增最右侧「全部聚合」标签（Round-Robin 混排）、「私人漫游 FM / 播放精选」双快捷大按钮、带角标与平台标签的歌单卡片；
  - **为你推荐**：1:1 复刻顶部规则摘要大卡片、「为你发现的歌单」横向推荐区、带彩色推荐理由的歌曲行与「已屏蔽歌曲管理」弹窗；
  - **聚合搜索 / 音乐库 / 听歌统计 / 详情页 / 设置页**：统一升级 `CodaSongRow`（序号 + 当前播放高亮 + 平台小徽章）、`CodaAsyncCover` 淡入、`CodaInputBox` 圆角输入框、宽屏双栏歌手页取色 Hero 背景、听歌统计封面缩略图与彩色平台圆点进度条。

## [v0.1.2] - 2026-12-25

针对鸿蒙 NEXT **卓易通容器** 文件隔离与精简选择器隐藏 `.js` 的问题，全面升级插件与洛雪音源导入方式。

### 新增与优化
- **升级本地选择器为 SAF `OpenDocument`**：`SettingsScreen` 选择 `.codaplugin` 与洛雪 `.js` 均从 `GetContent` 改为 `OpenDocument(arrayOf("*/*"))`，大幅改善精简文件选择器下的可见性，并将读取错误写入运行日志。
- **洛雪自定义音源多方式导入**（完全绕开卓易通文件隔离）：
  - **一键剪贴板导入**：自动识别剪贴板内容是 `http/https` 链接列表还是脚本源码并直接导入；
  - **粘贴脚本源码弹窗**：居中弹窗（统一 `CenteredModalContainer` 样式），支持一键「填入剪贴板」与多行编辑导入；
  - **URL 批量导入**：支持每行一个 `.js` 链接批量下载安装并汇总结果；自动清洗 UTF-8 BOM 并拦截空脚本。
- **系统「打开方式 / 分享 → Coda」入口**：`AndroidManifest` 与 `MainActivity` 支持 `ACTION_VIEW` 与 `ACTION_SEND`，按 ZIP 魔数与扩展名自动识别 `.codaplugin` 插件或洛雪 `.js` 脚本并一键导入。

## [v0.1.1] - 2026-12-25

修复真机安装 `.codaplugin` 插件必现的 15 秒激活超时问题，并一次性对齐多项插件运行时协议与网络稳定性。

### 修复
- **根治沙箱冷启动 15 秒激活超时（P0）**：在 `WebViewSandboxHost.attachOrCreateWebView()` 加载 `sandbox.html` 前提前初始化 `readyDeferred` 并维护 `isPageFinished` 状态；`ensureReady()` 新增主线程 `window.__coda_host__.isReady()` 兜底探测，彻底避免冷启动后安装/激活插件死等 15 秒。
- **修复 `net.fetch` 默认超时被误截成 3 秒（P0）**：新增 `resolveNetTimeoutMs`，当插件或洛雪脚本未指定超时（传入 `timeout: 0`）时回退至默认 20 秒 / 15 秒，不再误钳制为 3 秒。
- **修复 `unpackBytes` 字符串语义错误（P0）**：对齐鸿蒙 `normalizeBytesLike`，普通 JS 字符串按 UTF-8 转字节，不再误当 Base64 解码；同时兼容 `{ __codaBytes }`、`{ base64 }`、`{ hex }` 与数字数组，并把 `HostCrypto` Base64 切换为 JVM 原生 `java.util.Base64`。
- **对齐真实 `.codaplugin` 能力协议与数据结构（P0）**：
  - 播放接口改调 `playback.audio@1` → `getAudioSource`（并支持 `encryption: { scheme, key }` 加密音频标记传递），回退兼容 `getAudioUrl`；
  - 详情页改调 `catalog@1` → `getPlaylistDetail` / `getAlbumDetail` / `getArtistDetail`（传入完整对象并保留 `Song.dataJson` / `Playlist.dataJson`）；
  - 补齐 `coda.home@1` 多结构解析、`recommendations@1`（`getRecommendedCollections` / `getDailySongs`）、`coda.charts@1`（`getToplists`）以及 `lyrics@1` 的 `main: { format, text, encrypted }` 逐字/加密歌词解密。

### 优化
- **GitHub 插件源下载稳定性提升**：`OkHttpNetProvider` 挂载 IPv4 优先 DNS 排序（规避双栈网络 IPv6 黑洞卡死），默认读/写超时放宽至 30 秒；`PluginManager` 增加自动重试 1 次（索引 35 秒 / 插件包 45 秒）并将失败阶段与 URL 写入运行日志。
- **持久化插件源地址列表**：拉取成功后自动保存插件源 URL，支持一键点击重新拉取与删除，并在安装单项插件时加入 `busy` 防重保护。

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
