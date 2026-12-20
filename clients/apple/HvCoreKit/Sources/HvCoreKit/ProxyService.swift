import Foundation

/// 本地回环流媒体代理服务（仅绑定 127.0.0.1，转发 Referer/Cookie/UA 与 Range）。
public final class ProxyService: @unchecked Sendable {
    private let client: HvCoreClient

    public init(client: HvCoreClient) {
        self.client = client
    }

    public func start(port: Int = 0) async throws -> ProxyInfo {
        let value = try await client.call("proxy.start", payload: ["port": port])
        return try HvJSON.decode(ProxyInfo.self, from: value)
    }

    public func addRoute(url: String, headers: [String: String]? = nil) async throws -> String {
        var payload: [String: Any] = ["url": url]
        if let headers = headers, !headers.isEmpty {
            payload["headers"] = headers
        }
        let value = try await client.call("proxy.add_route", payload: payload)
        if let object = value as? [String: Any], let local = object["localUrl"] as? String, !local.isEmpty {
            return local
        }
        throw HvCoreError(code: "PROXY", message: "代理未返回本地回环地址。")
    }

    public func status() async throws -> ProxyStatus {
        let value = try await client.call("proxy.status")
        return try HvJSON.decode(ProxyStatus.self, from: value)
    }

    public func stop() async throws -> Bool {
        let value = try await client.call("proxy.stop")
        return try HvJSON.decodeWrapperBool(value, key: "stopped", fallbackCode: "PROXY")
    }
}

/// 播放准备服务：把带自定义请求头的远端流变为本地回环地址，或返回明确的能力缺失提示。
public final class PlaybackService: @unchecked Sendable {
    private let proxy: ProxyService

    public init(proxy: ProxyService) {
        self.proxy = proxy
    }

    public func prepare(_ request: PlayRequest) async -> PlaybackPreparation {
        let url = request.url.trimmingCharacters(in: .whitespacesAndNewlines)
        let mediaType = (request.mediaType ?? "").lowercased()

        if url.isEmpty {
            if mediaType == "telegram" {
                return PlaybackPreparation(
                    ready: false,
                    message: "该条目是 Telegram 媒体引用。真实拉流需要平台壳持有 TDLib 会话并提供本地分块缓冲；v1 FFI 暂未暴露该能力。",
                    requiresTdlib: true
                )
            }
            if mediaType == "pikpak" {
                return PlaybackPreparation(
                    ready: false,
                    message: "该条目是 PikPak 引用，目录中不包含 CDN 签名地址。请在 PikPak 页解析文件详情直链后播放。",
                    requiresPikPakResolve: true
                )
            }
            return PlaybackPreparation(ready: false, message: "没有可播放的地址。")
        }

        let lower = url.lowercased()
        if lower.hasPrefix("http://") || lower.hasPrefix("https://") {
            do {
                _ = try await proxy.start(port: 0)
                let localUrl = try await proxy.addRoute(url: url, headers: request.headers)
                return PlaybackPreparation(
                    ready: true,
                    sourceUrl: localUrl,
                    proxied: true,
                    message: "已通过本地回环代理播放：\(localUrl)"
                )
            } catch {
                return PlaybackPreparation(
                    ready: false,
                    message: "无法建立本地代理：\(ErrorDescriber.describe(error))"
                )
            }
        }

        if lower.hasPrefix("holyvideo-pp://") {
            return PlaybackPreparation(
                ready: false,
                message: "该条目是 PikPak 引用（holyvideo-pp://），不包含会过期的 CDN 签名。请在 PikPak 页解析文件详情直链后播放，或导入含直链的目录。",
                requiresPikPakResolve: true
            )
        }

        if lower.hasPrefix("holyvideo-tg://") {
            return PlaybackPreparation(
                ready: false,
                message: "该条目是 Telegram 媒体引用（holyvideo-tg://）。真实拉流依赖平台壳接入 TDLib 会话，v1 暂不支持直接播放。",
                requiresTdlib: true
            )
        }

        if lower.hasPrefix("file://") {
            return PlaybackPreparation(
                ready: true,
                sourceUrl: url,
                proxied: false,
                message: "本地文件直接播放。"
            )
        }

        if url.hasPrefix("/") && FileManager.default.fileExists(atPath: url) {
            let fileUrl = URL(fileURLWithPath: url).absoluteString
            return PlaybackPreparation(
                ready: true,
                sourceUrl: fileUrl,
                proxied: false,
                message: "本地文件直接播放。"
            )
        }

        return PlaybackPreparation(ready: false, message: "不支持的播放地址协议：\(url)")
    }
}
