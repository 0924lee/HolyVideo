import Foundation

/// 核心版本信息（`hv_version_json` / `hv_session_info`）。
public struct CoreVersionInfo: Codable, Equatable, Sendable {
    public let apiVersion: Int
    public let coreVersion: String
    public let crates: [String]

    public init(apiVersion: Int = 1, coreVersion: String = "", crates: [String] = []) {
        self.apiVersion = apiVersion
        self.coreVersion = coreVersion
        self.crates = crates
    }
}

/// 目录 JSON 的 meta 对象（与 Android/CatalogParsers 的 snake_case 字段兼容）。
public struct CatalogMeta: Codable, Equatable, Sendable {
    public var name: String
    public var account: String
    public var accounts: [String]?
    public var postCount: Int?
    public var source: String
    public var folderId: String
    public var folderPath: String
    public var note: String
    public var collectedAtShanghai: String

    enum CodingKeys: String, CodingKey {
        case name
        case account
        case accounts
        case postCount = "post_count"
        case source
        case folderId = "folder_id"
        case folderPath = "folder_path"
        case note
        case collectedAtShanghai = "collected_at_shanghai"
    }

    public init(
        name: String = "",
        account: String = "",
        accounts: [String]? = nil,
        postCount: Int? = nil,
        source: String = "",
        folderId: String = "",
        folderPath: String = "",
        note: String = "",
        collectedAtShanghai: String = ""
    ) {
        self.name = name
        self.account = account
        self.accounts = accounts
        self.postCount = postCount
        self.source = source
        self.folderId = folderId
        self.folderPath = folderPath
        self.note = note
        self.collectedAtShanghai = collectedAtShanghai
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.name = try container.decodeIfPresent(String.self, forKey: .name) ?? ""
        self.account = try container.decodeIfPresent(String.self, forKey: .account) ?? ""
        self.accounts = try container.decodeIfPresent([String].self, forKey: .accounts)
        self.postCount = try container.decodeIfPresent(Int.self, forKey: .postCount)
        self.source = try container.decodeIfPresent(String.self, forKey: .source) ?? ""
        self.folderId = try container.decodeIfPresent(String.self, forKey: .folderId) ?? ""
        self.folderPath = try container.decodeIfPresent(String.self, forKey: .folderPath) ?? ""
        self.note = try container.decodeIfPresent(String.self, forKey: .note) ?? ""
        self.collectedAtShanghai = try container.decodeIfPresent(String.self, forKey: .collectedAtShanghai) ?? ""
    }
}

/// 视频源变体（目录 variants / ClipRecord.variantsJson）。
public struct SourceVariant: Codable, Equatable, Sendable {
    public var url: String
    public var width: Int
    public var height: Int
    public var bitRate: Int
    public var contentType: String
    public var label: String
    public var mediaId: String?
    public var original: Bool

    enum CodingKeys: String, CodingKey {
        case url
        case width
        case height
        case bitRate
        case contentType
        case label
        case mediaId
        case original
    }

    public init(
        url: String = "",
        width: Int = 0,
        height: Int = 0,
        bitRate: Int = 0,
        contentType: String = "",
        label: String = "",
        mediaId: String? = nil,
        original: Bool = false
    ) {
        self.url = url
        self.width = width
        self.height = height
        self.bitRate = bitRate
        self.contentType = contentType
        self.label = label
        self.mediaId = mediaId
        self.original = original
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.url = try container.decodeIfPresent(String.self, forKey: .url) ?? ""
        self.width = try container.decodeIfPresent(Int.self, forKey: .width) ?? 0
        self.height = try container.decodeIfPresent(Int.self, forKey: .height) ?? 0
        self.bitRate = try container.decodeIfPresent(Int.self, forKey: .bitRate) ?? 0
        self.contentType = try container.decodeIfPresent(String.self, forKey: .contentType) ?? ""
        self.label = try container.decodeIfPresent(String.self, forKey: .label) ?? ""
        self.mediaId = try container.decodeIfPresent(String.self, forKey: .mediaId)
        self.original = try container.decodeIfPresent(Bool.self, forKey: .original) ?? false
    }
}

/// 目录 JSON 中 posts[].videos[] 的视频资产（snake_case 字段）。
public struct VideoAsset: Codable, Equatable, Sendable {
    public var mediaKey: String
    public var mediaType: String
    public var durationMs: Int64
    public var durationLabel: String
    public var width: Int
    public var height: Int
    public var previewImageUrl: String
    public var mp4Url: String
    public var bitRate: Int
    public var variants: [SourceVariant]?

    enum CodingKeys: String, CodingKey {
        case mediaKey = "media_key"
        case mediaType = "media_type"
        case durationMs = "duration_ms"
        case durationLabel = "duration"
        case width
        case height
        case previewImageUrl = "preview_image_url"
        case mp4Url = "best_mp4_url"
        case bitRate = "best_mp4_bit_rate"
        case variants
    }

    public init(
        mediaKey: String = "",
        mediaType: String = "",
        durationMs: Int64 = 0,
        durationLabel: String = "",
        width: Int = 0,
        height: Int = 0,
        previewImageUrl: String = "",
        mp4Url: String = "",
        bitRate: Int = 0,
        variants: [SourceVariant]? = nil
    ) {
        self.mediaKey = mediaKey
        self.mediaType = mediaType
        self.durationMs = durationMs
        self.durationLabel = durationLabel
        self.width = width
        self.height = height
        self.previewImageUrl = previewImageUrl
        self.mp4Url = mp4Url
        self.bitRate = bitRate
        self.variants = variants
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.mediaKey = try container.decodeIfPresent(String.self, forKey: .mediaKey) ?? ""
        self.mediaType = try container.decodeIfPresent(String.self, forKey: .mediaType) ?? ""
        self.durationMs = try container.decodeIfPresent(Int64.self, forKey: .durationMs) ?? 0
        self.durationLabel = try container.decodeIfPresent(String.self, forKey: .durationLabel) ?? ""
        self.width = try container.decodeIfPresent(Int.self, forKey: .width) ?? 0
        self.height = try container.decodeIfPresent(Int.self, forKey: .height) ?? 0
        self.previewImageUrl = try container.decodeIfPresent(String.self, forKey: .previewImageUrl) ?? ""
        self.mp4Url = try container.decodeIfPresent(String.self, forKey: .mp4Url) ?? ""
        self.bitRate = try container.decodeIfPresent(Int.self, forKey: .bitRate) ?? 0
        self.variants = try container.decodeIfPresent([SourceVariant].self, forKey: .variants)
    }
}

/// 目录帖子。
public struct CatalogPost: Codable, Equatable, Sendable {
    public var account: String
    public var id: String
    public var url: String
    public var caption: String
    public var createdAtShanghai: String
    public var possiblySensitive: Bool
    public var videos: [VideoAsset]

    enum CodingKeys: String, CodingKey {
        case account
        case id
        case url
        case caption
        case createdAtShanghai = "created_at_shanghai"
        case possiblySensitive = "possibly_sensitive"
        case videos
    }

    public init(
        account: String = "",
        id: String = "",
        url: String = "",
        caption: String = "",
        createdAtShanghai: String = "",
        possiblySensitive: Bool = false,
        videos: [VideoAsset] = []
    ) {
        self.account = account
        self.id = id
        self.url = url
        self.caption = caption
        self.createdAtShanghai = createdAtShanghai
        self.possiblySensitive = possiblySensitive
        self.videos = videos
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.account = try container.decodeIfPresent(String.self, forKey: .account) ?? ""
        self.id = try container.decodeIfPresent(String.self, forKey: .id) ?? ""
        self.url = try container.decodeIfPresent(String.self, forKey: .url) ?? ""
        self.caption = try container.decodeIfPresent(String.self, forKey: .caption) ?? ""
        self.createdAtShanghai = try container.decodeIfPresent(String.self, forKey: .createdAtShanghai) ?? ""
        self.possiblySensitive = try container.decodeIfPresent(Bool.self, forKey: .possiblySensitive) ?? false
        self.videos = try container.decodeIfPresent([VideoAsset].self, forKey: .videos) ?? []
    }
}

/// 统一目录文档（meta + posts）。
public struct CatalogDocument: Codable, Equatable, Sendable {
    public var meta: CatalogMeta
    public var posts: [CatalogPost]

    enum CodingKeys: String, CodingKey {
        case meta
        case posts
    }

    public init(meta: CatalogMeta = CatalogMeta(), posts: [CatalogPost] = []) {
        self.meta = meta
        self.posts = posts
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.meta = try container.decodeIfPresent(CatalogMeta.self, forKey: .meta) ?? CatalogMeta()
        self.posts = try container.decodeIfPresent([CatalogPost].self, forKey: .posts) ?? []
    }
}

/// `catalog.parse` 返回值（信封中的 value）。
public struct CatalogParseResult: Codable, Equatable, Sendable {
    public var catalog: CatalogDocument
    public var canonicalJson: String
    public var warnings: [String]
    public var postCount: Int
    public var videoCount: Int
    public var clipCount: Int
    public var playableCount: Int

    public init(
        catalog: CatalogDocument = CatalogDocument(),
        canonicalJson: String = "",
        warnings: [String] = [],
        postCount: Int = 0,
        videoCount: Int = 0,
        clipCount: Int = 0,
        playableCount: Int = 0
    ) {
        self.catalog = catalog
        self.canonicalJson = canonicalJson
        self.warnings = warnings
        self.postCount = postCount
        self.videoCount = videoCount
        self.clipCount = clipCount
        self.playableCount = playableCount
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.catalog = try container.decodeIfPresent(CatalogDocument.self, forKey: .catalog) ?? CatalogDocument()
        self.canonicalJson = try container.decodeIfPresent(String.self, forKey: .canonicalJson) ?? ""
        self.warnings = try container.decodeIfPresent([String].self, forKey: .warnings) ?? []
        self.postCount = try container.decodeIfPresent(Int.self, forKey: .postCount) ?? 0
        self.videoCount = try container.decodeIfPresent(Int.self, forKey: .videoCount) ?? 0
        self.clipCount = try container.decodeIfPresent(Int.self, forKey: .clipCount) ?? 0
        self.playableCount = try container.decodeIfPresent(Int.self, forKey: .playableCount) ?? 0
    }

    enum CodingKeys: String, CodingKey {
        case catalog
        case canonicalJson
        case warnings
        case postCount
        case videoCount
        case clipCount
        case playableCount
    }
}

/// `catalog.build_clips` 输出的单条可播放条目（camelCase）。
public struct FeedClip: Codable, Equatable, Sendable {
    public var itemKey: String
    public var postId: String
    public var mediaKey: String
    public var account: String
    public var postUrl: String
    public var caption: String
    public var createdAtShanghai: String
    public var createdAtEpochMs: Int64
    public var possiblySensitive: Bool
    public var mediaType: String
    public var durationMs: Int64
    public var durationLabel: String
    public var width: Int
    public var height: Int
    public var previewImageUrl: String
    public var mp4Url: String
    public var bitRate: Int
    public var variants: [SourceVariant]?
    public var sortIndex: Int

    public init(
        itemKey: String = "",
        postId: String = "",
        mediaKey: String = "",
        account: String = "",
        postUrl: String = "",
        caption: String = "",
        createdAtShanghai: String = "",
        createdAtEpochMs: Int64 = 0,
        possiblySensitive: Bool = false,
        mediaType: String = "",
        durationMs: Int64 = 0,
        durationLabel: String = "",
        width: Int = 0,
        height: Int = 0,
        previewImageUrl: String = "",
        mp4Url: String = "",
        bitRate: Int = 0,
        variants: [SourceVariant]? = nil,
        sortIndex: Int = 0
    ) {
        self.itemKey = itemKey
        self.postId = postId
        self.mediaKey = mediaKey
        self.account = account
        self.postUrl = postUrl
        self.caption = caption
        self.createdAtShanghai = createdAtShanghai
        self.createdAtEpochMs = createdAtEpochMs
        self.possiblySensitive = possiblySensitive
        self.mediaType = mediaType
        self.durationMs = durationMs
        self.durationLabel = durationLabel
        self.width = width
        self.height = height
        self.previewImageUrl = previewImageUrl
        self.mp4Url = mp4Url
        self.bitRate = bitRate
        self.variants = variants
        self.sortIndex = sortIndex
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.itemKey = try container.decodeIfPresent(String.self, forKey: .itemKey) ?? ""
        self.postId = try container.decodeIfPresent(String.self, forKey: .postId) ?? ""
        self.mediaKey = try container.decodeIfPresent(String.self, forKey: .mediaKey) ?? ""
        self.account = try container.decodeIfPresent(String.self, forKey: .account) ?? ""
        self.postUrl = try container.decodeIfPresent(String.self, forKey: .postUrl) ?? ""
        self.caption = try container.decodeIfPresent(String.self, forKey: .caption) ?? ""
        self.createdAtShanghai = try container.decodeIfPresent(String.self, forKey: .createdAtShanghai) ?? ""
        self.createdAtEpochMs = try container.decodeIfPresent(Int64.self, forKey: .createdAtEpochMs) ?? 0
        self.possiblySensitive = try container.decodeIfPresent(Bool.self, forKey: .possiblySensitive) ?? false
        self.mediaType = try container.decodeIfPresent(String.self, forKey: .mediaType) ?? ""
        self.durationMs = try container.decodeIfPresent(Int64.self, forKey: .durationMs) ?? 0
        self.durationLabel = try container.decodeIfPresent(String.self, forKey: .durationLabel) ?? ""
        self.width = try container.decodeIfPresent(Int.self, forKey: .width) ?? 0
        self.height = try container.decodeIfPresent(Int.self, forKey: .height) ?? 0
        self.previewImageUrl = try container.decodeIfPresent(String.self, forKey: .previewImageUrl) ?? ""
        self.mp4Url = try container.decodeIfPresent(String.self, forKey: .mp4Url) ?? ""
        self.bitRate = try container.decodeIfPresent(Int.self, forKey: .bitRate) ?? 0
        self.variants = try container.decodeIfPresent([SourceVariant].self, forKey: .variants)
        self.sortIndex = try container.decodeIfPresent(Int.self, forKey: .sortIndex) ?? 0
    }

    enum CodingKeys: String, CodingKey {
        case itemKey, postId, mediaKey, account, postUrl, caption
        case createdAtShanghai, createdAtEpochMs, possiblySensitive
        case mediaType, durationMs, durationLabel, width, height
        case previewImageUrl, mp4Url, bitRate, variants, sortIndex
    }
}

public struct ClipBuild: Codable, Equatable, Sendable {
    public var clips: [FeedClip]
    public var duplicatesSkipped: Int

    public init(clips: [FeedClip] = [], duplicatesSkipped: Int = 0) {
        self.clips = clips
        self.duplicatesSkipped = duplicatesSkipped
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.clips = try container.decodeIfPresent([FeedClip].self, forKey: .clips) ?? []
        self.duplicatesSkipped = try container.decodeIfPresent(Int.self, forKey: .duplicatesSkipped) ?? 0
    }

    enum CodingKeys: String, CodingKey {
        case clips
        case duplicatesSkipped
    }
}

/// SQLite catalogs 表记录（`storage.catalogs` / `storage.catalog`）。
public struct CatalogRecord: Codable, Equatable, Sendable, Identifiable {
    public var id: String
    public var name: String
    public var sourceKind: String
    public var fileName: String
    public var storedPath: String
    public var importedAt: Int64
    public var clipCount: Int
    public var playableCount: Int
    public var customName: String
    public var sourcePlatform: String
    public var sourceAccounts: String
    public var refreshedAt: Int64
    public var coverUrl: String
    public var listOrder: Int

    public var displayTitle: String {
        let trimmed = customName.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? name : customName
    }

    public var summary: String {
        "\(sourcePlatform) · \(clipCount) 个片段 · \(fileName)"
    }

    public init(
        id: String = "",
        name: String = "",
        sourceKind: String = "imported",
        fileName: String = "",
        storedPath: String = "",
        importedAt: Int64 = 0,
        clipCount: Int = 0,
        playableCount: Int = 0,
        customName: String = "",
        sourcePlatform: String = "",
        sourceAccounts: String = "",
        refreshedAt: Int64 = 0,
        coverUrl: String = "",
        listOrder: Int = 0
    ) {
        self.id = id
        self.name = name
        self.sourceKind = sourceKind
        self.fileName = fileName
        self.storedPath = storedPath
        self.importedAt = importedAt
        self.clipCount = clipCount
        self.playableCount = playableCount
        self.customName = customName
        self.sourcePlatform = sourcePlatform
        self.sourceAccounts = sourceAccounts
        self.refreshedAt = refreshedAt
        self.coverUrl = coverUrl
        self.listOrder = listOrder
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try container.decodeIfPresent(String.self, forKey: .id) ?? ""
        self.name = try container.decodeIfPresent(String.self, forKey: .name) ?? ""
        self.sourceKind = try container.decodeIfPresent(String.self, forKey: .sourceKind) ?? "imported"
        self.fileName = try container.decodeIfPresent(String.self, forKey: .fileName) ?? ""
        self.storedPath = try container.decodeIfPresent(String.self, forKey: .storedPath) ?? ""
        self.importedAt = try container.decodeIfPresent(Int64.self, forKey: .importedAt) ?? 0
        self.clipCount = try container.decodeIfPresent(Int.self, forKey: .clipCount) ?? 0
        self.playableCount = try container.decodeIfPresent(Int.self, forKey: .playableCount) ?? 0
        self.customName = try container.decodeIfPresent(String.self, forKey: .customName) ?? ""
        self.sourcePlatform = try container.decodeIfPresent(String.self, forKey: .sourcePlatform) ?? ""
        self.sourceAccounts = try container.decodeIfPresent(String.self, forKey: .sourceAccounts) ?? ""
        self.refreshedAt = try container.decodeIfPresent(Int64.self, forKey: .refreshedAt) ?? 0
        self.coverUrl = try container.decodeIfPresent(String.self, forKey: .coverUrl) ?? ""
        self.listOrder = try container.decodeIfPresent(Int.self, forKey: .listOrder) ?? 0
    }

    enum CodingKeys: String, CodingKey {
        case id, name, sourceKind, fileName, storedPath, importedAt, clipCount, playableCount
        case customName, sourcePlatform, sourceAccounts, refreshedAt, coverUrl, listOrder
    }
}

/// SQLite clips 表记录（`storage.clips_for_catalog`）。
public struct ClipRecord: Codable, Equatable, Sendable {
    public var catalogId: String
    public var itemKey: String
    public var postId: String
    public var mediaKey: String
    public var account: String
    public var postUrl: String
    public var caption: String
    public var createdAtShanghai: String
    public var createdAtEpochMs: Int64
    public var possiblySensitive: Bool
    public var mediaType: String
    public var durationMs: Int64
    public var durationLabel: String
    public var width: Int
    public var height: Int
    public var previewImageUrl: String
    public var mp4Url: String
    public var bitRate: Int
    public var sortIndex: Int
    public var variantsJson: String

    public var displayTitle: String {
        if !caption.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return caption
        }
        return !mediaKey.isEmpty ? mediaKey : itemKey
    }

    public var isPlayable: Bool {
        let lower = mp4Url.lowercased()
        return lower.hasPrefix("http://")
            || lower.hasPrefix("https://")
            || mediaType == "telegram"
            || mediaType == "pikpak"
    }

    public var resolutionLabel: String {
        (width > 0 && height > 0) ? "\(width)×\(height)" : ""
    }

    public init(
        catalogId: String = "",
        itemKey: String = "",
        postId: String = "",
        mediaKey: String = "",
        account: String = "",
        postUrl: String = "",
        caption: String = "",
        createdAtShanghai: String = "",
        createdAtEpochMs: Int64 = 0,
        possiblySensitive: Bool = false,
        mediaType: String = "",
        durationMs: Int64 = 0,
        durationLabel: String = "",
        width: Int = 0,
        height: Int = 0,
        previewImageUrl: String = "",
        mp4Url: String = "",
        bitRate: Int = 0,
        sortIndex: Int = 0,
        variantsJson: String = "[]"
    ) {
        self.catalogId = catalogId
        self.itemKey = itemKey
        self.postId = postId
        self.mediaKey = mediaKey
        self.account = account
        self.postUrl = postUrl
        self.caption = caption
        self.createdAtShanghai = createdAtShanghai
        self.createdAtEpochMs = createdAtEpochMs
        self.possiblySensitive = possiblySensitive
        self.mediaType = mediaType
        self.durationMs = durationMs
        self.durationLabel = durationLabel
        self.width = width
        self.height = height
        self.previewImageUrl = previewImageUrl
        self.mp4Url = mp4Url
        self.bitRate = bitRate
        self.sortIndex = sortIndex
        self.variantsJson = variantsJson
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.catalogId = try container.decodeIfPresent(String.self, forKey: .catalogId) ?? ""
        self.itemKey = try container.decodeIfPresent(String.self, forKey: .itemKey) ?? ""
        self.postId = try container.decodeIfPresent(String.self, forKey: .postId) ?? ""
        self.mediaKey = try container.decodeIfPresent(String.self, forKey: .mediaKey) ?? ""
        self.account = try container.decodeIfPresent(String.self, forKey: .account) ?? ""
        self.postUrl = try container.decodeIfPresent(String.self, forKey: .postUrl) ?? ""
        self.caption = try container.decodeIfPresent(String.self, forKey: .caption) ?? ""
        self.createdAtShanghai = try container.decodeIfPresent(String.self, forKey: .createdAtShanghai) ?? ""
        self.createdAtEpochMs = try container.decodeIfPresent(Int64.self, forKey: .createdAtEpochMs) ?? 0
        self.possiblySensitive = try container.decodeIfPresent(Bool.self, forKey: .possiblySensitive) ?? false
        self.mediaType = try container.decodeIfPresent(String.self, forKey: .mediaType) ?? ""
        self.durationMs = try container.decodeIfPresent(Int64.self, forKey: .durationMs) ?? 0
        self.durationLabel = try container.decodeIfPresent(String.self, forKey: .durationLabel) ?? ""
        self.width = try container.decodeIfPresent(Int.self, forKey: .width) ?? 0
        self.height = try container.decodeIfPresent(Int.self, forKey: .height) ?? 0
        self.previewImageUrl = try container.decodeIfPresent(String.self, forKey: .previewImageUrl) ?? ""
        self.mp4Url = try container.decodeIfPresent(String.self, forKey: .mp4Url) ?? ""
        self.bitRate = try container.decodeIfPresent(Int.self, forKey: .bitRate) ?? 0
        self.sortIndex = try container.decodeIfPresent(Int.self, forKey: .sortIndex) ?? 0
        self.variantsJson = try container.decodeIfPresent(String.self, forKey: .variantsJson) ?? "[]"
    }

    enum CodingKeys: String, CodingKey {
        case catalogId, itemKey, postId, mediaKey, account, postUrl, caption
        case createdAtShanghai, createdAtEpochMs, possiblySensitive, mediaType
        case durationMs, durationLabel, width, height, previewImageUrl, mp4Url, bitRate
        case sortIndex, variantsJson
    }
}

/// SQLite favorites 表记录，只保存在本地，不回写站点。
public struct FavoriteRecord: Codable, Equatable, Sendable {
    public var siteKey: String
    public var dramaId: String
    public var title: String
    public var coverUrl: String
    public var rating: String
    public var categoryTag: String
    public var totalEpisodes: Int
    public var finished: Int
    public var stream: String
    public var createdAt: Int64

    public init(
        siteKey: String = "",
        dramaId: String = "",
        title: String = "",
        coverUrl: String = "",
        rating: String = "",
        categoryTag: String = "",
        totalEpisodes: Int = 0,
        finished: Int = -1,
        stream: String = "",
        createdAt: Int64 = 0
    ) {
        self.siteKey = siteKey
        self.dramaId = dramaId
        self.title = title
        self.coverUrl = coverUrl
        self.rating = rating
        self.categoryTag = categoryTag
        self.totalEpisodes = totalEpisodes
        self.finished = finished
        self.stream = stream
        self.createdAt = createdAt
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.siteKey = try container.decodeIfPresent(String.self, forKey: .siteKey) ?? ""
        self.dramaId = try container.decodeIfPresent(String.self, forKey: .dramaId) ?? ""
        self.title = try container.decodeIfPresent(String.self, forKey: .title) ?? ""
        self.coverUrl = try container.decodeIfPresent(String.self, forKey: .coverUrl) ?? ""
        self.rating = try container.decodeIfPresent(String.self, forKey: .rating) ?? ""
        self.categoryTag = try container.decodeIfPresent(String.self, forKey: .categoryTag) ?? ""
        self.totalEpisodes = try container.decodeIfPresent(Int.self, forKey: .totalEpisodes) ?? 0
        self.finished = try container.decodeIfPresent(Int.self, forKey: .finished) ?? -1
        self.stream = try container.decodeIfPresent(String.self, forKey: .stream) ?? ""
        self.createdAt = try container.decodeIfPresent(Int64.self, forKey: .createdAt) ?? 0
    }

    enum CodingKeys: String, CodingKey {
        case siteKey, dramaId, title, coverUrl, rating, categoryTag
        case totalEpisodes, finished, stream, createdAt
    }
}

/// SQLite watch_history 表记录。
public struct HistoryRecord: Codable, Equatable, Sendable {
    public var siteKey: String
    public var dramaId: String
    public var title: String
    public var coverUrl: String
    public var episodeIndex: Int
    public var episodeTitle: String
    public var lineIndex: Int
    public var lineName: String
    public var totalEpisodes: Int
    public var positionMs: Int64
    public var durationMs: Int64
    public var lastWatchedAt: Int64
    public var stream: String
    public var score: String
    public var categoryTag: String
    public var finished: Int

    public init(
        siteKey: String = "",
        dramaId: String = "",
        title: String = "",
        coverUrl: String = "",
        episodeIndex: Int = 0,
        episodeTitle: String = "",
        lineIndex: Int = 0,
        lineName: String = "",
        totalEpisodes: Int = 0,
        positionMs: Int64 = 0,
        durationMs: Int64 = 0,
        lastWatchedAt: Int64 = 0,
        stream: String = "",
        score: String = "",
        categoryTag: String = "",
        finished: Int = -1
    ) {
        self.siteKey = siteKey
        self.dramaId = dramaId
        self.title = title
        self.coverUrl = coverUrl
        self.episodeIndex = episodeIndex
        self.episodeTitle = episodeTitle
        self.lineIndex = lineIndex
        self.lineName = lineName
        self.totalEpisodes = totalEpisodes
        self.positionMs = positionMs
        self.durationMs = durationMs
        self.lastWatchedAt = lastWatchedAt
        self.stream = stream
        self.score = score
        self.categoryTag = categoryTag
        self.finished = finished
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.siteKey = try container.decodeIfPresent(String.self, forKey: .siteKey) ?? ""
        self.dramaId = try container.decodeIfPresent(String.self, forKey: .dramaId) ?? ""
        self.title = try container.decodeIfPresent(String.self, forKey: .title) ?? ""
        self.coverUrl = try container.decodeIfPresent(String.self, forKey: .coverUrl) ?? ""
        self.episodeIndex = try container.decodeIfPresent(Int.self, forKey: .episodeIndex) ?? 0
        self.episodeTitle = try container.decodeIfPresent(String.self, forKey: .episodeTitle) ?? ""
        self.lineIndex = try container.decodeIfPresent(Int.self, forKey: .lineIndex) ?? 0
        self.lineName = try container.decodeIfPresent(String.self, forKey: .lineName) ?? ""
        self.totalEpisodes = try container.decodeIfPresent(Int.self, forKey: .totalEpisodes) ?? 0
        self.positionMs = try container.decodeIfPresent(Int64.self, forKey: .positionMs) ?? 0
        self.durationMs = try container.decodeIfPresent(Int64.self, forKey: .durationMs) ?? 0
        self.lastWatchedAt = try container.decodeIfPresent(Int64.self, forKey: .lastWatchedAt) ?? 0
        self.stream = try container.decodeIfPresent(String.self, forKey: .stream) ?? ""
        self.score = try container.decodeIfPresent(String.self, forKey: .score) ?? ""
        self.categoryTag = try container.decodeIfPresent(String.self, forKey: .categoryTag) ?? ""
        self.finished = try container.decodeIfPresent(Int.self, forKey: .finished) ?? -1
    }

    enum CodingKeys: String, CodingKey {
        case siteKey, dramaId, title, coverUrl, episodeIndex, episodeTitle
        case lineIndex, lineName, totalEpisodes, positionMs, durationMs
        case lastWatchedAt, stream, score, categoryTag, finished
    }
}

/// SQLite plugin_sources 表记录（`storage.plugin_sources`）。
public struct PluginSourceRecord: Codable, Equatable, Sendable {
    public var catalogId: String
    public var manifestId: String
    public var version: String
    public var apiVersion: String
    public var capabilities: String
    public var origins: String
    public var mediaOrigins: String
    public var publishOrigins: String
    public var updateUrls: String
    public var installedAt: Int64
    public var sourceUrl: String
    public var previousVersion: String
    public var activeOrigin: String
    public var coverAlgorithm: String
    public var coverKey: String
    public var coverIv: String

    public init(
        catalogId: String = "",
        manifestId: String = "",
        version: String = "",
        apiVersion: String = "",
        capabilities: String = "{}",
        origins: String = "",
        mediaOrigins: String = "",
        publishOrigins: String = "",
        updateUrls: String = "",
        installedAt: Int64 = 0,
        sourceUrl: String = "",
        previousVersion: String = "",
        activeOrigin: String = "",
        coverAlgorithm: String = "",
        coverKey: String = "",
        coverIv: String = ""
    ) {
        self.catalogId = catalogId
        self.manifestId = manifestId
        self.version = version
        self.apiVersion = apiVersion
        self.capabilities = capabilities
        self.origins = origins
        self.mediaOrigins = mediaOrigins
        self.publishOrigins = publishOrigins
        self.updateUrls = updateUrls
        self.installedAt = installedAt
        self.sourceUrl = sourceUrl
        self.previousVersion = previousVersion
        self.activeOrigin = activeOrigin
        self.coverAlgorithm = coverAlgorithm
        self.coverKey = coverKey
        self.coverIv = coverIv
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.catalogId = try container.decodeIfPresent(String.self, forKey: .catalogId) ?? ""
        self.manifestId = try container.decodeIfPresent(String.self, forKey: .manifestId) ?? ""
        self.version = try container.decodeIfPresent(String.self, forKey: .version) ?? ""
        self.apiVersion = try container.decodeIfPresent(String.self, forKey: .apiVersion) ?? ""
        self.capabilities = try container.decodeIfPresent(String.self, forKey: .capabilities) ?? "{}"
        self.origins = try container.decodeIfPresent(String.self, forKey: .origins) ?? ""
        self.mediaOrigins = try container.decodeIfPresent(String.self, forKey: .mediaOrigins) ?? ""
        self.publishOrigins = try container.decodeIfPresent(String.self, forKey: .publishOrigins) ?? ""
        self.updateUrls = try container.decodeIfPresent(String.self, forKey: .updateUrls) ?? ""
        self.installedAt = try container.decodeIfPresent(Int64.self, forKey: .installedAt) ?? 0
        self.sourceUrl = try container.decodeIfPresent(String.self, forKey: .sourceUrl) ?? ""
        self.previousVersion = try container.decodeIfPresent(String.self, forKey: .previousVersion) ?? ""
        self.activeOrigin = try container.decodeIfPresent(String.self, forKey: .activeOrigin) ?? ""
        self.coverAlgorithm = try container.decodeIfPresent(String.self, forKey: .coverAlgorithm) ?? ""
        self.coverKey = try container.decodeIfPresent(String.self, forKey: .coverKey) ?? ""
        self.coverIv = try container.decodeIfPresent(String.self, forKey: .coverIv) ?? ""
    }

    enum CodingKeys: String, CodingKey {
        case catalogId, manifestId, version, apiVersion, capabilities, origins
        case mediaOrigins, publishOrigins, updateUrls, installedAt, sourceUrl
        case previousVersion, activeOrigin, coverAlgorithm, coverKey, coverIv
    }
}
