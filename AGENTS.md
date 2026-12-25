# AGENTS.md — AI 协作与开发规范

本项目是 `codamusic-for-harmony` (`v0.8.4`) 的原生 Android 姊妹客户端（Kotlin + Jetpack Compose + Media3）。

## 1. 项目概览
- **包名**：`com.coda.android`（App 名称 `Coda`）
- **SDK**：`minSdk = 28`（Android 9）、`compileSdk = 35`、`targetSdk = 35`
- **协议**：AGPL-3.0-or-later
- **语言规范**：回复、提交说明、`CHANGELOG.md`、`HANDOFF.md` 与 Release Notes 统一使用简体中文。

## 2. 从鸿蒙版沉淀的 UI 设计统一规范与踩坑清单
1. **统一搜索胶囊 `CodaSearchBar`**：
   - 全胶囊圆角（`height / 2`）、左侧放大镜、右侧圆形 `×` 清空按钮；主搜索栏 `42dp`（配同圆角 `21dp` 搜索按钮），页内筛选栏 `34dp`（深色沉浸英雄区用 `darkOverlay = true`）。
2. **二级页 / 详情页 / 播放页不透明叠层过渡**：
   - 主页常驻底层（保留滚动位置），二级页/详情页/播放页为上层 **100% 不透明 `canvasBg`** 全屏容器整页推入/滑出，**禁止**叠加 `fadeOut` 避免模糊封面重影或动效跑到主页下面。
3. **响应式导航与零重叠避让**：
   - 平板横屏（`>= 840dp`）默认全宽悬浮双胶囊（左导航随层级自动隐显，右迷你条固定 `420dp`），支持切换「经典左侧栏」；
   - 手机竖屏与平板竖屏（`< 840dp`）显示 `56dp` 底栏，迷你条外层通过 `padding(bottom = 64.dp)` 抬升，收起底栏后回落 `16.dp`，严禁物理重叠。
4. **高频进度隔离与缓冲停外推**：
   - `PlayerController` 拆分 `uiState`（低频）与 `progressState`（高频）；`MiniPlayerBar` 与播放页进度条单独订阅 `progressState`，避免主壳全屏重组；
   - `isBuffering == true` 时暂停 `33ms` 歌词插值时钟外推，消除先多跑再跳回错觉。
5. **系统返回与弹窗**：
   - 所有弹层与二级页统一由 `BackHandler` 分层拦截；设置与筛选类弹窗统一居中弹出（`modalBg` / `modalScrim`）。
6. **真·边播边缓**：
   - 在线音频统一经过 Media3 `CacheDataSource`（`SimpleCache` LRU 可配上限），同一条流边播边落盘，绝不额外开第二条连接浪费流量。
7. **沙箱资产零差异**：
   - `app/src/main/assets/sandbox.html`、`plugin_preload.js`、`lx_preload.js` 与鸿蒙版保持协议 100% 一致；离屏 `WebView` 全局唯一、多 `<iframe>` 隔离域。

## 3. 安全与发布规范
- 绝不将签名密钥、Token 或密码提交进仓库。
- 每次发版同步更新 `app/build.gradle.kts`（`versionCode`/`versionName`）、`CHANGELOG.md`、`.github/workflows/build-apk.yml`（默认 tag）与 `HANDOFF.md`。
- 推送前确保 `gradle testDebugUnitTest`（或 CI 单测）全绿；通过 `workflow_dispatch`（`publish_release = true`）自动发布 GitHub Release。
