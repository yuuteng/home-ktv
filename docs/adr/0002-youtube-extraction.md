# 0002 取流和搜索都用 NewPipeExtractor，yt-dlp 作备用

- 状态：已接受（2026-12-27 在电视上实测）
- 版本：1.1.0
- 日期：2026-12-27

## 背景

歌曲来源是 YouTube。应用要做两件事：按关键词搜索，以及拿到某个视频的音视频数据。

调试 PiKaraoke 时看到的现状：

- YouTube 对不同客户端返回不同结果。`android` 客户端只给 SABR 格式，拿不到地址；默认客户端、`mweb`、`android_vr` 给的地址直接取会返回 403；当时只有 `tv_simply` 和 `web_embedded` 的地址能取到数据。
- 旧版 yt-dlp（2026.10.21）解不开当前的签名校验，升到 2026.12.12 才行。新版 yt-dlp 解 YouTube 还需要一个 JavaScript 运行时。
- 电视是 32 位 ARM（`armeabi-v7a`），内存 2.4 GB。

2026-12-27 在电视上实测内嵌 yt-dlp（2026.12.12，`youtubedl-android` 0.18.1）：

- yt-dlp 能跑：Python 能启动，QuickJS（`libqjs.so`）能解开 YouTube 的校验，首次启动自动更新成功，下载速度约 3.7 MiB/s。
- 但太慢：从点歌到开播约 90 秒。其中 QuickJS 解一次校验约 70 秒，Python 启动加解析约 13 秒，下载本身只要几秒。
- 这 70 秒省不掉：打开 yt-dlp 的缓存目录后第二首仍然要重新解；换成不需要 JavaScript 的客户端类型（`visionos`、`android_vr`、`ios`、`tv_simply`、`web_embedded`、`android`、`mweb`、`web_safari`）则全部是 403 或没有可用格式。

同一天实测 NewPipeExtractor v0.27.2 取流：在 PC 上 1 到 3 秒返回 1080p H.264 视频和 AAC 音频的地址；在电视上从点歌到开播约 6 秒，三首歌 17 秒全部下完。

## 决定

- 搜索、搜索联想、取流地址都用 NewPipeExtractor（`core` 模块的 `NewPipeSearch`、`NewPipeStreams`）。
- 文件由应用自己下载：按 1 MB 分段发 Range 请求，每个文件同时 4 段。分段是必须的：整文件请求会被 YouTube 限到接近播放速度；实测音频用 4 MB 分段时一段要 13 到 32 秒，还出现过 403，1 MB 分段稳定。
- 内嵌的 yt-dlp 保留为备用：NewPipeExtractor 这条路失败时自动改用 yt-dlp 下载同一首歌。应用启动时仍然检查并更新 yt-dlp。
- 视频优先选不超过 1080p 的 H.264，其次任意不超过 1080p 的编码；音频优先 AAC，并排除配音音轨。

- 应用里所有联网请求走同一个 OkHttp 客户端（`core` 的 `Http`），只连 IPv4 地址；yt-dlp 备用路径加 `--force-ipv4`。原因有两个：YouTube 的流地址绑定取地址时的 IP，电视同时有 IPv4 和 IPv6，取地址和下载走了不同协议就会 403（之前"下到一半 403"的来源之一）；YouTube 对家里的 IPv4 和 IPv6 分别做机器人判断。

## 理由

- 快了一个数量级（6 秒对 90 秒），而且搜索本来就用这个库，不增加依赖。
- yt-dlp 跟进 YouTube 改动最快，还能在电视上自己更新；NewPipeExtractor 要重新打包应用才能升级。两条路都留着，一条坏了另一条还能用，只是慢。

## 后果

- NewPipeExtractor 失效时，每首歌要等一分半钟。出现这种情况说明该升级 NewPipeExtractor 并重新安装应用了；logcat 里有 `fast download of <id> failed; falling back to yt-dlp`。
- 安装包里仍然带着 Python 和 yt-dlp（约 50 MB）。
- 短时间内请求太多会触发 YouTube 的机器人校验。2026-12-27 开发时密集跑自动化测试（一天几百次取流），电视的 IPv6 地址开始收到 `LOGIN_REQUIRED: Sign in to confirm that you're not a bot`，NewPipeExtractor 和 yt-dlp 同时失效；同一时间家里的 IPv4 地址正常。改走 IPv4 后恢复。教训：对着真实 YouTube 的测试要控制次数，日常点歌的量不会触发。
- 取流方式违反 YouTube 服务条款，只限自用。
- YouTube 改接口时应用可能暂时不能点新歌，已缓存的歌不受影响（见 0003）。

## 修订记录

- 1.1.0（2026-12-27）：所有联网请求统一只走 IPv4；记录 YouTube 机器人校验的教训。
- 1.0.0（2026-12-27）：真机实测后改为 NewPipeExtractor 取流、应用自己分段下载，yt-dlp 降为备用。原因是 yt-dlp 在电视上每首歌要约 90 秒。
- 0.2.0（2026-12-27）：记录 QuickJS 的发现和 PC 上的搜索实测结果；验证改到真机调试阶段。
- 0.1.0（2026-12-27）：初版。
