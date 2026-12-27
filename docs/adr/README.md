# 架构决策记录

Home KTV 的设计决定。每条记录写明背景、决定、理由和后果。决定变了就修订对应的记录并提高版本号，不删旧记录。

| 编号 | 决定 | 状态 |
|---|---|---|
| [0001](0001-native-android-tv-app.md) | 做原生 Android TV 应用，不 fork PiKaraoke | 已接受 |
| [0002](0002-youtube-extraction.md) | 取流用内嵌 yt-dlp，搜索用 NewPipeExtractor | 提议，待验证 |
| [0003](0003-download-then-play.md) | 先下载到电视本地再播，并预下载队列 | 提议，依赖 0002 |
| [0004](0004-tv-app-stack-and-player.md) | 电视端用 Kotlin + Compose for TV + Media3 ExoPlayer | 已接受 |
| [0005](0005-embedded-server-and-web-remote.md) | 手机端是电视内嵌服务器提供的网页 | 已接受 |
| [0006](0006-queue-rules.md) | 队列先到先得，支持顶歌和打乱 | 已接受 |
| [0007](0007-nickname-and-access.md) | 不设账号，昵称自动随机生成 | 已接受 |
| [0008](0008-song-charts.md) | 流行榜取自 Apple Music 公开榜单，经典歌单内置，另有本机"常唱" | 已接受 |
| [0009](0009-visual-design.md) | 视觉用"霓虹夜场"方案和"霓虹麦"图标 | 已接受 |
| [0010](0010-search-filters-and-preview.md) | "伴奏 / KTV / 原唱"是搜索关键词，预览在手机上播低清视频 | 已接受 |
| [0011](0011-phases-and-testing.md) | 先在 PC 上做完并验证，最后上电视真机调试 | 已接受 |
