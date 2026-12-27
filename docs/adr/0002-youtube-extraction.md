# 0002 取流用内嵌 yt-dlp，搜索用 NewPipeExtractor

- 状态：提议（待第 0 阶段在电视上验证）
- 版本：0.2.0
- 日期：2026-12-27

## 背景

歌曲来源是 YouTube。应用要做两件事：按关键词搜索，以及拿到某个视频的音视频数据。

调试 PiKaraoke 时看到的现状：

- YouTube 对不同客户端返回不同结果。`android` 客户端只给 SABR 格式，拿不到地址；默认客户端、`mweb`、`android_vr` 给的地址直接取会返回 403；当时只有 `tv_simply` 和 `web_embedded` 的地址能取到数据。
- 旧版 yt-dlp（2026.10.21）解不开当前的签名校验，升到 2026.12.12 才行。新版 yt-dlp 解 YouTube 还需要一个 JavaScript 运行时。
- 电视是 32 位 ARM（`armeabi-v7a`），内存 2.4 GB。

## 决定

- 取流和下载：在应用里内嵌 yt-dlp，通过 `youtubedl-android` 库调用。应用启动时检查并更新 yt-dlp。
- 搜索和搜索联想：用 NewPipeExtractor（v0.27.2）。2026-12-27 在 PC 上实测：搜索返回 20 条，联想返回 8 条。
- 两者都放在一个 `Extractor` 接口后面，可以替换。

## 理由

- yt-dlp 跟进 YouTube 改动最快，PiKaraoke 用的就是它，可靠性和现在一样。
- 搜索很频繁，每次都启动 Python 太慢。NewPipeExtractor 是纯 JVM，能直接返回标题、频道、时长和缩略图。

## 后果

- 这是整个项目最大的不确定项：yt-dlp 需要的 JavaScript 运行时在 32 位 ARM 的 Android 上是否可用。`youtubedl-android` 0.18.1 的 APK 里带有 `armeabi-v7a` 的 `libqjs.so`（QuickJS），说明库作者已经考虑了这一点，但它在这台电视上能否解开 YouTube 的校验还没有实测。真机调试时验证，同时测 Python 启动耗时和下载速度（见 0011）。
- 备用顺序：yt-dlp 不可用时，改用 NewPipeExtractor 取流；仍不行，就保留 PC 只负责下载，电视应用负责其余部分。走到备用方案时要修订本条和 0003。
- 取流方式违反 YouTube 服务条款，只限自用。
- YouTube 改接口时应用可能暂时不能点新歌，已缓存的歌不受影响（见 0003）。

## 修订记录

- 0.2.0（2026-12-27）：记录 QuickJS 的发现和 PC 上的搜索实测结果；验证改到真机调试阶段。
- 0.1.0（2026-12-27）：初版。
