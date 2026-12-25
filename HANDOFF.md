# HANDOFF.md — 当前交接状态

> 本文档随版本演进更新，长期规范见 [AGENTS.md](AGENTS.md)。

## 1. 当前基线
- **仓库**：https://github.com/moiran1/codamusic-for-android
- **分支**：`main`
- **当前版本**：`v0.4.2`（`versionCode: 40200`, `versionName: "0.4.2"`）
- **代码基线提交**：`bad4d67`（修复冷启动沙箱并发竞态 + 鸿蒙同款居中图标 + 插件/洛雪状态指示 + 纯拖动排序）
- **签名状态**：已配置固定 Android Release 签名（GitHub Actions Secrets：`ANDROID_KEYSTORE_BASE64`、`CODA_STORE_PASSWORD`、`CODA_KEY_ALIAS`、`CODA_KEY_PASSWORD`），装过固定签名 `v0.1.2` ~ `v0.4.1` 的设备可直接覆盖升级并保留全部数据。
  - **证书公开指纹**：`SHA256: 8A:78:33:8D:3A:FC:2E:7B:A6:F1:4B:C6:E8:58:0C:21:9E:60:7D:D0:CD:94:E1:E8:FF:58:CA:D8:29:0F:A0:0D`
  - **本地备份路径**：`d:\antiwork\coda-android-keystore\coda-release.jks`（仓库外目录，请妥善留存；密码仅保存在同目录 `keystore-info.txt`，严禁入库或外传）。

## 2. CI 与发布记录
- **Push CI (`bad4d67`)**：Run [`51806830840`](https://github.com/moiran1/codamusic-for-android/actions/runs/51806830840) — `success`（`JVM Unit Tests` 1m44s，`Build Signed Release APK` 2m15s）。
- **Release CI (`v0.4.2`)**：Run [`51807378111`](https://github.com/moiran1/codamusic-for-android/actions/runs/51807378111) — `success`（`JVM Unit Tests` 1m14s，`Build Signed Release APK` 2m06s）。
- **Release 页面**：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.4.2
- **APK 产物**：`codamusic-for-android.apk`（`51,650,336` 字节 / 约 49.3 MB，`sha256:09a34342cc51a56c8f7a4a2b3f3ca442fd213fac93e3e7e5a023e97fb080ffb3`，固定签名）。
- **历史版本**：
  - `v0.4.1`（`03b0ab2`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.4.1（固定签名，`51,577,672` 字节）
  - `v0.4.0`（`0031d40`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.4.0（固定签名，`51,495,752` 字节）
  - `v0.3.0`（`08a0aac`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.3.0（固定签名，`50,508,612` 字节）
  - `v0.2.0`（`d9f3180`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.2.0（固定签名，`50,164,548` 字节）
  - `v0.1.2`（`fe5d7ba`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.1.2（固定签名，`49,967,940` 字节）
  - `v0.1.1`（`c6d35df`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.1.1（临时签名，`49,918,508` 字节）
  - `v0.1.0`（`41e7952`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.1.0（临时签名，`49,902,128` 字节）

## 3. 本轮变更（v0.4.2）
- **修复冷启动沙箱并发竞态（首页/推荐无法加载）**：
  - `WebViewSandboxHost` 为 `ensureReady()` 与 `ensurePreloadCached()` 加上独立 `Mutex` 互斥锁，并在上传异常时清理残留分片。
  - `sandbox.html` 的 `commitPreload` 增加空分片保护，并新增 `clearPreloadChunks`。
  - `PluginManager.restoreAllAsync()` 并发启动前先串行预热沙箱与预加载脚本；`restoreSession` 改为后台异步执行；合并 `bumpVersion()` 通知消除刷新风暴。
  - `HomeScreen` / `ForYouScreen` 取消旧的在途加载协程并增加代次校验，放宽单接口冷启动超时至 `8s` / `7s`。
- **应用图标对齐鸿蒙并严格居中**：直接基于鸿蒙版蓝色双八分音符提取无白边透明前景，居中生成 `drawable-nodpi/ic_launcher_foreground.png` 与全套 `mipmap-*/ic_launcher.png`（白底 `#FFFFFF`），移除旧偏右矢量前景。
- **插件与洛雪音源运行状态指示**：实时追踪运行中 / 初始化中 / 激活(初始化)失败 / 已停用、运行数量汇总、错误原因、洛雪支持平台与最高音质摘要、最近取链成功/失败标识，并支持失败后一键「重试」。
- **排序仅保留拖动**：移除 `DraggableOrderColumn` 的 `↑ / ↓` 按钮，放大右侧 `≡` 拖动手柄热区。
- **单元测试**：新增 `formatLxPlatformsSummary_andRuntimeStatusDefaults`。

## 4. 下一步（后续候选）
- 真机/卓易通回归验证 `v0.4.2` 首页与为你推荐冷启动加载、桌面居中图标、插件/音源状态指示及纯拖动排序。
- 后续大模块候选：WebDAV 云同步、桌面歌词悬浮窗、Android 桌面小组件、外接物理键盘快捷键、离线下载断点续传。
