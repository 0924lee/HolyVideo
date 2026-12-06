# HolyVideo

个人目录播放器。界面简体中文，Android 8.0+（minSdk 26）。应用名 **HolyVideo**（`com.holyvideo.app`）。

竖屏短视频默认铺满；横屏片子（如 16:9）竖拿时按比例完整显示在中间，也可手动转横屏。一屏一条，上下滑切换，当前条默认循环。

仓库不放 API 密钥，也不放 mp4。X 用目录里的远程 `http(s)` 直链；Telegram 用你自己登录的会话，按频道和消息编号临时缓存这一条；PikPak 用非官方接口，目录记文件编号，播放时再取地址。与 TikTok、X、Telegram、PikPak 或视频作者没有隶属关系。

当前开发版本 **1.7.141**（尚未发布，不是对外正式 OTA）。这次测试包的 versionCode 是 166，用来盖过已安装的 165。界面库 Miuix 0.9.5-rc01。交付包不可调试，只用调试证书的 v2 签名。

## 功能

- 自己导入或生成目录，本机保存
- 资源页管理多份目录：更新、改名、移除、播放；封面预览可关
- 播放页可选清晰度，只列出目录里已有的地址
- 设置里可改倍速、预取、缓存、主题，也可检测更新
- 可导入 Markdown、CSV 或 JSON，也可从 X、Telegram、PikPak 或网站添加，也可导入订阅

## 导入

在「资源」里选择导入方式。系统文件选择器可多选。支持 UTF-8（含 BOM）；不是合法 UTF-8 时再试 GB18030。原文件复制到应用私有目录，解析结果记在本机数据库。

**JSON** 播放 `best_mp4_url`，封面用 `preview_image_url`。一条帖子里的多段视频会拆成多条。多档可写 `variants`（也认 `video_info.variants`、`mp4_variants`、`sources`）。应用不编造地址，也不会向源头另要档位。

```json
{
  "meta": {},
  "posts": [
    {
      "account": "example",
      "id": "123",
      "url": "https://x.com/example/status/123",
      "videos": [
        {
          "media_type": "video",
          "preview_image_url": "https://pbs.twimg.com/...",
          "best_mp4_url": "https://video.twimg.com/....mp4"
        }
      ]
    }
  ]
}
```

**Markdown / CSV** 本身没有 mp4。表头要能认出账号和帖子链接。导入时按帖子 id 对接本次或以前导入的 JSON；对不上的显示「暂无直链」，可稍后重新匹配。

**从 X 生成**：填用户名、`@用户名` 或主页链接。贴整段 cookie 后只取 `auth_token` 和 `ct0`，登录状态加密留在本机。只保存元数据和直链，不下载视频。直链会过期，需要时再生成。

**从 Telegram 生成**：用官方 TDLib 和你自己的账号。`api_id` / `api_hash` 到 [my.telegram.org](https://my.telegram.org) 申请，应用内没有内置密钥。目录只存频道和消息编号，播放时再取数据。换设备需重新登录。

**从 PikPak 生成**：非官方接口。登录状态加密保存在本机。目录记文件编号，播放时再取地址。

## 播放

- 上下滑一页一条；横屏不响应上下滑，用「列表」换片
- 竖屏短视频铺满，横屏片子竖拿时完整显示、上下留黑边
- 右侧是隐藏、列表、清晰度和横/竖屏；静音在设置里
- 播放内核是 [GSYVideoPlayer](https://github.com/CarGuo/GSYVideoPlayer) 14.1.0（Media3 / ExoPlayer）

`video.twimg.com` 直链失效时，只影响这一条，可重试或打开原帖。

## 第一次打开

新安装后资料库是空的，需自行导入或生成。升级时只清掉仍是原样预装的示例目录；自己导入、采集、改过名或更新过的会留下。

## 构建

用 Android Studio 打开本目录（SDK 36，目标 API 36，`compileSdk` 37.2）。`local.properties` 不要提交。

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

## 免责声明

请只导入或生成你有权观看的内容，并遵守相关平台条款与当地法律。

## 更新记录

见 [docs/CHANGELOG.md](docs/CHANGELOG.md)。

## License

[MIT](LICENSE)。Copyright (c) 2026 [0924lee](https://github.com/0924lee)。
