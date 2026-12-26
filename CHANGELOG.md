# 更新日志（Changelog）

本文件记录 `codamusic-for-android` 的所有版本变更。GitHub Actions 发布 Release 时会自动提取对应 `## [vX.Y.Z]` 章节作为说明。

## [v0.4.4] - 2026-12-26

同步三端统一热修复与审计安全加固：修复 `bitrate` 单位误判与音频元数据透传、`pendingCalls` 泄漏、受限并发竞速与重复请求，修复 `P-01`/`P-02`/`P-04`/`C-06`/`C-07`/`C-10`，并补齐长尾奏歌词归一化：

### 紧急修复
- **补齐音频元数据解析并修复 `bitrate` kbps/bps 单位误判**（`ScriptPlatform.kt`、`AudioStreamValidator.kt`）：`getAudioUrl` 解析 `durationMs`/`duration`、`bitrate`、`sizeBytes`/`size`、`isTrial`/`freeTrialInfo`；`AudioStreamValidator` 兼容 kbps/bps 与秒→毫秒防御换算。
- **修复 `pendingCalls` 超时/取消泄漏与并发风暴**（`PluginRuntime.kt`、`LxRuntime.kt`、`PluginManager.kt`）：
  - `invokeMember` 与 `getMusicUrl` 在 `finally` 中移除 `pendingCalls[callId]`；
  - `resolveAudio` 复用唯一 `ownDeferred`（`1500ms` 独占窗口后不重复发起）；直连 LX 经 `Semaphore(3)` 限并发；跨平台回退改为仅在直连失败后执行（前 `2` 个命中平台 × 前 `2` 个健康 LX，`Semaphore(3)`）；
  - `lx.getMusicUrl` 透传 `timeoutMs = 4500L`，记录失败前校验 `currentCoroutineContext().ensureActive()`，防止取消任务污染健康度。

### 稳定性、安全与歌词修复
- **修复移除当前播放歌曲未停播/切歌（`P-01`）**（`PlayerController.kt`）：队列清空时停止并清空播放器，移除当前曲目且队列非空时自动加载新曲。
- **修复搜索结果竞态覆盖（`P-02`）**（`SearchScreen.kt`）：引入 `searchJob` 与 `searchGen` 丢弃过期响应。
- **修复运行时调整缓存上限释放 `SimpleCache` 风险（`P-04`）**（`AudioCacheManager.kt`）：不再在播放中 `release()` `SimpleCache`，并新增 `decryptedDir` 按修改时间 LRU 清理。
- **安全加固（`C-06`、`C-07`、`C-10`）**（`PluginManifestValidator.kt`、`PluginManager.kt`、`AndroidManifest.xml`）：校验 `manifest.id`（`^[A-Za-z0-9._-]{1,64}$`、禁止 `..`）与 `canonicalPath` 前缀；限制 ZIP `<= 200` 条目 / `<= 50MB` 解压总量；`android:allowBackup="false"`。
- **歌词长尾奏与异常单字归一化**（`LyricParser.kt`）：单字时长钳制 `[0, 6000ms]`；纯 LRC 长间奏/尾奏（`> 8000ms`）按字数估算软结束。

### 测试
- 在 `CoreEngineTest.kt` 新增 `v044_bitrateUnits_pluginId_zipLimit_andLyricOutroClamp` 单元测试。

## [v0.4.3] - 2026-12-26

对齐 iOS Mune / HarmonyOS 三端统一最优 `QualityRace` 全源并发竞速匹配引擎，并补齐插件源一键安装/独立多转圈/已装标注、网页登录确认按钮与切歌进度瞬时归零：

### 统一音源匹配与并发竞速引擎
- **新增 `AudioStreamValidator.kt`**：完整对齐试听 URL / 短时长 / 低码率 / 小文件拦截、运行时时长校验、LX 音质降档链（`hires → flac24bit → flac → 320k → 128k`）与 DJ/Remix/Live/伴奏/翻唱等版本防误配；`SourceSwitcher.scoreCandidateMatch` 引入 `-65` 惩罚并导出 `selectBestCrossPlatformMatch`（阈值 ≥85）。
- **新增 `SourceHealthTracker.kt`**：线程安全维护连续失败 2 次 3 分钟冷却熔断、EMA 耗时排序与 10 分钟单曲失败记忆。
- **重构 `PluginManager.resolveAudio`**：升级为 Kotlin 协程全源并发竞速（`Channel` 首胜立刻取消其余协程，绝不吞掉 `CancellationException`）；已登录/未冷却非 VIP 原平台享 800ms 独占窗口后自动错峰并发；多 LX 脚本并发首胜 + 跨平台 LX 联动；试听片段仅垫底返回且 `PlayerController` 绝不缓存试听流。

### 插件源、登录与播放体验
- **插件源目录增强**（`SettingsScreen.kt`）：`installingUrls: Set<String>` 多任务独立转圈、顶部「一键安装全部（N 项）」批量安装、醒目绿色 `已安装 vX` / 橙色 `可更新 vX` 胶囊标注。
- **登录与网页验证协议对齐**（`PluginRuntime.kt`、`WebLoginDialog.kt`、`ScriptPlatform.kt`、`LoginModal.kt`）：正确解析嵌套 `options.finish.{ cookie, urlPrefix, button }`，确认按钮优先显示 `finish.button`（缺省「完成登录」），Cookie 轮询提速至 500ms；`createQr` 透传错误、`webLogin` 超时放宽至 600s、`checkLogin` 兼容 `confirmed`/`authorized`/`success` 并容忍 15 次网络抖动。
- **切歌进度条瞬时归零**（`PlayerController.kt`）：切歌入口立即 `pause()`/`stop()` 旧曲，`LOADING` 期不再覆写进度状态。

### 测试
- 在 `CoreEngineTest.kt` 新增 `AudioStreamValidator`、`SourceHealthTracker`、版本防误配评分与跨平台匹配单元测试。

## [v0.4.2] - 2026-12-25

紧急修复 `v0.4.1` 并发冷启动导致首页与推荐无法加载的问题，并补齐鸿蒙同款居中图标、插件/音源运行状态指示与纯拖动排序。

### 问题修复
- **根治冷启动沙箱并发竞态（首页/推荐无法加载）**：
  - `WebViewSandboxHost` 为 `ensureReady()` 与 `ensurePreloadCached()` 加上独立 `Mutex` 互斥锁，并在分片上传异常时清理残留分片，避免并发激活互相覆盖 `readyDeferred` 或把预加载脚本覆盖为空字符串。
  - `sandbox.html` 的 `commitPreload` 增加空分片保护，并新增 `clearPreloadChunks`，杜绝空分片覆盖已有有效缓存。
  - `PluginManager.restoreAllAsync()` 并发启动前先串行预热一次沙箱与 `plugin_preload` / `lx_preload`；登录态 `restoreSession` 改为后台异步执行不再阻塞插件启动；合并 `bumpVersion()` 通知（首个首页源就绪与全部完成各通知一次），消除刷新风暴。
- **防重叠刷新与放宽冷启动超时**：`HomeScreen` 与 `ForYouScreen` 取消旧的在途加载协程并增加代次校验，防止旧空结果覆盖页面；单请求超时适当放宽至 `8s`（首页）/ `7s`（为你推荐），保留并发与首批先上屏。

### 视觉与交互打磨
- **应用图标对齐鸿蒙并严格居中**：直接基于鸿蒙版蓝色双八分音符源图提取无白边透明前景，按实际像素边界框居中生成自适应前景图（`drawable-nodpi/ic_launcher_foreground.png`）与全套密度 `mipmap-*/ic_launcher.png` 兜底图标，底色改为纯白 `#FFFFFF`。
- **插件与洛雪音源运行状态指示**：实时展示**运行中 / 初始化中 / 激活(初始化)失败 / 已停用**状态徽章、运行数量汇总、错误原因、洛雪音源支持平台与最高音质摘要、最近取链成功/失败标识，并支持失败后一键「重试」。
- **排序仅保留拖动**：移除 `DraggableOrderColumn` 中的 `↑ / ↓` 上下箭头按钮，保留并放大右侧 `≡` 拖动手柄热区，统一拖拽体验。

## [v0.4.1] - 2026-12-25

专项体验与性能打磨：**根治全站叠层点击穿透** + **消灭 Material3 大竖条滑块** + **切歌歌词 0 延迟秒出 & 全站并发极速加载**。

### 交互与视觉修复
- **彻底修复竖屏播放页及叠层点击穿透**：新增 `noRippleConsumeModifier()` 无水波纹触摸拦截，挂载至 `NowPlayingSheet`、`DetailScreen`、`LibraryScreen` 与 `SettingsScreen` 二级子页、`CenteredModalContainer` 内层卡片及 `WebLoginDialog`，再也不会点空白处误触底下的红心或歌曲行。
- **全站消灭 Material3 默认大竖条滑块**：`CodaProgressSlider` 新增精致 `compact` 模式（3dp 超细轨道 + 4.5dp 精致圆点，拖动微放大至 6dp），全面替换播放页宽屏音量条、播放页歌词缩放条以及设置页歌词缩放条。

### 极速加载与切歌歌词优化
- **切歌歌词 0 延迟秒出**：新增 `lyricsCache` 内存缓存并在播放 3 秒后同步预热**下一首歌词**；原平台拿到主歌词立即上屏返回，修复中文歌因缺译文而白等 8 次跨平台请求的 Bug；仅明显外文且缺译文时才在后台异步补译文并热更新。
- **冷启动插件真并发激活**：修复 `restoreAllAsync()` 假并发 Bug，改用 `async + Semaphore(4)` 真正并发激活并逐个增量通知刷新。
- **为你推荐 10 倍提速**：仅并发查已登录平台的红心/歌单；采用种子 × 平台轮转配对消除笛卡尔积爆炸；单请求 `4.5s` 短超时 + 并发度 4 + 首批结果立刻上屏。
- **全站并发与增量渲染**：
  - **首页**：全货架并发 + `5s` 短超时，主推荐歌单/单曲最快回来即刻上屏。
  - **聚合搜索**：替换阻塞 `awaitAll()` 为每平台 `5s` 超时 + 谁先回来先上屏。
  - **音乐库 / 推荐设置 / 平台榜**：仅并发请求已登录平台（`4.5s` 短超时），并缓存音乐库平台数据实现切页零刷新。
  - **歌手详情页**：热门歌曲 / 专辑 / 相似歌手 3 接口并发，热门歌曲回来即刻展示页面。
  - **跨平台音源回退**：补充 `4.5s~5s` 短超时防护，防止单个卡顿插件拖慢切歌。

## [v0.4.0] - 2026-12-25

合并原计划 `v0.3.1` 与 `v0.3.2` 全部更新：**根治真机闪退** + **完整扫码/短信/网页登录（修复网易云无码与 QQ 白屏）** + **全自动智能换源 / 3-Tab 推荐筛选去重 / 全站拖拽排序** + **全站深度对齐鸿蒙 `v0.8.4`**。

### 闪退根治与排障
- **根治打开歌手页/播放页闪退**：为 `FluidAmbientBackground`、`CoverHeroGradientBackground`、`CodaProgressSlider` 全部增加 `Canvas` 零尺寸守卫与渐变半径/终点保护，彻底消除 `IllegalArgumentException: radius must be > 0`。
- **根治起播 5 秒前台服务强杀闪退**：移除 `PlayerController` 手动 `startForegroundService(PlaybackService)`，改用 Media3 官方标准 `MediaController + SessionToken` 安全绑定，并补充 Android 13+ 通知权限申请。
- **根治全站列表重复 Key 闪退**：首页、搜索、详情页/歌手页、音乐库、为你推荐、评论弹窗、歌单选择、日志弹窗全部升级为带索引唯一 `key`。
- **音频缓存与预热加固**：`AudioCacheManager` 冷启动直接按持久化上限单次初始化 `SimpleCache`；后台 `prefetchHead` 增加可取消句柄与全量异常防护。
- **内置崩溃现场捕获器**：`CrashReporter` 自动落盘完整异常堆栈至 `last_crash.txt`，在「设置」首页及「存储、备份与日志」置顶展示并支持一键复制完整堆栈（专为鸿蒙卓易通隔离 `logcat` 场景设计）。

### 登录体系重塑（修复网易云扫码 & QQ 白屏）
- **1:1 复刻鸿蒙三合一登录弹窗（`LoginModal`）**：支持**扫码登录**（Base64 图片 / ZXing 本地二维码生成 + 多扫码频道 + 2.5s 自动轮询）、**短信登录**与**网页登录**；登录后自动拉取资料与会员信息。
- **彻底修复 QQ 音乐网页登录白屏**：补齐 `WebChromeClient`、进度条、混合内容、视口缩放、第三方 Cookie、合理 UA，并拦截 `wtloginmqq://` / `mqqapi://` / `weixin://` 等非 `http(s)` 唤端协议，避免落入 `ERR_UNKNOWN_URL_SCHEME`。
- **完整对齐 `ui.webSession` 与会话持久化**：支持 `finishUrlPrefixes` / `finishCookies` 与 `cookies` 数组回传；`CookieJar` 持久化至本地 `SharedPreferences`，冷启动自动执行 `restoreSession`。

### 核心体验与功能全面对齐鸿蒙 `v0.8.4`
- **切一级菜单永不重复刷新**：首页与为你推荐数据缓存至 `AppRuntime`，滚动位置提升至 `MainShellScreen`；一级导航第 1 项自动作为冷启动默认页。
- **退出持久化上次播放与队列**：自动保存与恢复 `queue / currentIndex / positionMs / playMode / playbackSpeed / volume / desiredQuality / sourceMode`。
- **全站拖拽排序**：音源匹配优先级、一级导航栏顺序（含「恢复默认」）、播放队列弹窗均新增 `≡` 拖拽手柄（震动反馈 + 浮起高亮 + `↑/↓` 兜底）。
- **1:1 鸿蒙全自动智能换源弹窗（`SourceSwitcherModal`）**：打开即自动并发（并发度 3）跨平台检索并增量回填「智能推荐」，顶部 `[智能推荐 | 各平台 | 自定义音源]` 三类标签，就绪度 + 匹配分排序，**原子切源**（失败不断音并就地标红）。
- **1:1 鸿蒙 3-Tab 推荐筛选与去重引擎（`TasteSettingsModal`）**：快捷预设（仅本地 / 本地+平台 / 仅平台）、召回平台多选白名单、逐歌单独立「参考 / 去重」、平台歌单折叠分组、跨平台歌名+歌手签名去重与完整「不感兴趣」管理弹窗。
- **播放页与稳定性补齐**：期望音质切换立即生效、音源解析模式（自动智能 / 仅官方 / 仅自定义）、宽屏底控舱音量滑块、动态流光/音量条/跟随系统浅深色开关、连续失败 5 首熔断保护、跨平台歌词匹配与 `PublicLyricFallback` 公开歌词兜底、歌曲行「下一首播放（插播）」、队列清空与自动定位当前曲。
- **详情页 / 搜索 / 首页 / 音乐库 / 统计 / 备份全补完**：
  - 详情页：竖屏/横屏歌手页统一三标签（音乐 / 专辑 / 相似歌手）、在线收藏/关注、本地歌单重命名/删除/删歌、多选操作栏补齐「加歌单」。
  - 聚合搜索：粘贴音乐分享链接/短链自动识别直达（`ShareLinkParser`）、输入联想建议、各平台命中数与分页「加载更多」。
  - 首页：平台分类歌单探索与「更多」分页加载。
  - 音乐库：本地/平台分区切换、云盘音乐二级页、通过分享链接一键导入歌单。
  - 听歌统计：本地统计 / 平台周榜 / 平台总榜 3 视角、7/30 天听歌趋势柱状图、24h 作息分布、常听单曲按次数/时长切换与点击播歌、常听专辑 Top 10、清空二次确认。
  - 备份与日志：新增本地 `.json` 文件导入/导出，日志弹窗新增级别筛选（全部 / 警告+ / 仅错误）与一键复制。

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
