[简体中文](README.md) · [繁體中文](docs/i18n/zh-Hant/README.md) · [日本語](docs/i18n/ja/README.md) · [한국어](docs/i18n/ko/README.md) · [English](docs/i18n/en/README.md) · [Español](docs/i18n/es/README.md) · [Русский](docs/i18n/ru/README.md) · [العربية](docs/i18n/ar/README.md)

<h1 align="center">HolyVideo</h1>

<p align="center">
  <img src="design/icon/foreground-master.png" width="96" alt="HolyVideo 图标">
</p>

<p align="center"><strong>一个很个人的 Android 目录播放器：外面是 Compose，里面还住着一个 Flutter。</strong></p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/UI-Compose%20%2B%20Miuix-3482FF?style=flat-square" alt="Compose + Miuix">
  <img src="https://img.shields.io/badge/inside-LeePark%20%2F%20Flutter-46B4E7?style=flat-square&logo=flutter&logoColor=white" alt="LeePark / Flutter inside">
  <img src="https://img.shields.io/badge/license-MIT-green?style=flat-square" alt="MIT">
</p>

> **先把话说前头**：本项目只适合成年人在当地法律允许的范围内使用。你导入或生成什么，就得自己确保有权限看、站点条款没意见、当地法律也点头。仓库本身不托管任何视频、图片、漫画或小说，也不内置 API 密钥、Cookie 和 mp4。HolyVideo 与 X、Telegram、PikPak、TikTok 以及各路内容站点没有任何隶属关系——真要说关系，也就是偶尔被它们的验证码和失效链接气到。

## 这玩意儿是什么

说人话：HolyVideo 是个自用向 Android 客户端，底部就三个页签——**播放、资源、设置**：

- **播放**：刷你导入的竖屏视频，一屏一条，上下滑。横屏片子竖着拿时会乖乖缩进屏幕中间留黑边，不会把演员拉成一张饼。
- **资源**：目录大仓库。X、Telegram、PikPak、本地 Markdown/CSV/JSON、订阅源，以及网站源和插件源都从这里进门；更新、改名、移除、播放一条龙，忙的时候还能排队批量收拾。
- **设置**：倍速、循环、自动下一条、长按二倍速、滑到就播、记住进度、缓存上限，还有主题和一堆开关，专治各种手痒。

资源页右上角菜单里还藏着个 **「秘密基地」**：点进去是内置的 LeePark——一个 Flutter 写的多源客户端。漫画、视频、小说、音声、网页小游戏能玩到多少，全看你装了哪些站点脚本或插件；站点管理、搜索、订阅、翻译、内容过滤这些杂活也归它管。等于这个 APK 里同时住着 Compose 房东和 Flutter 房客，目前俩人相处还算和睦。

> 当前开发版 **1.7.256**（versionCode `281`），`minSdk 26`，默认只打 `arm64-v8a`。它没上架任何应用商店，也没有官方 Release 包供你点一下下载；想用就自己编译，或者找信得过的人要测试包。更碎的版本记录在 [docs/CHANGELOG.md](docs/CHANGELOG.md)。

## 它到底能干啥

| 功能 | 人话版说明 |
| --- | --- |
| X 目录 | 填用户名或主页链接，贴上自己的 Cookie 后只取 `auth_token` 和 `ct0`，登录态加密留在本机。目录存元数据和直链，视频不落盘；直链过期就重新生成，别跟 X 的 CDN 赌气。 |
| Telegram 目录 | 官方 TDLib，用你自己的 `api_id`、`api_hash` 和账号登录。目录只记频道与消息编号，播放时再去取数据；换设备得重新登录，TDLib 不认脸。 |
| PikPak 目录 | 走非官方接口，目录记文件编号，播放时再取地址；登录态同样加密存在本机。接口哪天抽风就去看看依赖更新，属于“且用且珍惜”系列。 |
| 本地文件导入 | Markdown、CSV、JSON 都收。UTF-8（带 BOM 也认）搞不定就换 GB18030 再试。JSON 认 `best_mp4_url`、`preview_image_url`、`variants` 等字段；Markdown/CSV 本身装不下 mp4，会按帖子 ID 去找之前或这次导入的 JSON 对账，对不上就老实写「暂无直链」。 |
| 订阅 / 网站源 | 粘贴 JSON、分享码、HTTPS 清单或插件源地址，确认后进资源页。来源写得清楚才收，来路不明的脚本请自己多长个心眼。 |
| 播放体验 | 竖屏上下滑，一屏一条；横屏按比例完整显示；循环当前、自动下一条、长按 2 倍速、滑到就播、记住进度、预取下一条、X 播放器预热。内核是 [GSYVideoPlayer](https://github.com/CarGuo/GSYVideoPlayer) 14.1.0（Media3 / ExoPlayer）。 |
| 秘密基地（LeePark） | 插件式多源客户端：站点首页、详情、搜索、筛选、订阅、漫画、视频、小说、音声和游戏，具体支持什么看站点脚本和 [LeePark 文档](leepark/docs/DEVELOPMENT.md)。界面跟着宿主同步明暗、Monet、模糊和液态玻璃，跑在独立的 `:leepark` 进程里，和主播放器互不抢解码器。 |
| 外观 | 宿主是 Compose + Miuix 0.9.5-rc06：亮/暗主题、Android 12+ Monet 取色、Android 13+ 背景模糊与液态玻璃、迷你或固定底栏、自定义背景图。性能吃紧或系统要求“移除动画”时会自动收敛，不至于为了好看把手机烤熟。 |
| 语言 | 宿主界面是简体中文；内置 LeePark 带八种语言界面（简繁中文、英语、日语、韩语、西班牙语、俄语、阿拉伯语），这份 README 也凑齐了八种。 |

## 支持哪些来源（以及各自的脾气）

- **X / Twitter**：适合刷短视频和看图；直链会过期，重新生成或更新目录时再取。只保存目录信息，不下载视频。
- **Telegram**：需要自己的 API 凭据和登录；目录存频道与消息编号，播放时才去取；换设备重新登录，别指望它记得你的手机号。
- **PikPak**：需要自己的账号登录；只存文件编号；非官方接口，能用的时候多用用。
- **本地文件**：适合从别处导出的目录；JSON 直接带直链，Markdown/CSV 依赖导入的 JSON 配对。
- **网站源 / 订阅 / 插件**：都来自你自己导入的源。脚本不是大白菜，别见着链接就装；装完不好用先看源作者有没有更新。

第一次打开资料库是空的，这不是 bug，是给你留的填空题。去「资源」右上角菜单里导入或生成一份目录吧。升级时只会清掉仍是原样预装的示例目录；你自己导入、生成、改过名或更新过的目录会留着。

## 构建这头怪物

先备齐这些家伙：

- Android Studio / Android SDK（`compileSdk 37.2`、`targetSdk 36`），JDK 17 或更高
- Flutter 3.50.x（Dart ≥ 3.14.0）——LeePark 模块要用，并且 `FLUTTER_ROOT` 或 `PATH` 得让 Gradle 找得到
- Python 3（Flutter 模块脚本会拿它给 WebView 打个小补丁）
- Rust / Cargo、Android NDK 和 `bash`：`cms-tls` 与 QuickJS 这两个本地库要在构建时现做。Windows 用户请从 Git Bash 或 WSL 里跑，别在 `cmd` 里硬刚
- 能联网拉依赖的网络，以及等第一次编译的耐心。第一次跑 Gradle 会顺带把 LeePark AAR、`cms-tls`、QuickJS 都折腾出来，泡碗面的功夫大概率不够

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export FLUTTER_ROOT="$HOME/flutter"   # 改成你自己的 Flutter 路径
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

产物在 `app/build/outputs/apk/debug/app-debug.apk`。想要不调试的测试包就跑 `./gradlew :app:assembleNodebug`（用的是那套官方 debug 签名，别拿它当商店发布版）；正式发布构建是 `:app:assembleRelease`，签名的锅自己背。`local.properties` 不进仓库，密钥也别往里塞——仓库里确实没有 API 密钥，不用拿着放大镜找。

在 Android Studio 里直接打开根目录也能跑。Gradle 会把 `:leepark` 的 AAR 当作本地 Maven 仓库的一部分；它要是嚷嚷找不到，先看看 `FLUTTER_ROOT` 和 `ANDROID_HOME` 有没有配好，或者先在命令行跑一次让它把缓存喂饱。

## 常见翻车现场

**视频一直转圈 / 显示暂无直链？**
先查网络和代理，再看目录里那条是不是过期直链。X 的直链本来就短命，更新一下目录；网站源的话去「秘密基地」看看站点自己有没有更新，或者等源作者修。脚本源和原站改版都会让链接失灵，不是 HolyVideo 在偷偷罢工。

**为什么资源页空空如也？**
新装默认空，得自己去「资源 → 右上角菜单 → 资源导入」生成或导入目录。Telegram、PikPak、X 都要自己的账号或密钥，仓库不内置公共账号。原样预装的示例目录会在升级时清掉，别大惊小怪。

**为什么 APK 里还住了个 Flutter？**
因为「秘密基地」就是 LeePark。它住在独立的 `:leepark` 进程里：主应用管目录和播放，它管站点和插件。副作用是包体积没有纯 Compose 小 demo 那么苗条；好处是站点功能更新时不用把宿主整锅重炖。

**能下载视频吗？**
X / Telegram / PikPak 这条路主要是目录和元数据，不往仓库里囤视频，也不默认下载。LeePark 站点里如果插件支持下载或离线阅读，那是另一套能力；能不能下、下得完不完整，看站点脚本和你的存储空间。

**站点脚本要登录信息怎么办？**
在对应站点里正常登录，Cookie / 会话只存在本机。别把带账号 Cookie 的日志、备份或截图发到 issue 里。项目也不替你擅自评论或发弹幕（需要你确认的操作，页面会先问一声）。

**构建报错找不到 Flutter，或者 `buildLeeParkAar` 失败？**
先确认 `flutter --version` 能看到 3.50.x、`FLUTTER_ROOT` 指向 SDK 根目录、`ANDROID_HOME` 指向 Android SDK；Windows 上确保从 Git Bash 或 WSL 调 Gradle。还不行就把 `.gradle` 和 `leepark/.android` 删了重来，程序员和缓存总得有一个先低头。

## 免责声明

- 仅限成年人在当地法律允许的范围内使用；请自行判断内容是否适合你、你是否有权观看。
- 只导入或生成你有权访问的内容，并遵守目标平台的服务条款；别拿它当绕过付费墙或法律限制的万能钥匙。
- 所有内容来自第三方站点或你自己导入的目录与脚本。仓库不托管任何媒体文件或密钥，也不对第三方站点的内容、可用性、安全性负责。
- 与 X、Telegram、PikPak、TikTok 及任何内容站点没有隶属或合作关系；相关商标与内容归各自主人。
- 本项目按 MIT 协议“原样”提供，不保证你能刷到想刷的内容，也不保证任何站点明天不抽风。出问题请带着版本号和复现步骤提 issue，别寄刀片。

## 更新记录与许可证

更新记录：[docs/CHANGELOG.md](docs/CHANGELOG.md)（比版本号还能唠）。

许可证：[MIT](LICENSE)。Copyright (c) 2026 [0924lee](https://github.com/0924lee)。

## 题外话

起初只是个自己用的目录播放器，后来目录越来越多、站点越来越花，HolyVideo 认领了 Compose 外壳，LeePark 也搬进了 Flutter 侧屋，事情就慢慢长成了现在这样。中间少不了各路 AI 搭把手——它们写代码时灵光得像开了挂，翻车时也能把编译器气到沉默；今天能跑就谢天谢地，明天坏了就修。发现 bug 欢迎带着日志来 [提 issue](https://github.com/0924lee/HolyVideo/issues)，顺手修好了更欢迎直接甩 [PR](https://github.com/0924lee/HolyVideo/pulls)。实在不想写代码，也可以去喝口水，回来也许新版本已经修好了。
