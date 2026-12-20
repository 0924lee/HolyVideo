import Foundation
import Darwin

public final class TelegramService: @unchecked Sendable {
    private let client: HvCoreClient

    public init(client: HvCoreClient) {
        self.client = client
    }

    public func tdjsonStatus(configuredPath: String? = nil) async throws -> TdJsonStatus {
        let trimmed = (configuredPath ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty {
            "HV_TDJSON_PATH".withCString { name in
                _ = unsetenv(name)
            }
        } else {
            "HV_TDJSON_PATH".withCString { name in
                trimmed.withCString { value in
                    _ = setenv(name, value, 1)
                }
            }
        }
        let value = try await client.call("telegram.tdjson_status")
        return try HvJSON.decode(TdJsonStatus.self, from: value)
    }

    public func links(input: String) async throws -> TelegramTarget? {
        let value = try await client.call("telegram.links", payload: ["input": input])
        if value is NSNull { return nil }
        return try HvJSON.decode(TelegramTarget.self, from: value)
    }

    public func authPhase(name: String) async throws -> String? {
        let value = try await client.call("telegram.auth_phase", payload: ["name": name])
        if value is NSNull { return nil }
        return value as? String
    }

    public func buildCatalogDocument(
        title: String,
        username: String,
        chatId: Int64,
        videos: [TelegramVideoMessage]
    ) async throws -> String {
        let payload = TelegramCatalogPayload(
            title: title,
            username: username,
            chatId: chatId,
            videos: videos
        )
        let payloadObject = try HvJSON.encodeObject(payload)
        let value = try await client.call("telegram.catalog_document", payload: payloadObject)
        guard let object = value as? [String: Any], let document = object["json"] as? String else {
            throw HvCoreError(code: "TELEGRAM", message: "核心未返回 Telegram 目录文档。")
        }
        return document
    }
}

private struct TelegramCatalogPayload: Encodable {
    let title: String
    let username: String
    let chatId: Int64
    let videos: [TelegramVideoMessage]
}
