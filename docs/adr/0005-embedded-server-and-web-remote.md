# 0005 手机端是电视内嵌服务器提供的网页，不做手机应用

- 状态：已接受
- 版本：1.0.0
- 日期：2026-12-27

## 背景

来家里的人要能马上点歌，不能要求他们装应用或注册。多个人同时操作同一个队列，各自手机上看到的内容要一致。

## 决定

- 电视应用内嵌 Ktor 服务器（CIO 引擎），端口 8080，只监听局域网地址。
- 电视画面上的二维码内容是 `http://<电视局域网 IP>:8080`。手机连同一个 Wi-Fi，扫码用浏览器打开。
- 点歌页是单页应用，用 Vite + Preact + TypeScript 开发，构建产物打包进应用的 assets。
- 电视应用是唯一的状态源。状态每次变化，通过 WebSocket 向所有手机推送完整快照。
- 修改操作走 REST 接口。

接口：

- `GET /api/state`、`/api/search`、`/api/suggest`、`/api/charts`、`/api/history`
- `POST /api/queue`（`position` 为 `end` 或 `next`）、`DELETE /api/queue/{id}`、`POST /api/queue/{id}/move`、`POST /api/queue/shuffle`
- `POST /api/player/skip | pause | resume | restart | pitch | volume`
- `WS /ws`

## 理由

- 网页不用安装，扫码即用。
- 推完整快照而不是增量：状态很小（一个队列加播放状态），手机端不需要处理消息丢失和乱序。

## 后果

- 手机必须和电视在同一个局域网。不支持外网点歌。
- 电视的 IP 变化不影响使用，二维码每次按当前 IP 生成。
- 局域网内任何人都能打开点歌页并控制播放（见 0007）。
- 点歌页有独立的前端构建步骤，Gradle 构建时要先构建它。
