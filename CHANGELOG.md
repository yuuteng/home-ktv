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
- 在 PC 的 Android TV 模拟器（Android 14，x86，`I:\android-sdk\avd\ktv_tv`）上实测电视应用：真实搜索、yt-dlp 真实下载（一首歌约 5 秒）、ExoPlayer 合并播放 1080p、自然播完接下一首、遥控器按键、队列面板、待机页"最近唱过"。手机页的 5 个端到端测试对着模拟器里的应用也全部通过（`KTV_URL=http://localhost:8081 pnpm e2e`，需先 `adb forward tcp:8081 tcp:8080`）。
- `YtDlpProvider` 和 `ExoPlayerAdapter` 把下载失败、播放失败的原因写进 logcat（标签 `YtDlpProvider`、`ExoPlayerAdapter`）。之前引擎只提示"已跳过"，日志里看不到原因。
- **真机调试（2026-12-27，TCL 电视，Android 14，32 位 ARM）。** 安装、启动、yt-dlp 首次更新、搜索、下载、1080p 硬解播放（MediaTek 解码器）、遥控器按键（暂停、继续、升调、重唱、切歌、队列面板）全部通过。从点歌到开播约 6 秒。
- `NewPipeStreams`（`core`）：用 NewPipeExtractor 取视频和音频的地址，按 1 MB 分段、每个文件 4 段并行下载，文件名和 yt-dlp 的一致（`<id>.f<itag>.<ext>`），下载完才改成正式文件名。联网测试增加一项真实下载。
- 手机试听：歌曲操作弹层里的"试听"按钮，只在这台手机上播放这首歌的声音。服务器新增 `GET /api/preview/{videoId}`，由电视中转音频并透传 Range。
- 清理缓存：遥控页新增"设置"区，显示电视上下载了几首歌、占多少空间，"清理缓存"需点两次确认；正在唱的和排队中的歌不删。服务器新增 `GET /api/cache`、`POST /api/cache/clear`，`MediaProvider` 新增 `cacheInfo()`、`clearCache()`。
- 手机试看带画面：弹层里的按钮改为"试看"，播放 360p 画面和声音（静音 `<video>` 跟随 `<audio>`）。`/api/preview/{videoId}` 增加 `kind=video|audio`。原因：用户反馈只有声音不够。

### 修复

- **试看偶发失败。** 现象：部分歌曲点试看后报"暂时不能试看"，或画面一直不出来；同一首过几秒再直接请求又正常。原因：把手机的整文件 Range 请求原样转给 YouTube，会偶发 403 或连接卡住不出数据；另外画面和声音两个请求同时到，会各解析一次地址。修复：电视按 1 MB 分段向 YouTube 取（每段最多 4 次，超时 4 秒，中途失败换新地址续传）；同一首歌的地址只解析一次；手机端失败后自动重试两次。经电视中转实测 8 首，7 首正常，1 首画面卡住但有声音。

- **电视上点歌后要等约 90 秒才开播。** 现象：进度一直是 0%，约 85 秒后才开始下载，下载本身只要几秒；第二首同样慢。原因：yt-dlp 每首歌都要用 QuickJS 解一次 YouTube 的 JavaScript 校验，在这台 32 位 ARM 电视上一次约 70 秒，再加 Python 启动和解析约 13 秒。打开 yt-dlp 缓存没有改善，不需要 JavaScript 的客户端类型全部返回 403 或没有格式。修复：改用 NewPipeExtractor 取地址、应用自己下载，yt-dlp 只在这条路失败时才用（见 ADR 0002 1.0.0）。实测降到约 6 秒。

- **yt-dlp 运行时损坏后无法恢复。** 现象：下载立即失败，logcat 报 `CANNOT LINK EXECUTABLE ".../libpython.so": file offset for the library "libandroid-support.so" >= file size: 0 >= 0`。原因：设备在解压或更新 Python 时异常断电（这次是模拟器崩溃），文件被留成 0 字节；`youtubedl-android` 只在目录不存在时才解压，所以不会自己修复。修复：启动时检查运行时目录，发现 0 字节的 `.so` 或 `yt-dlp` 就整目录删除并重新解压。已在模拟器上人为清空一个文件验证。
- **运行时重新解压后一直用旧版 yt-dlp。** 现象：下载报 `Your yt-dlp version (2025.11.12) is older than 90 days` 和 `ERROR: 'NoneType' object has no attribute 'lower'`，而日志显示 `yt-dlp update: ALREADY_UP_TO_DATE, version 2026.12.12`。原因：APK 里自带的 yt-dlp 是 2025.11.12，解不了现在的 YouTube；库把"已下载的版本号"记在自己的 SharedPreferences（`youtubedl-android`）里，磁盘上的文件被换回旧版后记录没变，于是认为不需要更新。修复：删除运行时目录时一并清掉这份记录；另外下载失败时强制重新下载 yt-dlp（忽略库的记录，每小时最多一次）并重试一次。已在模拟器上验证：失败 → 更新 → 重试 → 开始播放。
- **第一首歌被预下载拖慢。** 现象：连点四首时，第一首 15 秒内没开始播。原因：当前歌和后两首同时下载，抢带宽。修复：当前歌下完开始播之后，才开始预下载后面的歌。

### 变更

- 歌曲操作弹层的按钮文字简化为"试看""点歌""顶歌""收藏"，去掉后面的解释（用户要求）。
- 播放时右下角的"下一首"不再常驻：只在下一首发生变化时显示 8 秒（有人点歌或顶歌、换歌后），以及本首还剩 20 秒时显示到结束。原因：常驻会挡住歌词（用户反馈）。已在电视上验证。
- 播放时左下角只留二维码，去掉"扫码点歌"四个字（用户要求）。
- ADR 0002 升到 1.0.0、0003 升到 1.0.0，状态改为已接受，写入真机实测数据。ADR 0010：预览改为只播声音的试听。

- ADR 0008 升到 1.1.0：流行榜和歌手清单改用 Apple Music 公开榜单接口（实测内地、台湾、香港各返回 50 首），不再全部人工整理。
- ADR 0004 升到 1.1.0：持久化从 Room 改为 JSON 文件。原因：数据量小，且同一份代码要能在 PC 上测试。同时补充了模块划分。
- ADR 0008 升到 1.2.0：歌手清单不再由地区榜生成。原因：地区榜反映的是当地人在听什么，内地榜前几名是周杰伦和孙燕姿，据此生成"内地歌手"会标错。
- Kotlin 从原定的 2.2 改为 2.5.0。现象：编译报 `Module was compiled with an incompatible version of Kotlin. The binary version of its metadata is 2.5.0, expected version is 2.2.0`。原因：NewPipeExtractor v0.27.2 用 Kotlin 2.5 编译。
- 界面不使用 `androidx.tv:tv-material`，改用 Compose 基础组件。原因：电视端没有需要焦点导航的控件，遥控器按键在 Activity 里统一处理。
- 实测确认：yt-dlp 在没有 ffmpeg 时一次调用留下 `<id>.f<格式>.mp4` 和 `<id>.f<格式>.m4a` 两个文件（PC 上验证），所以电视上不需要 ffmpeg。
- 发现 `youtubedl-android` 0.18.1 的 APK 里带有 `armeabi-v7a` 的 `libqjs.so`（QuickJS）。ADR 0002 担心的"32 位 ARM 上没有 JavaScript 运行时"很可能不成立，仍待电视上实测。
- ADR 0011 升到 2.0.0：按用户要求改为先在 PC 上做完并验证，最后上电视真机调试；验证增加了模拟器这一层。ADR 0002 升到 0.2.0，记录 QuickJS 的发现。
- 模拟器的 ARM 转译运行不了内嵌的 Python（`... libz.so.1.3.1 is for EM_ARM (40) instead of EM_386 (3)`），所以 32 位 ARM 上的 yt-dlp 只能在真电视上验证。x86 版本里 Python 和 QuickJS（`libqjs.so`）都正常工作。
- 需要知道：APK 自带的 yt-dlp 太旧，电视首次启动必须联网更新 yt-dlp（从 GitHub 下载约 3 MB）之后才能点歌。
