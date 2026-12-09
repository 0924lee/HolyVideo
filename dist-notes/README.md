# HolyVideo 1.7.183 nodebug 测试包

- 文件：HolyVideo-1.7.183-nodebug.apk（被 *.apk gitignore，仅本机交付）
- versionName 1.7.183 / versionCode 208
- 大小：35693726 bytes（约 34.0 MB）
- 签名：官方 debug（/workspace/keystore-backup-2026-11-29/debug.keystore），仅 v2
- 证书 SHA-256：574ffa2ede985d7505703e238a0aafbee35c652a953107190b65dd93be7f23c8
- APK sha256：b14647ce96c0b59fd935c627fff93cf014435066c84cc787e68cf04512d7269a
- 不可调试（manifest 无 debuggable；apksigner 仅 v2）
- Drive：https://drive.google.com/file/d/1RmgSuGs-4SKgvW8AbwtvMgwlL3SxF4tX/view?usp=drivesdk

分支：feat/plaza-import-1.7.180

## 对照结论（HGhubX tip c727387 / v3.7.0，2026-12-09 Asia/Shanghai）

上游仓库以 `zxsos/HGhubX` 为准（比用户 fork `0924lee/HolyHub` tip `793b6d32` 新）。正式版 v3.7.0；main tip `c727387`（2026-12-09 03:34 Asia/Shanghai）。

上游播放红果加密 MP4 的路径：
1. 插件 `playback` 返回 `video_url` + `decrypt: {kind:"mp4-cenc", key, encoding:"hex", kid?}`
2. 宿主剥离 `decrypt`，在内存绑定到当前流
3. 直链 MP4 走本地 `/seg?u=`，不是上游密链
4. 本地代理按 ISO BMFF CENC 原位解密，并把 `encv`/`enca` 改回明文四字符码，加密元数据 box 改成 `free`
5. 播放器拿到的是明文渐进 MP4

HolyVideo 1.7.182 只接了 Media3 ClearKey，密流仍直接进 ExoPlayer，所以仍「播不了这一集」。

## 本包改动

独立实现本地代理解密（未搬 HGhubX 源码）：
1. `CmsMp4Cenc`：渐进 MP4 的 cenc/cens/cbc1/cbcs 原位解密与 header 改写
2. `CmsCencDataSource`：媒体请求走 Range，解密窗口后再交给 ExoPlayer
3. `CmsExoPlayback`：有 `mp4-cenc` 时改用上述 DataSource，不再走 ClearKey DRM
4. 懒加载始终 `resolvePlay`，避免已有 url 时丢掉 `decrypt`
5. 插件声明的 User-Agent 会真正带到媒体请求

单测：`CmsMp4CencTest`（自造 encv 夹具解密成明文）、`PluginPlayDecryptTest`（解析与接线）。
真机未在本环境验证。对红果线上 `home` 的探测因宿主网络失败已跳过。
