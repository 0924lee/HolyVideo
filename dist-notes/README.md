# HolyVideo 1.7.182 nodebug 测试包

- 文件：HolyVideo-1.7.182-nodebug.apk（被 *.apk gitignore，仅本机交付）
- versionName 1.7.182 / versionCode 207
- 大小：35706974 bytes
- 签名：官方 debug（/workspace/keystore-backup-2026-11-29/debug.keystore），仅 v2
- 证书 SHA-256：574ffa2ede985d7505703e238a0aafbee35c652a953107190b65dd93be7f23c8
- APK sha256：5d51e9cc69b59a3ba57d946a2988a599143bee71bbb804dfc90223113b5e949e
- 不可调试（manifest 无 debuggable）

分支：feat/plaza-import-1.7.180

## 本包改动摘要

### 红果仍「播不了这一集」
对照 HGhubX 公开插件协议：PlayInfo 可带 `decrypt.kind=mp4-cenc`（key/encoding/kid）。HGhubX 宿主会剥离该字段，在本地媒体代理里按 ISO BMFF CENC 原位解密后再给播放器。HolyVideo 之前只取 `video_url`，密流直接进 ExoPlayer，所以会失败。

本包独立实现（未搬 HGhubX 源码）：
1. 解析 playback 返回的 `decrypt`（mp4-cenc）与白名单 `headers`（Referer / User-Agent / Origin）
2. CMS ExoPlayer 对 mp4-cenc 走 Media3 ClearKey（用插件给出的 AES key 应答 MediaDrm 密钥请求）
3. 播放请求附带插件声明的安全请求头

单测：`PluginPlayDecryptTest` 覆盖红果形状解析、ClearKey license、播放器接线。

### 真机仍需确认
ClearKey 依赖系统 MediaDrm；若某机型 ClearKey 异常，或上游 CENC 元数据不完整，仍可能播不了。那时再补「本地代理原位解密」路径。加密片子请优先用红果验证。
