# HolyVideo X 目录生成器

这是仓库里的配套命令行，用来把一个 **公开 X 账号的视频** 写成 HolyVideo 能导入的 JSON，并附一份中文 Markdown 目录。默认只保留这个账号自己的视频，可用 `--keep-foreign-videos` 保留他人来源视频和转帖。

应用里的目录页也可以「从 X 生成」，规则和这里一样，登录状态由你在手机上填写。这个命令行仍然可以在电脑上跑。两边都不下载视频文件，也不把 cookie 写进仓库。Telegram 不在这个工具里。

## 安装

需要 Python 3.11 或更新版本。

```bash
cd tools/x-catalog
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
```

依赖版本钉在 `requirements.txt`：`gallery-dl==1.32.20`、`twscrape==0.21.0`。单元测试不安装它们，也不访问网络。

## 准备 cookie

工具不会读取浏览器配置，也没有「从浏览器自动取 cookie」的开关。请自己从已经登录的 x.com 里导出：

1. 在浏览器登录 x.com。
2. 打开开发者工具，找到 Application（应用程序）→ Cookies → `https://x.com`。
3. 把 `auth_token` 和 `ct0` 写进一个 **不会提交** 的文件，例如 `cookies.txt`：

```text
auth_token=你的值
ct0=你的值
```

也可以把浏览器请求头里的整段 `name=value; name=value`、Netscape `cookies.txt`，或 `[{"name":"auth_token","value":"..."}]` 这种 JSON，交给 `--cookies`。工具从里面取出 `auth_token` 和 `ct0`。文件名 `cookies.txt`、`*.cookies` 和 `accounts.db` 已在 gitignore 里。不要把 cookie、账号库或样例账号提交进仓库。

也可以临时放在环境变量 `X_AUTH_TOKEN` 和 `X_CT0` 里。写进 shell 历史不太合适，文件更稳妥。不要把 token 放在命令行参数里，这个工具也不提供这种参数。

## 运行

在 `tools/x-catalog` 目录里：

```bash
python -m holyvideo_xcatalog x 用户名 --cookies ./cookies.txt --out ./out
```

也可以把主页链接交给同一个参数，例如 `https://x.com/用户名` 或 `https://twitter.com/用户名`。分享参数会被忽略。帖子链接不会被当成账号。

可选数字用户 id。id 和用户名对不上就会停，避免下错人：

```bash
python -m holyvideo_xcatalog x 用户名 --user-id 123456789 --cookies ./cookies.txt --out ./out
```

其它开关：

- `--limit 50`：读到这么多条带视频的帖子就停。后面的过滤还可能再去掉一些，所以文件里可能更少。`0` 表示一直读到接口不再给。
- `--skip-replies`：跳过回复。默认保留这个账号自己的视频回复。
- `--include-retweets`：默认关闭。只有明确打开时才保留转帖，并且 README 里说明过这不是「该账号的原创」。
- `--keep-foreign-videos`：默认关闭。打开后保留挂在帖子里的他人来源视频，并且转帖里的视频也会导入（即使没开 `--include-retweets`）。只贴别人视频链接、本身没有附件的帖子不会回头读取原帖。
- `--backend twscrape` 或 `--backend gallery-dl`：指定采集器。默认 `auto`。
- `--name 显示名`：JSON 里 `meta.name`，默认用账号。

已有一份原始 JSON（测试夹具也是这个形状）时，可以不访问网络：

```bash
python -m holyvideo_xcatalog convert raw.json --account 用户名 --out ./out
```

## 输出

- `out/用户名.json`：HolyVideo 的导入文件。对象含 `meta` 和 `posts`。可播放地址只在 `posts[].videos[]` 的 `best_mp4_url` 和 `variants` 里。
- `out/用户名目录.md`：观看用的中文表，链接是 x.com 原帖。超过 400 条才按年拆成 `用户名目录-2026.md` 这种文件，总表只作索引。

导入应用时用 JSON。Markdown 没有直链，直链过期后也不影响原帖链接。

每条视频的清晰度按应用同一套规则选取：只要有完整的渐进 MP4，就丢掉 HLS/DASH 和纯音频；在剩下的真实地址里，按像素数、短边、码率排序。`variants[].label` 不超过 24 个字符，也不含网址。地址必须是接口返回的 http(s)，不会编造更低一档的 URL。`/宽x高/` 只用来补全 **这一条** URL 自己的尺寸。

## 两个采集器

有 `auth_token` 和 `ct0` 时默认用 **twscrape**。它走媒体时间线，能拿到每条视频里带码率的 MP4 变体，再由本工具重新排序。twscrape 会丢掉没有码率的变体，所以 HLS 播放列表通常不会出现；几乎所有普通视频仍有 MP4。调用前会设置 `TWS_TELEMETRY=0`，不让它把使用统计发到 PostHog。

没有这两组 cookie、或指定 `--backend gallery-dl` 时，用 **gallery-dl** 的 `--simulate --dump-json` 读 `https://x.com/用户名/media`。`--simulate` 保证它不落盘视频。它每个媒体只留自己选出的那一个文件（按码率最高），因此 JSON 里往往只有一档。这一档的宽高如果 URL 里没有 `/宽x高/`，用的是接口给的原始画面尺寸。图片会被丢掉；转帖只有在 `--include-retweets` 或 `--keep-foreign-videos` 打开后才采集，引用媒体取决于 gallery-dl 自己是否返回。不要把 gallery-dl 设成 `videos=ytdl`，那会改走 yt-dlp，拿不到变体列表。

yt-dlp 只能按单条帖子工作，不能单独完成「整个账号」的收集，所以这里不用它做主采集器。

## 限制

- 需要你自己的登录 cookie。很多账号在未登录时不给媒体时间线。
- 受保护账号不采集。
- X 会限流。twscrape 最多再等约 120 秒，然后把已经拿到的写出来。
- 用户推文接口常见大约 3200 条的上限。这里走的是媒体时间线，也会分页，停了就只有拿到的那些，不能当成完整存档。
- `video.twimg.com` 和 `pbs.twimg.com` 的直链会过期，或者返回 403。播放失败时重新跑一遍生成新的 JSON。每条帖子里的 `https://x.com/账号/status/id` 才是可以长期打开的观看链接。
- 工具只请求元数据和媒体 URL 列表，不用 HEAD/Range 去拉文件，更不会下载完整 mp4。
- 运行时 twscrape 会把 cookie 放进临时目录里的 `accounts.db`，进程结束就删掉。不要把输出目录以外的会话文件提交进仓库。

## 不会收进目录的内容

- 转帖 / 转发别人的帖，除非加上 `--include-retweets` 或 `--keep-foreign-videos`。
- 没有可播放视频的帖（纯文字、只有图片）。
- 嵌了别人上传的视频，除非加上 `--keep-foreign-videos`。
- 正文只有指向别人 `/video/` 的链接、自己没有任何媒体附件的帖子：目前不会解析正文链接再读取被链接原帖的视频。
- 涉及未成年人或看起来未满 21 岁的性、恋爱、剥削内容，以及萝莉、正太、幼女、loli、lolicon、shota、csam 这类标签。单独的「lolita」时装描述会保留；它和色情词一起出现才会去掉。未满 21 岁只有和色情词同时出现才去掉。带孩子去博物馆这类非性内容会保留。其他成人内容保留。
- 被这条规则跳过的帖子只在终端打印 id，不打印正文。

## 测试

```bash
cd tools/x-catalog
python3 -m unittest discover -s tests -v
```

测试使用 `tests/fixtures/` 里的 JSON，不登录 X，也不带真实 cookie。仓库里的 GitHub Action `x-catalog` 跑的是同一组测试。真实账号要在你自己的机器上，用自己的 cookie 跑 `x` 子命令。
