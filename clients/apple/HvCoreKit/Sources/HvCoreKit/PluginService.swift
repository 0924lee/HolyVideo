import Foundation

/// Park 插件源服务（rquickjs 真实执行 `park_runtime.js` 插件脚本）。
public final class PluginService: @unchecked Sendable {
    private let client: HvCoreClient

    public init(client: HvCoreClient) {
        self.client = client
    }

    public func load(key: String, script: String) async throws -> PluginManifest {
        let payload: [String: Any] = ["key": key, "script": script]
        let value = try await client.call("plugin.load", payload: payload)
        if let object = value as? [String: Any], let node = object["manifest"] {
            return try HvJSON.decode(PluginManifest.self, from: node)
        }
        throw HvCoreError(code: "PLUGIN", message: "核心返回了空的插件清单。")
    }

    public func unload(key: String) async throws -> Bool {
        let value = try await client.call("plugin.unload", payload: ["key": key])
        return try HvJSON.decodeWrapperBool(value, key: "unloaded", fallbackCode: "PLUGIN")
    }

    public func manifest(key: String) async throws -> PluginManifest {
        let value = try await client.call("plugin.manifest", payload: ["key": key])
        return try HvJSON.decode(PluginManifest.self, from: value)
    }

    public func feed(key: String, feed: String, page: Int = 1) async throws -> PluginPageResult {
        let payload: [String: Any] = [
            "key": key,
            "feed": feed,
            "request": ["page": page]
        ]
        let value = try await client.call("plugin.feed", payload: payload)
        return PluginResultParser.parsePage(value, fallbackPage: page)
    }

    public func search(key: String, keyword: String, page: Int = 1) async throws -> PluginPageResult {
        let payload: [String: Any] = [
            "key": key,
            "request": ["keyword": keyword, "page": page]
        ]
        let value = try await client.call("plugin.search", payload: payload)
        return PluginResultParser.parsePage(value, fallbackPage: page)
    }

    public func detail(key: String, id: String) async throws -> PluginDetail {
        let value = try await client.call("plugin.detail", payload: ["key": key, "id": id])
        return PluginResultParser.parseDetail(value)
    }

    public func videos(key: String, id: String, episodeId: String? = nil) async throws -> [PluginVideo] {
        let episode = (episodeId ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let payload: [String: Any] = [
            "key": key,
            "id": id,
            "episodeId": episode.isEmpty ? "_" : episode
        ]
        let value = try await client.call("plugin.videos", payload: payload)
        return try HvJSON.decode([PluginVideo].self, from: value)
    }

    public func invoke(key: String, path: String, args: [Any] = []) async throws -> Any {
        let payload: [String: Any] = ["key": key, "path": path, "args": args]
        return try await client.call("plugin.invoke", payload: payload)
    }

    public func listSources() async throws -> [PluginSourceRecord] {
        let value = try await client.call("storage.plugin_sources")
        return try HvJSON.decode([PluginSourceRecord].self, from: value)
    }

    public func saveSource(_ source: PluginSourceRecord) async throws {
        let payload = try HvJSON.encodeObject(source)
        _ = try await client.call("storage.upsert_plugin_source", payload: ["source": payload])
    }

    public func deleteSource(catalogId: String) async throws -> Bool {
        let value = try await client.call("storage.delete_plugin_source", payload: ["catalogId": catalogId])
        return try HvJSON.decodeWrapperBool(value, key: "deleted", fallbackCode: "FFI")
    }
}
