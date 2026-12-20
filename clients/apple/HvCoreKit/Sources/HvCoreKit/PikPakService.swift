import Foundation

public final class PikPakService: @unchecked Sendable {
    private let client: HvCoreClient

    public init(client: HvCoreClient) {
        self.client = client
    }

    public func parseShareLink(text: String) async throws -> PikPakShareLinkResult {
        let value = try await client.call("pikpak.parse_share_link", payload: ["text": text])
        return try HvJSON.decode(PikPakShareLinkResult.self, from: value)
    }

    public func parseFiles(json: String) async throws -> PikPakFileList {
        let value = try await client.call("pikpak.parse_files", payload: ["json": json])
        return try HvJSON.decode(PikPakFileList.self, from: value)
    }

    public func parseDetail(json: String) async throws -> PikPakFileDetail {
        let value = try await client.call("pikpak.parse_detail", payload: ["json": json])
        return try HvJSON.decode(PikPakFileDetail.self, from: value)
    }

    public func parseShareInfo(json: String) async throws -> PikPakShareInfo {
        let value = try await client.call("pikpak.parse_share_info", payload: ["json": json])
        return try HvJSON.decode(PikPakShareInfo.self, from: value)
    }

    public func buildCatalogDocument(
        title: String,
        accountId: String,
        folderId: String,
        folderPath: String,
        videos: [PikPakNode]
    ) async throws -> String {
        let payload = PikPakCatalogPayload(
            title: title,
            accountId: accountId,
            folderId: folderId,
            folderPath: folderPath,
            videos: videos.map { PikPakVideoPayload(node: $0) }
        )
        let payloadObject = try HvJSON.encodeObject(payload)
        let value = try await client.call("pikpak.catalog_document", payload: payloadObject)
        guard let object = value as? [String: Any], let document = object["json"] as? String else {
            throw HvCoreError(code: "PIKPAK", message: "核心未返回 PikPak 目录文档。")
        }
        return document
    }

    public func signIn(_ payload: PikPakSignInPayload) async throws -> PikPakSession {
        var body: [String: Any] = [
            "clientId": payload.clientId,
            "clientSecret": payload.clientSecret,
            "deviceId": payload.deviceId,
            "username": payload.username,
            "password": payload.password
        ]
        if !payload.captchaToken.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            body["captchaToken"] = payload.captchaToken
        }
        if !payload.userBase.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            body["userBase"] = payload.userBase
        }
        if !payload.driveBase.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            body["driveBase"] = payload.driveBase
        }
        let value = try await client.call("pikpak.sign_in", payload: body)
        return try HvJSON.decode(PikPakSession.self, from: value)
    }
}

private struct PikPakCatalogPayload: Encodable {
    let title: String
    let accountId: String
    let folderId: String
    let folderPath: String
    let videos: [PikPakVideoPayload]
}

private struct PikPakVideoPayload: Encodable {
    let id: String
    let name: String
    let folder: Bool
    let mime: String
    let fileExtension: String
    let size: Int64
    let hash: String
    let thumbnail: String
    let durationSec: Int64
    let width: Int
    let height: Int
    let variants: [PikPakVariantPayload]

    init(node: PikPakNode) {
        self.id = node.id
        self.name = node.name
        self.folder = node.folder
        self.mime = node.mime
        self.fileExtension = node.fileExtension
        self.size = node.size
        self.hash = node.hash
        self.thumbnail = node.thumbnail
        self.durationSec = node.durationSec
        self.width = node.width
        self.height = node.height
        self.variants = node.variants.map { PikPakVariantPayload(variant: $0) }
    }

    enum CodingKeys: String, CodingKey {
        case id, name, folder, mime
        case fileExtension = "extension"
        case size, hash, thumbnail, durationSec, width, height, variants
    }
}

private struct PikPakVariantPayload: Encodable {
    let mediaId: String
    let label: String
    let width: Int
    let height: Int
    let bitRate: Int
    let original: Bool

    init(variant: PikPakVariant) {
        self.mediaId = variant.mediaId
        self.label = variant.label
        self.width = variant.width
        self.height = variant.height
        self.bitRate = variant.bitRate
        self.original = variant.original
    }

    enum CodingKeys: String, CodingKey {
        case mediaId, label, width, height, bitRate, original
    }
}
