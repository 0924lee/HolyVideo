import Foundation
import CryptoKit

public struct CatalogImportResult: Equatable, Sendable {
    public let record: CatalogRecord
    public let parse: CatalogParseResult
    public let clips: [ClipRecord]

    public init(record: CatalogRecord, parse: CatalogParseResult, clips: [ClipRecord]) {
        self.record = record
        self.parse = parse
        self.clips = clips
    }
}

/// 目录解析、导入、片段落库与导出的业务服务（对应 Windows `CatalogService`）。
public final class CatalogService: @unchecked Sendable {
    private let client: HvCoreClient
    public let catalogDirectory: URL

    public init(client: HvCoreClient, catalogDirectory: URL) {
        self.client = client
        self.catalogDirectory = catalogDirectory
    }

    public func parse(_ catalogJson: String, validate: Bool = true) async throws -> CatalogParseResult {
        let payload: [String: Any] = ["text": catalogJson, "validate": validate]
        let value = try await client.call("catalog.parse", payload: payload)
        return try HvJSON.decode(CatalogParseResult.self, from: value)
    }

    public func validate(_ catalogJson: String) async throws {
        let payload: [String: Any] = ["text": catalogJson]
        _ = try await client.call("catalog.validate", payload: payload)
    }

    public func buildClips(_ catalogJson: String) async throws -> ClipBuild {
        let payload: [String: Any] = ["text": catalogJson]
        let value = try await client.call("catalog.build_clips", payload: payload)
        return try HvJSON.decode(ClipBuild.self, from: value)
    }

    public func listCatalogs() async throws -> [CatalogRecord] {
        let value = try await client.call("storage.catalogs")
        return try HvJSON.decode([CatalogRecord].self, from: value)
    }

    public func getCatalog(_ catalogId: String) async throws -> CatalogRecord? {
        let value = try await client.call("storage.catalog", payload: ["id": catalogId])
        guard let wrapper = value as? [String: Any], let node = wrapper["catalog"], !(node is NSNull) else {
            return nil
        }
        return try HvJSON.decode(CatalogRecord.self, from: node)
    }

    public func importCatalog(catalogJson: String, fileName: String? = nil) async throws -> CatalogImportResult {
        if catalogJson.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            throw HvCoreError(code: "INVALID_INPUT", message: "目录 JSON 内容为空。")
        }

        let parse = try await parse(catalogJson, validate: true)
        let canonical = parse.canonicalJson.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? catalogJson
            : parse.canonicalJson
        let id = CatalogMapping.computeCatalogId(canonical)

        let fileManager = FileManager.default
        do {
            try fileManager.createDirectory(at: catalogDirectory, withIntermediateDirectories: true)
        } catch {
            throw HvCoreError(code: "STORAGE", message: "无法创建目录存储位置：\(error.localizedDescription)")
        }
        let storedURL = catalogDirectory.appendingPathComponent("\(id).json")
        do {
            try canonical.write(to: storedURL, atomically: true, encoding: .utf8)
        } catch {
            throw HvCoreError(code: "STORAGE", message: "无法写入目录源文件：\(error.localizedDescription)")
        }

        let importedAt = Int64(Date().timeIntervalSince1970 * 1000.0)
        let record = CatalogMapping.buildRecord(
            parse: parse,
            id: id,
            fileName: fileName ?? "\(id).json",
            storedPath: storedURL.path,
            importedAt: importedAt
        )
        let recordPayload = try HvJSON.encodeObject(record)
        _ = try await client.call("storage.upsert_catalog", payload: ["catalog": recordPayload])

        let build = try await buildClips(canonical)
        let clipRecords = build.clips.map { CatalogMapping.toClipRecord(catalogId: id, clip: $0) }
        if !clipRecords.isEmpty {
            let clipsPayload = try HvJSON.encodeAny(clipRecords)
            _ = try await client.call("storage.upsert_clips", payload: ["clips": clipsPayload])
        }

        return CatalogImportResult(record: record, parse: parse, clips: clipRecords)
    }

    public func loadClips(catalogId: String) async throws -> [ClipRecord] {
        let value = try await client.call("storage.clips_for_catalog", payload: ["catalogId": catalogId])
        return try HvJSON.decode([ClipRecord].self, from: value)
    }

    public func exportCatalogJson(catalogId: String) async throws -> String {
        guard let record = try await getCatalog(catalogId) else {
            throw HvCoreError(code: "NOT_FOUND", message: "目录不存在：\(catalogId)")
        }
        let path = record.storedPath
        guard !path.isEmpty, FileManager.default.fileExists(atPath: path) else {
            throw HvCoreError(code: "NOT_FOUND", message: "目录源文件不存在：\(path)")
        }
        let text: String
        do {
            text = try String(contentsOfFile: path, encoding: .utf8)
        } catch {
            throw HvCoreError(code: "STORAGE", message: "读取目录源文件失败：\(error.localizedDescription)")
        }
        let parse = try await parse(text, validate: false)
        return parse.canonicalJson.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? text
            : parse.canonicalJson
    }

    public func deleteCatalog(_ catalogId: String) async throws -> Bool {
        let record = try? await getCatalog(catalogId)
        let value = try await client.call("storage.delete_catalog", payload: ["id": catalogId])
        let deleted = try HvJSON.decodeWrapperBool(value, key: "deleted", fallbackCode: "FFI")
        if deleted, let record = record, !record.storedPath.isEmpty {
            let stored = URL(fileURLWithPath: record.storedPath).standardizedFileURL.path
            let root = catalogDirectory.standardizedFileURL.path
            let prefix = root.hasSuffix("/") ? root : root + "/"
            if stored.hasPrefix(prefix), FileManager.default.fileExists(atPath: stored) {
                try? FileManager.default.removeItem(atPath: stored)
            }
        }
        return deleted
    }
}

extension HvJSON {
    static func decodeWrapperBool(_ value: Any, key: String, fallbackCode: String) throws -> Bool {
        guard let object = value as? [String: Any], let flag = anyBool(object[key]) else {
            throw HvCoreError(code: fallbackCode, message: "核心未返回 \(key) 布尔字段。")
        }
        return flag
    }
}
