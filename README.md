[简体中文](README.md) · [繁體中文](docs/i18n/zh-Hant/README.md) · [日本語](docs/i18n/ja/README.md) · [한국어](docs/i18n/ko/README.md) · [English](docs/i18n/en/README.md) · [Español](docs/i18n/es/README.md) · [Русский](docs/i18n/ru/README.md) · [العربية](docs/i18n/ar/README.md)

<p align="center">
  <img src="./assets/readme/hero.svg" width="100%" alt="HolyVideo 主视觉：X、Telegram、PikPak、本地文件与插件源汇入播放卡片，旁边标注 LeePark">
</p>

<p align="center"><strong>个人自用的 Android 目录播放器：目录、播放和插件源放在同一个应用里。</strong></p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/UI-Compose%20%2B%20Miuix-3482FF?style=flat-square" alt="Compose + Miuix">
  <img src="https://img.shields.io/badge/inside-LeePark%20%2F%20Miuix-46B4E7?style=flat-square" alt="LeePark / Miuix">
  <img src="https://img.shields.io/badge/license-GPL--3.0-2EA44F?style=flat-square" alt="GPL-3.0">
</p>

> 本项目仅供成年人在本地法律允许的范围内使用。仓库不托管视频、图片、漫画或小说，也不内置 API 密钥、Cookie 或 mp4；内容来自用户自己导入的目录和源。HolyVideo 与 X、Telegram、PikPak、TikTok 及其他内容站点无隶属关系。

## 能做什么

应用有三个主要入口：

- 播放：导入的竖屏视频按一屏一条排列，上下滑切换。支持倍速、循环当前条、自动下一条、长按 2 倍速、滑到即播和记住播放进度。横屏视频在竖屏下按原始比例完整显示，不拉伸。
- 资源：管理多份目录，可以更新、改名、移除、批量处理和播放。来源包括 X、Telegram、PikPak、本地 Markdown / CSV / JSON、订阅清单、网站源和插件源。
- 秘密基地：从资源页右上角菜单打开内置的 LeePark。LeePark 是 Compose + Miuix 与 Rust 原生实现的插件式多源客户端，漫画、视频、小说、音声、小游戏和站点插件都在这里处理。

## 支持的来源

- X / Twitter：用用户名或主页链接生成目录。Cookie 只取 `auth_token` 和 `ct0`，登录态加密保存在本机。目录保存元数据和直链，不保存视频文件；直链过期后需要重新生成。
- Telegram：官方 TDLib，使用用户自己的 `api_id`、`api_hash` 和账号登录。目录只保存频道与消息编号，播放时再取数据；换设备后需要重新登录。
- PikPak：使用非官方接口，按文件编号取播放地址，登录态同样加密保存在本机。需要用户自己的 PikPak 账号。
- 本地文件：支持 Markdown、CSV 和 JSON。文本先按 UTF-8（含 BOM）解析，不行再按 GB18030 尝试。JSON 字段包括 `best_mp4_url`、`preview_image_url`、`variants` 等。Markdown / CSV 本身不带 mp4，导入时会按帖子 ID 与 JSON 目录配对。
- 订阅 / 网站源 / 插件源：粘贴 JSON、分享码、HTTPS 清单或插件源地址，确认后进入资源页。插件脚本可以访问网络，也可以读取所属站点的登录信息，只应安装可信来源。

## 第一次打开

新安装时资料库是空的，需要先导入一份目录：

1. 打开 **资源 → 右上角菜单 → 资源导入**，选择来源并导入或生成目录。
2. 回到 **播放** 页上下滑。清晰度只列出目录中已有的地址。
3. 需要浏览站点、看漫画或小说、安装插件时，进入 **资源 → 右上角菜单 → 秘密基地**。

升级只清理仍是原样预装的示例目录；自己导入、生成、改过名或更新过的目录会保留。

## 秘密基地（LeePark）

**秘密基地** 就是内置的 LeePark。宿主 HolyVideo 与内置 LeePark 都用 Compose + Miuix 实现，LeePark 的站点与媒体核心由 Rust 提供，两者分工如下：

<p align="center">
  <img src="./assets/readme/secret-base.svg" width="100%" alt="HolyVideo 宿主（Compose + Miuix）通过秘密基地入口连接独立 :leepark 进程中的 LeePark（Compose + Miuix / Rust）">
</p>

LeePark 运行在独立的 `:leepark` 进程中，和主播放进程分开，负责站点首页、详情、搜索、筛选、订阅、漫画、视频、小说、音声和小游戏。具体能用哪些内容，取决于安装的站点脚本和插件。宿主会把明暗、Monet 取色、模糊和液态玻璃设置同步给 LeePark；站点管理页可以按源选择更新，也能一键恢复内置源。更多说明见 [LeePark 原生核心说明](leepark-native/README.md)。

## 外观

宿主界面使用 Compose + Miuix，支持亮色和暗色主题。Android 12 及以上可以使用 Monet 取色，Android 13 及以上可以开启背景模糊和液态玻璃。底栏有迷你和固定两种形态，也可以设置自定义背景图。系统开启“移除动画”或进入性能降级后，效果会自动简化。

宿主界面为简体中文。LeePark 界面和本仓库的 README 有八种语言版本：简体中文、繁体中文、英文、日语、韩语、西班牙语、俄语和阿拉伯语。

## 构建

当前开发版 **1.0.0**（versionCode `287`），`minSdk 26`，默认只打 `arm64-v8a`。应用没有上架应用商店，仓库也没有官方 Release 包供直接下载。需要自行编译，或使用他人提供的测试包。

构建需要 Android SDK（`compileSdk 37.2`、`targetSdk 36`）和 JDK 17 或更高版本，还需要 Python 3、Rust / Cargo、Android NDK 和 `bash`。在 Windows 上请从 Git Bash 或 WSL 运行 Gradle。

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
./gradlew :app:assembleDebug
```

产物在 `app/build/outputs/apk/debug/app-debug.apk`。不调试的测试包运行 `./gradlew :app:assembleNodebug`，该变体使用官方 debug 签名，不适合发布到应用商店。正式发布构建使用 `:app:assembleRelease`，签名需要自行配置。`local.properties` 和密钥不要提交，仓库里也没有 API 密钥。如果 Gradle 找不到 Android SDK 或 NDK，先检查 `ANDROID_HOME`、`ANDROID_SDK_ROOT` 和 `ANDROID_NDK_HOME`。

## 常见问题

**视频一直转圈，或显示暂无直链？**
先检查网络和代理，再看目录里的直链是否已经过期。X 的直链会失效，刷新目录即可。站点源的问题可以到秘密基地检查插件是否需要更新。

**为什么资源页是空的？**
新安装默认是空的，需要到 **资源 → 右上角菜单 → 资源导入** 生成或导入目录。Telegram、PikPak 和 X 都需要用户自己的账号或密钥。

**能下载视频吗？**
X、Telegram 和 PikPak 这三种来源主要处理目录和元数据，默认不下载视频。LeePark 插件是否支持下载或离线阅读取决于插件实现。

**秘密基地与宿主是什么关系？**
秘密基地是 LeePark，它单独运行在 `:leepark` 进程中。宿主负责 HolyVideo 的目录和播放，LeePark 负责站点和插件；两者都用 Compose + Miuix，LeePark 的核心由 Rust 原生库提供，不再包含旧版跨平台引擎或 Dart 代码。

## 免责声明与许可

- 仅限成年人在当地法律允许的范围内使用。请自行确认有权观看相关内容，并遵守目标平台的服务条款。不得用它绕过付费墙，也不得违反当地法律。
- 内容来自第三方站点，或用户自己导入的目录与脚本；仓库不托管媒体文件或密钥，也不负责第三方内容、可用性和安全性。
- 与 X、Telegram、PikPak、TikTok 及其他内容站点无隶属或合作关系。相关商标与内容归各自主人所有。
- 本项目按 [GPLv3](LICENSE) 协议提供，并附有 OpenSSL 与 Google Play 服务库的链接例外，细节见 [LICENSE](LICENSE)。不保证任何站点或内容持续可用。发现 bug 时请带上版本号和复现步骤提交 [issue](https://github.com/0924lee/HolyVideo/issues)；如果已经修好，可以直接提交 [PR](https://github.com/0924lee/HolyVideo/pulls)。

## 致谢

感谢https://github.com/twobirdsfly/Hentai-Park项目和https://github.com/zxsos/HGhubX项目的付出（感觉像个缝合怪，不过也有自己的优化和创新）

<p align="center">
  <img src="./assets/readme/thanks.svg" width="100%" alt="致谢图：HolyVideo 感谢 Hentai-Park 与 HGhubX 两个项目的付出、启发与参考">
</p>

更新记录：[docs/CHANGELOG.md](docs/CHANGELOG.md)

Copyright (c) 2026 [0924lee](https://github.com/0924lee)
