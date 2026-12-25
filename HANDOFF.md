# HANDOFF.md — 当前交接状态

> 本文档随版本演进更新，长期规范见 [AGENTS.md](AGENTS.md)。

## 1. 当前基线
- **仓库**：https://github.com/moiran1/codamusic-for-android
- **分支**：`main`
- **当前版本**：`v0.1.2`（`versionCode: 10002`, `versionName: "0.1.2"`）
- **代码基线提交**：`fe5d7ba`（升级 SAF `OpenDocument`、洛雪音源剪贴板/源码/URL 批量导入、系统「打开方式/分享 → Coda」入口）
- **签名状态**：已配置固定 Android Release 签名（GitHub Actions Secrets：`ANDROID_KEYSTORE_BASE64`、`CODA_STORE_PASSWORD`、`CODA_KEY_ALIAS`、`CODA_KEY_PASSWORD`），后续版本可直接覆盖安装保留数据。
  - **证书公开指纹**：`SHA256: 8A:78:33:8D:3A:FC:2E:7B:A6:F1:4B:C6:E8:58:0C:21:9E:60:7D:D0:CD:94:E1:E8:FF:58:CA:D8:29:0F:A0:0D`
  - **本地备份路径**：`d:\antiwork\coda-android-keystore\coda-release.jks`（仓库外目录，请妥善留存；密码仅保存在同目录 `keystore-info.txt`，严禁入库或外传）。

## 2. CI 与发布记录
- **Push CI (`fe5d7ba`)**：Run [`51788473516`](https://github.com/moiran1/codamusic-for-android/actions/runs/51788473516) — `success`（`JVM Unit Tests` 1m20s，`Build Signed Release APK` 2m18s）。
- **Release CI (`v0.1.2` 固定签名重构建)**：Run [`51790714739`](https://github.com/moiran1/codamusic-for-android/actions/runs/51790714739) — `success`。
- **Release 页面**：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.1.2
- **APK 产物**：`codamusic-for-android.apk`（`49,967,940` 字节 / 约 47.7 MB，`sha256:18f932b3b8011eda5ce6d91c5e6e2ab6f00a37f5e6f6e5662b5dd012e4855f32`，已使用固定密钥签名）。
- **历史版本**：
  - `v0.1.1`（`c6d35df`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.1.1（临时签名，`49,918,508` 字节）
  - `v0.1.0`（`41e7952`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.1.0（临时签名，`49,902,128` 字节）

## 3. 本轮变更（v0.1.2）
- **本地选择器升级**：`SettingsScreen` 选择 `.codaplugin` 与洛雪 `.js` 均从 `GetContent` 改为 SAF `OpenDocument(arrayOf("*/*"))`，并将读取异常记入运行日志。
- **洛雪自定义音源多方式导入**：
  - 一键「剪贴板导入」（自动区分 URL 列表与脚本文本）；
  - 「粘贴脚本源码导入」居中弹窗（复用 `CenteredModalContainer`，含一键「填入剪贴板」）；
  - 「从 URL 批量导入」（多行链接，自动清洗 UTF-8 BOM 并拦截空脚本）。
- **系统「打开方式 / 分享 → Coda」**：`AndroidManifest` + `MainActivity` 支持 `ACTION_VIEW` / `ACTION_SEND`，`AppRuntime` + `PluginManager` 按 ZIP 魔数与扩展名自动识别插件或洛雪脚本并导入。
- **单元测试**：新增 `classifyIncomingImport_detectsPluginZipAndLxScript` 与 `extractUrlsFromMultilineText_filtersAndDeduplicates`。

## 4. 下一步（Milestone 2 候选）
- 真机验证 `v0.1.2`（卓易通环境下的剪贴板/源码/URL/分享导入、插件激活、搜索播放、歌词与详情页）。
- 离线下载管理（真·落盘文件管理、断点续传、空间统计与导入导出）。
- 为你推荐漫游续播与更细粒度数据源/歌单筛选同步。
- 桌面小组件（Widget）、系统通知样式细化与更多平板横竖屏边距精修。
