# HANDOFF.md — 当前交接状态

> 本文档随版本演进更新，长期规范见 [AGENTS.md](AGENTS.md)。

## 1. 当前基线
- **仓库**：https://github.com/moiran1/codamusic-for-android
- **分支**：`main`
- **当前版本**：`v0.3.0`（`versionCode: 30000`, `versionName: "0.3.0"`）
- **代码基线提交**：`08a0aac`（`v0.3.0` 功能重构提交 `4abe420` + `HomeScreen` 可空回调修复 `08a0aac`）
- **签名状态**：已配置固定 Android Release 签名（GitHub Actions Secrets：`ANDROID_KEYSTORE_BASE64`、`CODA_STORE_PASSWORD`、`CODA_KEY_ALIAS`、`CODA_KEY_PASSWORD`），装过固定签名 `v0.1.2` / `v0.2.0` 的设备可直接覆盖升级并保留全部数据。
  - **证书公开指纹**：`SHA256: 8A:78:33:8D:3A:FC:2E:7B:A6:F1:4B:C6:E8:58:0C:21:9E:60:7D:D0:CD:94:E1:E8:FF:58:CA:D8:29:0F:A0:0D`
  - **本地备份路径**：`d:\antiwork\coda-android-keystore\coda-release.jks`（仓库外目录，请妥善留存；密码仅保存在同目录 `keystore-info.txt`，严禁入库或外传）。

## 2. CI 与发布记录
- **Push CI (`08a0aac`)**：Run [`51794871036`](https://github.com/moiran1/codamusic-for-android/actions/runs/51794871036) — `success`（`JVM Unit Tests` 1m32s，`Build Signed Release APK` 2m16s）。
- **Release CI (`v0.3.0`)**：Run [`51795416257`](https://github.com/moiran1/codamusic-for-android/actions/runs/51795416257) — `success`。
- **Release 页面**：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.3.0
- **APK 产物**：`codamusic-for-android.apk`（`50,508,612` 字节 / 约 48.2 MB，`sha256:ca4813e6b34f80b937234afa80ad35538967f2ee599b11abe8dfe6f99139386c`，固定签名）。
- **历史版本**：
  - `v0.2.0`（`d9f3180`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.2.0（固定签名，`50,164,548` 字节）
  - `v0.1.2`（`fe5d7ba`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.1.2（固定签名，`49,967,940` 字节）
  - `v0.1.1`（`c6d35df`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.1.1（临时签名，`49,918,508` 字节）
  - `v0.1.0`（`41e7952`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.1.0（临时签名，`49,902,128` 字节）

## 3. 本轮变更（v0.3.0）
- **播放与切歌流畅性重构**：
  - 统一单一 `ExoPlayer` 实例，`PlaybackService` 通过 `ForwardingPlayer` 将锁屏/通知栏/蓝牙耳机上一首/下一首直接路由至多源队列切歌，并启用拔耳机自动暂停。
  - 调优 `DefaultLoadControl`（15s/60s/1s/2s 快速起播）；引入稳定 `customCacheKey` 避免签名 URL 失效缓存；15 分钟解析缓存 + 播放 3 秒后自动预热下一首首段 `512 KB`（加密流提前解密落盘）。
  - 新增 `0 / 2 / 4s` 柔和淡入与 `100ms` 防爆音短促淡出、`0.5x~2.0x` 倍速与睡眠定时（15/30/45/60 分钟/播完当前曲停止）。
  - 智能跨平台匹配解析：原平台直取失败时按优先级跨平台精准搜索同曲（歌名 + 歌手 + 时长评分）。
- **功能全面补齐（对齐鸿蒙 `v0.8.4`）**：
  - **全屏播放页**：封面/黑胶 `Crossfade` 过渡；宽屏右上 `[队列 | 评论 | 相似 | 设置]` 胶囊；新增睡眠定时弹窗、双 Tab 设置弹窗（黑胶/频谱/淡入淡出/倍速/歌词字号缩放/偏移归零/译文/罗马音）、评论弹窗、相似歌曲弹窗、多歌手选择弹窗、智能跨平台换源弹窗及离线下载按钮。
  - **首页**：持久化上次分区选择；接入真实 `getPersonalFm` 私人漫游 FM，并新增 **排行榜 / 新碟上架 / 热门歌手** 横滑货架。
  - **为你推荐**：新增「推荐数据源设置」弹窗（独立开关红心/本地歌单/常听）；支持**推荐漫游续播**。
  - **音乐库**：升级为 6 宫格快捷入口（最近播放 / 已下载 / 收藏专辑 / 关注歌手 / 听歌统计 / 平台账号）；新增「已下载」「收藏专辑」「关注歌手」二级子页及主页「平台歌单」区块；已下载曲目离线零流量优先播放。
  - **详情页**：歌手页新增「音乐 / 专辑 / 相似歌手」三标签与二级跳转；歌单/专辑/红心列表新增「多选」批量操作栏（抬升至迷你条上方：播放 / 喜欢 / 下载）。
  - **设置页**：对齐鸿蒙 5 大卡片（播放与外观 / 音源匹配优先级与导航顺序 / 平台账号管理 / 插件与自定义音源含启用停用 Switch 与一键检查更新 / 存储、备份与日志含剪贴板 JSON 导入导出）。
- **单元测试**：新增 `versionCompare_andCrossPlatformSongMatch` 与 `backupPayload_roundTripSerialization`。

## 4. 下一步（后续候选）
- 真机验证 `v0.3.0` 切歌预热、锁屏/蓝牙媒控、淡入淡出、跨平台换源与各新增弹窗/子页交互，按反馈精修。
- 断点续传/下载队列进度管理、桌面小组件与系统分享/媒体库进一步增强。
