# HANDOFF.md — 当前交接状态

> 本文档随版本演进更新，长期规范见 [AGENTS.md](AGENTS.md)。

## 1. 当前基线
- **仓库**：https://github.com/moiran1/codamusic-for-android
- **分支**：`main`
- **当前版本**：`v0.1.1`（`versionCode: 10001`, `versionName: "0.1.1"`）
- **代码基线提交**：`c6d35df`（修复沙箱冷启动 15s 超时、插件协议对齐、网络稳定性与持久化插件源列表）
- **状态**：`v0.1.1` 签名 APK 已构建并发布，Push CI 与 Release CI 均通过。

## 2. CI 与发布记录
- **Push CI (`c6d35df`)**：Run [`51779000235`](https://github.com/moiran1/codamusic-for-android/actions/runs/51779000235) — `success`（`JVM Unit Tests` 59s，`Build Signed Release APK` 2m1s）。
- **Release CI (`v0.1.1`)**：Run [`51779443236`](https://github.com/moiran1/codamusic-for-android/actions/runs/51779443236) — `success`。
- **Release 页面**：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.1.1
- **APK 产物**：`codamusic-for-android.apk`（`49,918,508` 字节 / 约 47.6 MB，`sha256:28f0df1cc1869fba549e7892e2ba2f214e1da35d41e43cff9f3ca0f2d11f9564`）。
- **历史版本**：
  - `v0.1.0`（`41e7952`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.1.0（`49,902,128` 字节）

## 3. 本轮修复与优化（v0.1.1）
- **根治沙箱冷启动 15 秒激活超时（P0）**：`WebViewSandboxHost` 在 `loadUrl(sandbox.html)` 前提前初始化 `readyDeferred` 并维护 `isPageFinished`；`ensureReady()` 新增主线程 `window.__coda_host__.isReady()` 兜底探测。
- **修复 `net.fetch` 默认超时被误截成 3 秒（P0）**：提取 `resolveNetTimeoutMs`，`timeout <= 0` 回退至默认 20s / 15s。
- **修复 `unpackBytes` UTF-8 语义（P0）**：提取 `normalizeBytesLike`，普通 JS 字符串按 UTF-8 转字节，支持 `{ __codaBytes }` / `{ base64 }` / `{ hex }` 与数字数组；`HostCrypto` 切换至 JVM 原生 `java.util.Base64`。
- **对齐真实 `.codaplugin` 协议（P0）**：`playback.audio@1` → `getAudioSource`（含 `encryption: { scheme, key }`），`catalog@1` → `getPlaylistDetail` / `getAlbumDetail` / `getArtistDetail`（保留 `Song.dataJson` / `Playlist.dataJson`），`coda.home@1` 多结构解析、`recommendations@1` / `coda.charts@1` 回退链、`lyrics@1` `main` 逐字/加密歌词解密。
- **网络稳定性与交互优化**：`OkHttpNetProvider` 挂载 IPv4 优先 DNS 排序、放宽默认读/写超时至 30 秒；`PluginManager` 增加自动重试 1 次（索引 35s / 插件包 45s）与详细运行日志；`AppRuntime` + `SettingsScreen` 持久化已保存插件源列表并增加安装 `busy` 防重。

## 4. 下一步（Milestone 2 候选）
- 真机验证 `v0.1.1` 安装与激活 `.codaplugin` 插件、多平台搜索、播放解密、歌词同步与详情页表现。
- 离线下载管理（真·落盘文件管理、断点续传、空间统计与导入导出）。
- 为你推荐漫游续播与更细粒度数据源/歌单筛选同步。
- 桌面小组件（Widget）、系统通知样式细化与更多平板横竖屏边距精修。
- 正式签名 Keystore Secrets 配置（`ANDROID_KEYSTORE_BASE64`、`CODA_STORE_PASSWORD`、`CODA_KEY_ALIAS`、`CODA_KEY_PASSWORD`）以支持长期无缝覆盖安装升级。
