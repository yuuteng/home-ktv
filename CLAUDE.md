# Home KTV

家用 KTV 的原生 Android TV 应用：手机扫码点歌，电视播放。设计决定见 [docs/adr](docs/adr/README.md)。

## 规则

- **每一次提交都要更新 `CHANGELOG.md`**，和改动放在同一个提交里，中文书写。文档、配置、依赖升级也算。写清楚改了什么、为什么改；修复问题时写明现象和原因。这份日志用于日后排查问题。
- 重要的技术或产品决定写成 ADR：新决定新增一篇并在 `docs/adr/README.md` 加一行；改变已有决定时修订原文、提高版本号、在文末"修订记录"里记一笔。
- 只在自家电视侧载使用，不上架应用商店。

## 环境

- 电视：TCL 欧版，Android 14，32 位 ARM（`armeabi-v7a`），无线 adb 地址 `192.168.1.159:5555`。
- 取流、播放、解码、变调、遥控器、电视界面必须在真电视上测，会占用电视屏幕，开始前先告知用户。
- 过渡期在用的 PiKaraoke 在 `I:\pikaraoke`，不属于本项目，不要改动。

## 构建和测试

工具都在 `I:\android-sdk`（JDK 21 在 `jdk/`，SDK 位置写在 `local.properties`，该文件不入库）。命令前先设 `JAVA_HOME=I:/android-sdk/jdk`。

- 核心测试：`./gradlew :core:test`；加 `-Pnetwork` 会真的访问 YouTube 和 Apple。
- PC 开发服务器：`./gradlew :devserver:run --args="8099 30"`（端口，模拟歌曲秒数）。下载和播放是模拟的，其余是真的。
- 点歌页：在 `web/` 里 `pnpm test`（单元）、`pnpm e2e`（Playwright，需开发服务器在 8099；设 `KTV_URL` 可指向别的地址）。
- 电视应用：`./gradlew :app:assembleDebug`，产物在 `app/build/outputs/apk/debug/app-debug.apk`。构建时会自动构建点歌页并打进 APK。
- 模拟器：`ANDROID_AVD_HOME=I:/android-sdk/avd I:/android-sdk/emulator/emulator.exe -avd ktv_tv -no-window -gpu host -port 5584`，再 `adb -s emulator-5584 forward tcp:8081 tcp:8080`。不要用 `-gpu swiftshader_indirect`，播放视频时模拟器会退出。
- 装到电视：`adb -s 192.168.1.159:5555 install -r app/build/outputs/apk/debug/app-debug.apk`。
- 排查电视上的问题：`adb logcat -s YtDlpProvider ExoPlayerAdapter KtvApp`。
