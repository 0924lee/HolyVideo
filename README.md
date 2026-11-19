# HolyVideo

本地视频播放器。竖屏短视频默认铺满屏幕；横屏片子（例如 16:9）在竖着拿手机时按比例完整显示在中间。也可以手动转成横屏播放。交互仍是一屏一条、上下滑切换、当前条循环。界面是简体中文。安装后的应用名是 **HolyVideo**（`com.holyvideo.app`）。

这是个人目录播放器。它不抓取 X，不含 API 密钥，也不在仓库里放 mp4。播放用的是目录里的远程 `http(s)` 直链。应用和 TikTok、X 或视频作者都没有隶属关系。

## 播放器

选用 [GSYVideoPlayer](https://github.com/CarGuo/GSYVideoPlayer) **14.1.0**（Apache-2.0，2026-11-11 仍在维护）：

- 专门的 Android 播放框架，星标高，近期仍有发布。
- 通过 `gsyvideoplayer-exo2` 使用 **Media3（ExoPlayer）** 内核，而不是自写播放器。
- 支持列表连续播放、循环、自定义请求头，以及边播边缓存。
- 没有打进 IJK 的 native so。内核固定为 Media3，安装包更小。

没有用 JiaoZiVideoPlayer（已归档）或 DKVideoPlayer（2024 年中之后基本停更）做主框架。

`video.twimg.com` / `pbs.twimg.com` 的链接会过期或返回 403。播放时带一个常见的手机浏览器 User-Agent，并先尝试 `Referer: https://x.com/`。失败后会去掉 Referer 再试一次。仍然失败时，这一条显示重试和「打开原帖」，滑动到下一条不受影响。

## 用 Android Studio 打开

1. 安装 Android Studio（带 Android SDK 36）。
2. 用 **Open** 打开本目录，等 Gradle 同步完成。
3. 如果提示找不到 SDK，在本机 `local.properties` 里写上：

```properties
sdk.dir=/你的/Android/Sdk
```

`local.properties` 不要提交。

4. 选一个模拟器或真机，运行 `app`。

最低系统是 Android 8.0（API 26），目标是 API 36。深色、全屏。播放页默认锁竖屏，点「横屏」后才转到横屏。

## 打 debug APK

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

产物：

```text
app/build/outputs/apk/debug/app-debug.apk
```

本仓库这次构建的副本也在 `artifacts/app-debug.apk`（不提交进 git）。

单元测试覆盖 Markdown / CSV / JSON 解析、按帖子 id 和 `media_key` 去重，以及表格和 JSON 直链的对接。

## 第一次打开

应用里已经带了两份真实目录，第一次打开会进入**奶咪**：

| 文件 | 名称 | 内容 |
| --- | --- | --- |
| `app/src/main/assets/catalogs/naimi.json` | 奶咪 | 197 条帖子、200 个画面，账号是 Anaimiya 和 Anaimiya2 |
| `app/src/main/assets/catalogs/fxhmrw.json` | FXHMRW | 666 条视频帖 |

名称里带「奶咪」的目录会优先打开。库里可以再切到 FXHMRW，或切到「全部」。如果奶咪已经从资料库移除，就改开还在的内置目录；一份都不剩时进入「全部」。资料库里每份内置目录都有「移除」。移除后下次打开不会自动装回来，想再看就用原来的 JSON 重新导入。已经导入的其它目录，以及它们还用得到的直链索引，不会跟着被清掉。

这些 JSON 只保存远程播放地址，仓库里没有 mp4。直链过期后，这一条会显示重试和「打开原帖」，其余视频照常滑。

之后仍然可以用系统文件选择器继续导入 Markdown、CSV 或 JSON，和内置目录放在一起。表格没有 mp4 时，会按帖子 id 去对接内置或后来导入的 JSON。

## 导入

HolyVideo 里可以导入多个创作者、多个文件。系统文件选择器（SAF）可多选。支持 UTF-8 和带 BOM 的 UTF-8；如果不是合法 UTF-8，会再按 GB18030 试一次。

导入后的原文件会复制到应用私有目录，解析结果记在本机 Room 数据库里。没有账号、没有服务器。

### JSON（可直接播放）

`videos.json` 这种：

```json
{
  "meta": {},
  "posts": [
    {
      "account": "Anaimiya",
      "id": "123",
      "url": "https://x.com/Anaimiya/status/123",
      "caption": "文案",
      "created_at_shanghai": "2026-02-01 12:00:00",
      "possibly_sensitive": true,
      "videos": [
        {
          "media_key": "7_1",
          "media_type": "video",
          "duration_ms": 15000,
          "duration": "0:15",
          "preview_image_url": "https://pbs.twimg.com/...",
          "best_mp4_url": "https://video.twimg.com/....mp4"
        }
      ]
    }
  ]
}
```

播放 `best_mp4_url`。封面用 `preview_image_url`，直到画面出来。一条帖子里的多段视频会拆成多条竖屏项，动图（`animated_gif`）也播。

只有 `best_mp4_url` 的旧文件仍然是一档。想提供多档时，在同一个视频对象里加上真实地址，二选一即可：

```json
"variants": [
  {
    "url": "https://video.twimg.com/.../1080x1920/a.mp4",
    "width": 1080,
    "height": 1920,
    "bit_rate": 10368000,
    "content_type": "video/mp4"
  },
  {
    "url": "https://video.twimg.com/.../480x852/b.mp4",
    "width": 480,
    "height": 852,
    "bit_rate": 2176000,
    "content_type": "video/mp4",
    "label": "480p"
  }
]
```

也认 X 媒体对象上的 `video_info.variants`（`url` / `bitrate` / `content_type`），以及 `mp4_variants`、`sources`。`bit_rate` 是比特每秒。地址路径里的 `1080x1920` 只用来给**这一条已有地址**补充分辨率，不会拿去拼出另一条链接。

和 `best_mp4_url` 同时出现的 `application/x-mpegURL` 播放列表不会被当成额外一档。如果一条视频一个 mp4 都没有、只给了 m3u8，就只保留这个播放列表。

内置的奶咪和 FXHMRW JSON 都只有 `best_mp4_url`、宽高和 `best_mp4_bit_rate`，没有第二档。清晰度菜单就只列出这一条，并说明更低清晰度不在目录里。应用不编造 `720x1280` 这类地址，也没有 X 的接口凭据，不能再向源头请求其它档。

库里的 **导入 JSON 并播放** 会在导入后直接进入这份目录。播放页右上角的导入按钮也会在导入后切到最后一份。

### Markdown

按年份拆开或合并成一张表都可以，表头需要能认出「账号」和「帖子 / 标题 / 原帖链接」：

```markdown
| 账号 | 发帖时间（上海时区） | 时长 | 帖子 |
| --- | --- | --- | --- |
| Anaimiya | 2026-02-01 12:00:00 | 0:15 | [文案](https://x.com/Anaimiya/status/123) |
```

也支持「标题」和「原帖链接」分成两列。最后一列可以是 `[文案](https://x.com/用户/status/数字)`，`twitter.com` 也可以。

### CSV

表头：`账号, 发帖时间（上海时区）, 时长, 标题, 原帖链接`。标题里可以有逗号和引号。

Markdown 和 CSV **本身没有 mp4**。导入时会按帖子 id 去对接：

1. 这次一起选中的 JSON
2. 以前导入过的 JSON
3. 内置在 assets 里的 JSON

对上之后，一条帖子有几段视频就展开成几条。对不上的行会留下来，显示「暂无直链」，可以打开原帖，也可以在稍后导入 JSON 之后点「重新匹配」。同一条帖子加 `media_key` 只保留一份，优先留有直链的那份。列表按上海时间从新到旧排。

同名文件再次导入会更新那一份，不会无限叠加。两个都叫 `videos.json`、但账号不同的文件会分成「奶咪」和「FXHMRW」。

## 播放页

- 上下滑一页一条，停稳后自动播，滑走的释放掉。横屏时不响应上下滑，避免把横屏片子滑走；要换片就点「列表」。拖进度条时，竖屏和横屏都不翻页。
- 当前条循环。相邻一条会按当前清晰度预取大约 768KB 到 Media3 缓存，方便下一条起播，不会把整段视频下载进仓库。
- 点画面暂停 / 继续。底部进度条可以拖：拖的时候显示目标时间，旁边一直有当前 / 总时长。拖动期间竖滑翻页和点按暂停都让开，松手后按进度跳转，并保持拖之前的播放或暂停。
- 画面比例按正在播的那一档宽高决定，不按来源网站猜。宽大于高就是横屏片子：竖着拿手机时完整显示在中间，上下留黑边，不裁左右。竖屏和正方形片子在竖屏里铺满（居中裁切）。还没有宽高时先按竖屏铺满，播放器报出尺寸后再改。横屏界面里一律完整显示，不裁切。
- 右侧第一项是「横屏」/「竖屏」。点一下才转，不跟着传感器自动进出横屏。横屏后手机左右翻仍保持横屏。点「竖屏」或按返回先回到竖屏，再按返回才离开播放页。旋转时播放进度和暂停状态留在当前这条上。
- 右侧其余按钮：静音、当前播放列表、清晰度、打开原帖。列表是当前目录里的全部条目，能上下滚动，有封面、文案和时长；没有封面就留空底。点任意一条会切到对应位置并播放。清晰度默认用现有源里像素最高、其次码率最高的一档；切档时从当前进度继续，播放或暂停不变，缓存按各自地址分开。
- 顶部：切换目录、按账号筛选（例如 Anaimiya / Anaimiya2）、导入、进入资料库。
- 文案默认两行，点一下展开。时间是目录里的上海时间。

从 1.0.0 升到 1.1.0 时，本机目录还在。数据库只是给 `clips` 和 `playables` 加上 `variantsJson` 列，旧行是空字符串，播放时仍用原来的 `best_mp4_url`。

1.2.0 起可以移除内置目录，并记住这个选择，升级或再次打开都不会把移除过的内置目录装回来。以前装进去的示例目录会在这次升级时从资料库去掉。自己导入的目录还在。

1.3.0 加上横屏播放。数据库没有变，从 1.2.0 升级会保留已经导入的目录。

直链失效时只影响这一条。
