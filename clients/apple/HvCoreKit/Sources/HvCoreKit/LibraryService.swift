import Foundation

/// 本地收藏、观看历史与插件源记录（不回写任何外部站点）。
public final class LibraryService: @unchecked Sendable {
    private let client: HvCoreClient

    public init(client: HvCoreClient) {
        self.client = client
    }

    public func listFavorites() async throws -> [FavoriteRecord] {
        let value = try await client.call("storage.favorites")
        return try HvJSON.decode([FavoriteRecord].self, from: value)
    }

    public func addFavorite(_ favorite: FavoriteRecord) async throws {
        let payload = try HvJSON.encodeObject(favorite)
        _ = try await client.call("storage.upsert_favorite", payload: ["favorite": payload])
    }

    public func removeFavorite(siteKey: String, dramaId: String) async throws -> Bool {
        let value = try await client.call(
            "storage.delete_favorite",
            payload: ["siteKey": siteKey, "dramaId": dramaId]
        )
        return try HvJSON.decodeWrapperBool(value, key: "deleted", fallbackCode: "FFI")
    }

    public func listHistory() async throws -> [HistoryRecord] {
        let value = try await client.call("storage.history")
        return try HvJSON.decode([HistoryRecord].self, from: value)
    }

    public func saveHistory(_ history: HistoryRecord) async throws {
        let payload = try HvJSON.encodeObject(history)
        _ = try await client.call("storage.upsert_history", payload: ["history": payload])
    }

    public func removeHistory(siteKey: String, dramaId: String) async throws -> Bool {
        let value = try await client.call(
            "storage.delete_history",
            payload: ["siteKey": siteKey, "dramaId": dramaId]
        )
        return try HvJSON.decodeWrapperBool(value, key: "deleted", fallbackCode: "FFI")
    }

    public func listPluginSources() async throws -> [PluginSourceRecord] {
        let value = try await client.call("storage.plugin_sources")
        return try HvJSON.decode([PluginSourceRecord].self, from: value)
    }

    public func savePluginSource(_ source: PluginSourceRecord) async throws {
        let payload = try HvJSON.encodeObject(source)
        _ = try await client.call("storage.upsert_plugin_source", payload: ["source": payload])
    }

    public func deletePluginSource(catalogId: String) async throws -> Bool {
        let value = try await client.call("storage.delete_plugin_source", payload: ["catalogId": catalogId])
        return try HvJSON.decodeWrapperBool(value, key: "deleted", fallbackCode: "FFI")
    }
}

/// 基于 core SQLite settings 表的键值设置服务（非敏感设置）。
public final class SettingsService: @unchecked Sendable {
    private let client: HvCoreClient

    public init(client: HvCoreClient) {
        self.client = client
    }

    public func get(_ key: String) async throws -> String? {
        let value = try await client.call("storage.get_setting", payload: ["key": key])
        guard let object = value as? [String: Any] else { return nil }
        return HvJSON.anyString(object["value"])
    }

    public func set(_ key: String, value: String) async throws {
        _ = try await client.call("storage.set_setting", payload: ["key": key, "value": value])
    }

    public func all() async throws -> [String: String] {
        let value = try await client.call("storage.all_settings")
        guard let object = value as? [String: Any] else { return [:] }
        var result: [String: String] = [:]
        for (key, raw) in object {
            if let text = HvJSON.anyString(raw) {
                result[key] = text
            }
        }
        return result
    }

    public func delete(_ key: String) async throws -> Bool {
        let value = try await client.call("storage.delete_setting", payload: ["key": key])
        return try HvJSON.decodeWrapperBool(value, key: "deleted", fallbackCode: "FFI")
    }

    public static func normalizeTheme(_ theme: String?) -> String {
        switch (theme ?? "").trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
        case "light": return "light"
        case "dark": return "dark"
        default: return "default"
        }
    }
}
