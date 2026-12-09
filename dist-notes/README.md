# HolyVideo 1.7.185 nodebug 测试包

- 文件：HolyVideo-1.7.185-nodebug.apk（被 *.apk gitignore，仅本机交付）
- 本地副本：/workspace/HolyVideo-1.7.185-nodebug.apk
- versionName 1.7.185 / versionCode 210
- 大小：35,703,086 bytes（约 34.0 MB）
- 签名：官方 debug（/workspace/keystore-backup-2026-11-29/debug.keystore），仅 v2
- 证书 SHA-256：574ffa2ede985d7505703e238a0aafbee35c652a953107190b65dd93be7f23c8
- APK sha256：417a75e67d28d477952916ec4c947aaf97e7bd0353d282a3fedbcf4a1134d049
- 不可调试（nodebug / isDebuggable=false）
- Drive：https://drive.google.com/file/d/1QGUZ3Ym4qUuHnb9pKzQFf_YoFizpLY32/view?usp=drivesdk

分支：feat/plaza-import-1.7.180

## 录屏时间线（t774）

### HolyVideo a.mp4（26.6s，《贴地武夫…》655 集）
- ~2.4s 第2集：黑屏「播不了这一集」
- ~7.2s 第4集：再次失败
- 中间若干集：海报长时间盖住 / 横屏条带上下黑边
- ~23.2s 第10集：再次失败
- 成功出画时感知等待明显长于 hghubx

### hghubx b.mp4（11.1s，《再婚关系》69 集）
- ~0.7–1.3s 切到第10集：黑屏小圈 + 约 96 KB/s，随后出画
- 后续多数切集很快；个别仍有一瞬黑屏
- 竖屏铺满，无长海报遮罩

两段不是同一部剧；用户称相同源类型。

## 会用上这次优化的源

1. **所有走 CMS 插件播放器、需要 playback 解析的插件源**（`lazyPlayback` / `sourcePlatform == "plugin"`）：红果、以及其它 plaza 插件。相邻 ±2 集先 `resolvePlay`，首帧后再预热媒体。
2. **普通 MacCMS 订阅剧集**（直链已在集列表上）：同样跑相邻 ±2 预热。明文渐进 MP4/HTTP(S) 预取开头约 2MB 进 `CmsMediaHeadCache`；有 `mp4-cenc` 密钥时走 `CmsCencSessions.warm`。
3. **同一 CmsPlayer 会话里的 park 直链**（若带 http(s) 渐进地址）：走明文头缓存路径。

## 用不上 / 仅部分用上

- **HLS（m3u8）**：不做分片预读（对齐缺口仍在）；只可能完成插件地址预解析。
- **Feed 主播放器（GSY / Telegram / X 等）**：不是这条 CMS 路径；仍用原有 NeighborPrefetch。
- **无 mp4-cenc 密钥的加密流**：不会做预解密。
- **分片 MP4 或需整文件且 >32MB 的 cenc**：仍受整文件上限限制。

## 已对齐

- Moov 在前的渐进 mp4-cenc：只取 moov 建索引 + Range 窗口解密，不再「≤32MB 就整文件下载再起播」
- EOF moov：只拉 moov 切片建索引
- 相邻集地址预解析（插件）
- 首帧后预热；切集取消过期预热
- 缓冲开始即去掉封面海报（更接近 hghubx 黑屏+圈）

## 已超过（相对 hghubx 3.7.0 行为，独立实现）

- 相邻半径 **±2**（hghubx 前端下一集 URL / HLS preheat 偏下一集）
- 对 mp4-cenc 邻居 **预建索引并预解密约 2MB 起播窗**，切集可直接吃 head 缓存
- **MacCMS 明文渐进**也预热开头窗口（hghubx 的 nextEpisodePreheat 主要针对 HLS 本地代理）

## 仍未对齐 / 未验证

- HLS 滑窗分片预读（`media_prefetch` 类行为）
- 第二播放器实例预创建
- 完整 RANGE_CACHE LRU（任意 range 复用）
- 竖屏铺满 / 横屏黑边（UI 缩放，非本包重点）
- **无真机证据**，不能声称已与 hghubx 一样快

## 单测

`CmsCencOpenPlanTest`、`CmsMediaHeadCacheTest`、既有 Cenc/Player 规则测试。
