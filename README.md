# Home KTV

家用 KTV 点歌系统：一个装在 Android TV 上的应用，加一个手机扫码打开的点歌页。电视负责下载和播放，手机负责搜歌、点歌、排队和遥控。

只为自己家的电视做的，不上架任何应用商店。

## 截图

都是在真机上截的：TCL 电视（Android 14）和手机浏览器。

### 电视

| 待机：扫码点歌 | 播放中 | 按菜单键看队列 |
| --- | --- | --- |
| ![电视待机页](docs/images/tv-idle.jpg) | ![电视播放中](docs/images/tv-playing.jpg) | ![电视队列面板](docs/images/tv-queue.jpg) |

播放时画面上只留歌名、进度和左下角的二维码。"下一首"只在有人点歌和这首快唱完时出现，不挡歌词。

### 手机

| 点歌首页 | 搜索 | 试看 |
| --- | --- | --- |
| ![点歌首页](docs/images/phone-home.jpg) | ![搜索结果](docs/images/phone-search.jpg) | ![试看](docs/images/phone-preview.jpg) |

| 歌手 | 已点 | 遥控 |
| --- | --- | --- |
| ![歌手页](docs/images/phone-artists.jpg) | ![已点队列](docs/images/phone-queue.jpg) | ![遥控](docs/images/phone-remote.jpg) |

## 功能

- 电视待机页显示二维码，手机连同一个 Wi-Fi 扫码即可点歌，不用装应用、不用注册。
- 搜索 YouTube 上的歌曲，可以加"伴奏 / KTV / 原唱"关键词；点歌前能在手机上试看。
- 推荐歌单：内地、台湾、香港、欧美热门榜（Apple Music 公开榜单），经典歌单，内地、港台、欧美歌手，家里常唱。
- 队列先到先得，支持顶歌、拖动排序、打乱、删除、清空；排队的歌提前下载好，切歌不用等。
- 遥控：暂停、重唱、切歌、拖动进度、升降调（±6 个半音）、音量。电视遥控器也能做这些。
- 歌曲下载到电视本地再播放，没有广告；本地缓存上限 4 GB，自动淘汰最久没唱的。

麦克风不经过这个应用，直接接音响。

## 结构

| 目录 | 内容 |
| --- | --- |
| `core` | 纯 Kotlin：数据模型、队列与播放状态机、内嵌的 Ktor 服务器（REST + WebSocket）、搜索、取流与下载、榜单 |
| `app` | Android TV 应用：Media3 ExoPlayer 播放、Compose 界面、遥控器按键、yt-dlp 备用下载 |
| `web` | 手机点歌页：Vite + Preact + TypeScript，构建后打进 APK，由电视上的服务器提供 |
| `devserver` | 在 PC 上运行真实的服务器和搜索，下载和播放用模拟实现，用来开发和测试点歌页 |
| `docs/adr` | 架构决策记录，每个重要决定的背景、理由和后果 |

## 构建和测试

需要 JDK 21、Android SDK（`local.properties` 里写 `sdk.dir`）、Node.js 和 pnpm。

```
./gradlew :core:test                  # 单元测试
./gradlew :core:test -Pnetwork        # 另含真实联网的测试（YouTube、Apple Music）
cd web && pnpm install && pnpm test   # 点歌页单元测试
./gradlew :devserver:run --args="8099 30"   # PC 上的开发服务器
cd web && pnpm e2e                    # 浏览器端到端测试，需要先启动上面的开发服务器
./gradlew :app:assembleDebug          # 生成 APK
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## 说明

- 歌曲来自 YouTube，取流方式不符合 YouTube 的服务条款。本项目只用于个人在家里使用，请不要用于公开或商业场合。
- YouTube 改动接口时可能暂时点不了新歌，已经下载的歌不受影响。
- 每一次改动都记在 [CHANGELOG.md](CHANGELOG.md)。
