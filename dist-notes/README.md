# HolyVideo 1.7.181 nodebug 测试包

- 文件：HolyVideo-1.7.181-nodebug.apk（被 *.apk gitignore，仅本机交付）
- versionName 1.7.181 / versionCode 206
- 大小：35682570 bytes
- 签名：官方 debug（/workspace/keystore-backup-2026-11-29/debug.keystore），仅 v2
- 证书 SHA-256：574ffa2ede985d7505703e238a0aafbee35c652a953107190b65dd93be7f23c8
- APK sha256：9fec28c9f7033727e09030da007dc4d1ec36ed6ac2a538429313e03f540a4b2f

分支：feat/plaza-import-1.7.180（提交 1.7.181）

## 本包改动摘要

### A 红果「脚本：not a function」
宿主补齐 plaza 源用到的 crypto：aesCbcDecrypt（hongguo hex/none 与 18av utf8/b64 两种形状）、hash（md5/sha512 等）、字节编解码（utf8/hex/base64）、randomBytes 同时返回 b64+hex。

### B 返回转场末尾顿挫
CatalogPageSlide 不再用 AnimatedVisibility 在 tween 结束时拆掉 transition 修饰；改为全程同一 graphicsLayer（translationX + clip）。源首页横向货架加 clipToBounds，避免返回后右侧海报一条边突然露出来。

### C LeePark 渐进透明顶栏
PageHeader 改为毛玻璃 + 自上而下渐隐；ParkPageScaffold / extendBodyBehindAppBar 让正文滚到标题后方。「我的」、历史、收藏、下载、导出、发现等同类顶栏页已接上。

### mp4-cenc
红果 playback 仍可能返回 decrypt.kind=mp4-cenc。仓库内播放器链路目前不消费该字段，本包未宣称能播 cenc 密流；crypto 报错已先排除。
