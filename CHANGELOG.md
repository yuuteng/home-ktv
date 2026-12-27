# 更新日志

本文件记录 Home KTV 的每一次改动，用于日后排查问题。

**规则：每一次提交都要在这里追加一条，和改动放在同一个提交里。** 文档、配置、依赖升级也算。尚未定版本号的改动写在"未发布"下；发布时把它们移到新的版本号下并写上日期。重要的技术或产品决定另写一篇 ADR，见 [docs/adr](docs/adr/README.md)。

每条写清楚：改了什么、为什么改。修复问题时写明现象和原因，方便以后对照。

格式参照 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本号遵循[语义化版本](https://semver.org/lang/zh-CN/)。

## 未发布

### 新增

- 建立项目文档：11 篇架构决策记录（`docs/adr/`），覆盖原生应用路线、取流、播放策略、技术栈、手机点歌页、队列规则、昵称、推荐歌单、视觉、搜索与预览、开发阶段。
- 建立本更新日志和 `CLAUDE.md`，定下"每次提交都更新日志"的规则。

- 工程骨架：Gradle 多模块（`core`、`devserver`），版本目录 `gradle/libs.versions.toml`，Gradle wrapper 8.14.9。
- `core` 模块：数据模型；队列与播放状态机 `Engine`（先到先得、顶歌、移动、打乱、清空、切歌、暂停、重唱、升降调、音量、预下载后两首、下载失败自动跳过并在轮到时重试一次、重启后恢复队列）；JSON 文件存储；标题标签与搜索关键词拼接；榜单（Apple Music 三个地区、内置清单、"家里常唱"）；NewPipeExtractor 搜索与联想；Ktor 服务器（REST 接口、WebSocket 推送完整状态、点歌页静态文件）。
- `devserver` 模块：在 PC 上运行真实的引擎、服务器、搜索和榜单，下载和播放用模拟实现，供点歌页开发和测试。
- 测试：`core` 31 个单元测试。另有 3 个联网测试（`gradlew :core:test -Pnetwork`），2026-12-27 实测 YouTube 搜索返回 20 条、联想 8 条、三个榜单各 50 首。
- `web` 模块：手机点歌页（Vite + Preact + TypeScript，"霓虹夜场"方案）。三个标签页：点歌（搜索、联想、伴奏/KTV/原唱关键词、歌单入口、榜单、歌手、收藏、最近唱过）、已点（正在唱、队列、拖拽排序、顶歌、删除、打乱、清空）、遥控（重唱、暂停/继续、切歌、升降调、音量）。另有改昵称弹层（预填随机昵称，带"随机"按钮）和歌曲操作弹层。通过 WebSocket 接收完整状态，断线自动重连。浏览器返回键在点歌页的各级视图间后退。
- 测试：`web` 9 个单元测试（`pnpm test`）；5 个 Playwright 端到端测试（`pnpm e2e`，需先启动 `devserver`），覆盖搜索、点歌、顶歌、拖拽、打乱、遥控、榜单、昵称、收藏、两台手机同步。
- `app` 模块：电视端应用。`YtDlpProvider`（内嵌 yt-dlp 下载到本地，视频和音频各一个文件，4 GB 缓存按最近最少使用淘汰，每天检查一次 yt-dlp 更新）、`ExoPlayerAdapter`（Media3 ExoPlayer 合并播放两个文件，实时变调）、Compose 界面（待机、准备中、播放中、队列面板、点歌提示、二维码）、遥控器按键（确认键暂停，右键切歌，左键重唱，上下键升降调，菜单键看队列；切歌、重唱、退出需连按两次，防误触）。应用图标和电视主屏横幅用"霓虹麦"。点歌页由 Gradle 调 Vite 构建后打进 APK。
- `.gitattributes`：统一用 LF 换行。

### 变更

- ADR 0008 升到 1.1.0：流行榜和歌手清单改用 Apple Music 公开榜单接口（实测内地、台湾、香港各返回 50 首），不再全部人工整理。
- ADR 0004 升到 1.1.0：持久化从 Room 改为 JSON 文件。原因：数据量小，且同一份代码要能在 PC 上测试。同时补充了模块划分。
- ADR 0008 升到 1.2.0：歌手清单不再由地区榜生成。原因：地区榜反映的是当地人在听什么，内地榜前几名是周杰伦和孙燕姿，据此生成"内地歌手"会标错。
- Kotlin 从原定的 2.2 改为 2.5.0。现象：编译报 `Module was compiled with an incompatible version of Kotlin. The binary version of its metadata is 2.5.0, expected version is 2.2.0`。原因：NewPipeExtractor v0.27.2 用 Kotlin 2.5 编译。
- 界面不使用 `androidx.tv:tv-material`，改用 Compose 基础组件。原因：电视端没有需要焦点导航的控件，遥控器按键在 Activity 里统一处理。
- 实测确认：yt-dlp 在没有 ffmpeg 时一次调用留下 `<id>.f<格式>.mp4` 和 `<id>.f<格式>.m4a` 两个文件（PC 上验证），所以电视上不需要 ffmpeg。
- 发现 `youtubedl-android` 0.18.1 的 APK 里带有 `armeabi-v7a` 的 `libqjs.so`（QuickJS）。ADR 0002 担心的"32 位 ARM 上没有 JavaScript 运行时"很可能不成立，仍待电视上实测。
