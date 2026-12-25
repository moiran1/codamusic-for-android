# HANDOFF.md — 当前交接状态

> 本文档随版本演进更新，长期规范见 [AGENTS.md](AGENTS.md)。

## 1. 当前基线
- **仓库**：https://github.com/moiran1/codamusic-for-android
- **分支**：`main`
- **当前版本**：`v0.2.0`（`versionCode: 20000`, `versionName: "0.2.0"`）
- **代码基线提交**：`d9f3180`（全站视觉重塑，对齐鸿蒙 `v0.8.4` 与 NeriPlayer / OuterTune 最佳实践）
- **签名状态**：已配置固定 Android Release 签名（GitHub Actions Secrets：`ANDROID_KEYSTORE_BASE64`、`CODA_STORE_PASSWORD`、`CODA_KEY_ALIAS`、`CODA_KEY_PASSWORD`），装过固定签名 `v0.1.2` 的设备可直接覆盖升级保留数据。
  - **证书公开指纹**：`SHA256: 8A:78:33:8D:3A:FC:2E:7B:A6:F1:4B:C6:E8:58:0C:21:9E:60:7D:D0:CD:94:E1:E8:FF:58:CA:D8:29:0F:A0:0D`
  - **本地备份路径**：`d:\antiwork\coda-android-keystore\coda-release.jks`（仓库外目录，请妥善留存；密码仅保存在同目录 `keystore-info.txt`，严禁入库或外传）。

## 2. CI 与发布记录
- **Push CI (`d9f3180`)**：Run [`51792404895`](https://github.com/moiran1/codamusic-for-android/actions/runs/51792404895) — `success`（`JVM Unit Tests` 1m29s，`Build Signed Release APK` 2m26s）。
- **Release CI (`v0.2.0`)**：Run [`51792985477`](https://github.com/moiran1/codamusic-for-android/actions/runs/51792985477) — `success`。
- **Release 页面**：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.2.0
- **APK 产物**：`codamusic-for-android.apk`（`50,164,548` 字节 / 约 47.8 MB，`sha256:28dc2a556fe2ed4ef3559615ba9fc39d5e230f650bc8f4e59b5deb7011077bde`，固定签名）。
- **历史版本**：
  - `v0.1.2`（`fe5d7ba`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.1.2（固定签名，`49,967,940` 字节）
  - `v0.1.1`（`c6d35df`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.1.1（临时签名，`49,918,508` 字节）
  - `v0.1.0`（`41e7952`）：https://github.com/moiran1/codamusic-for-android/releases/tag/v0.1.0（临时签名，`49,902,128` 字节）

## 3. 本轮变更（v0.2.0）
- **设计系统与 6 套主题**：精确还原鸿蒙 `Theme.ets` 全套色板（珊瑚玫红 / 极简纯白 / 冰川霓蓝 / 星夜紫韵 / 翡翠微光 / 晴空浅白），同步状态栏与导航栏图标深浅色；设置页升级为色块预览主题卡片。
- **全兼容动态封面流体光晕背景**：`FluidAmbientBackground` + `CoverHeroGradientBackground`（Coil 低分辨率取色 + `Palette` + `Canvas` 多层缓慢呼吸径向渐变），100% 兼容 Android 9~15 与卓易通。
- **全屏播放页彻底重塑**：下拉跟手收起、连续旋转黑胶盘与落针唱臂、`AudioWaveformVisualizer` 居中对称频谱条、`CodaProgressSlider` 超细轨道进度条、纯白主控圆钮、宽屏三段黄金底控舱、音质弹窗、`BlendMode.DstIn` 上下渐隐逐字卡拉 OK 歌词及 `[-0.1 0.0s +0.1] [译] [音]` 工具胶囊。
- **全站页面翻新**：首页（全部聚合 + 私人漫游/播放精选 + 歌单角标）、为你推荐（摘要大卡片 + 推荐歌单 + 推荐理由 + 已屏蔽管理弹窗）、聚合搜索（平台筛选 + 历史清空）、音乐库（三宫格图标卡片 + 红心渐变 Hero）、听歌统计（封面缩略图 + 彩色平台圆点进度条）、详情页（取色 Hero 背景）、设置页（统一 `CodaInputBox` 圆角输入盒）。
- **单元测试**：新增 `appTheme_mapsLegacyIdsAndDaylightFlag`。

## 4. 下一步（Milestone 2 候选）
- 真机体验 `v0.2.0` 全站视觉与横竖屏自适应细节，按反馈继续精修（如封面共享元素过渡、桌面小组件、更多播放页功能）。
- 离线下载管理（真·落盘文件管理、断点续传、空间统计与导入导出）。
- 为你推荐漫游续播与更细粒度数据源/歌单筛选同步。
