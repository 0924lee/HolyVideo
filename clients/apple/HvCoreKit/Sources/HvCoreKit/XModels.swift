import Foundation

/// `x.parse_user` 返回值。
public struct XUserProfile: Codable, Equatable, Sendable {
    public var id: String
    public var screenName: String
    public var protectedAccount: Bool

    enum CodingKeys: String, CodingKey {
        case id
        case screenName
        case protectedAccount = "protected"
    }

    public init(id: String = "", screenName: String = "", protectedAccount: Bool = false) {
        self.id = id
        self.screenName = screenName
        self.protectedAccount = protectedAccount
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try container.decodeIfPresent(String.self, forKey: .id) ?? ""
        self.screenName = try container.decodeIfPresent(String.self, forKey: .screenName) ?? ""
        self.protectedAccount = try container.decodeIfPresent(Bool.self, forKey: .protectedAccount) ?? false
    }
}

/// X 原始视频（`x.parse_timeline` / `x.parse_tweet` 中的 videos[]）。
public struct XRawVideo: Codable, Equatable, Sendable {
    public var mediaType: String
    public var mediaKey: String
    public var durationMs: Int64
    public var width: Int
    public var height: Int
    public var preview: String
    public var sourceUserId: String
    public var variants: [SourceVariant]

    public init(
        mediaType: String = "",
        mediaKey: String = "",
        durationMs: Int64 = 0,
        width: Int = 0,
        height: Int = 0,
        preview: String = "",
        sourceUserId: String = "",
        variants: [SourceVariant] = []
    ) {
        self.mediaType = mediaType
        self.mediaKey = mediaKey
        self.durationMs = durationMs
        self.width = width
        self.height = height
        self.preview = preview
        self.sourceUserId = sourceUserId
        self.variants = variants
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.mediaType = try container.decodeIfPresent(String.self, forKey: .mediaType) ?? ""
        self.mediaKey = try container.decodeIfPresent(String.self, forKey: .mediaKey) ?? ""
        self.durationMs = try container.decodeIfPresent(Int64.self, forKey: .durationMs) ?? 0
        self.width = try container.decodeIfPresent(Int.self, forKey: .width) ?? 0
        self.height = try container.decodeIfPresent(Int.self, forKey: .height) ?? 0
        self.preview = try container.decodeIfPresent(String.self, forKey: .preview) ?? ""
        self.sourceUserId = try container.decodeIfPresent(String.self, forKey: .sourceUserId) ?? ""
        self.variants = try container.decodeIfPresent([SourceVariant].self, forKey: .variants) ?? []
    }

    enum CodingKeys: String, CodingKey {
        case mediaType, mediaKey, durationMs, width, height, preview, sourceUserId, variants
    }
}

/// X 原始帖子（`x.parse_timeline` / `x.parse_tweet` 的返回元素）。
public struct XRawPost: Codable, Equatable, Sendable {
    public var id: String
    public var caption: String
    public var createdAt: String
    public var isRetweet: Bool
    public var isReply: Bool
    public var possiblySensitive: Bool
    public var hashtags: [String]
    public var externalUrls: [String]
    public var videos: [XRawVideo]

    public init(
        id: String = "",
        caption: String = "",
        createdAt: String = "",
        isRetweet: Bool = false,
        isReply: Bool = false,
        possiblySensitive: Bool = false,
        hashtags: [String] = [],
        externalUrls: [String] = [],
        videos: [XRawVideo] = []
    ) {
        self.id = id
        self.caption = caption
        self.createdAt = createdAt
        self.isRetweet = isRetweet
        self.isReply = isReply
        self.possiblySensitive = possiblySensitive
        self.hashtags = hashtags
        self.externalUrls = externalUrls
        self.videos = videos
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try container.decodeIfPresent(String.self, forKey: .id) ?? ""
        self.caption = try container.decodeIfPresent(String.self, forKey: .caption) ?? ""
        self.createdAt = try container.decodeIfPresent(String.self, forKey: .createdAt) ?? ""
        self.isRetweet = try container.decodeIfPresent(Bool.self, forKey: .isRetweet) ?? false
        self.isReply = try container.decodeIfPresent(Bool.self, forKey: .isReply) ?? false
        self.possiblySensitive = try container.decodeIfPresent(Bool.self, forKey: .possiblySensitive) ?? false
        self.hashtags = try container.decodeIfPresent([String].self, forKey: .hashtags) ?? []
        self.externalUrls = try container.decodeIfPresent([String].self, forKey: .externalUrls) ?? []
        self.videos = try container.decodeIfPresent([XRawVideo].self, forKey: .videos) ?? []
    }

    enum CodingKeys: String, CodingKey {
        case id, caption, createdAt, isRetweet, isReply, possiblySensitive
        case hashtags, externalUrls, videos
    }
}

/// `x.parse_timeline` 返回值。
public struct XTimelinePage: Codable, Equatable, Sendable {
    public var cursor: String?
    public var posts: [XRawPost]

    public init(cursor: String? = nil, posts: [XRawPost] = []) {
        self.cursor = cursor
        self.posts = posts
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.cursor = try container.decodeIfPresent(String.self, forKey: .cursor)
        self.posts = try container.decodeIfPresent([XRawPost].self, forKey: .posts) ?? []
    }

    enum CodingKeys: String, CodingKey {
        case cursor, posts
    }
}

/// `x.collect` 异步任务请求参数。
public struct XCollectRequestModel: Equatable, Sendable {
    public var handle: String
    public var userId: String
    public var authToken: String
    public var ct0: String
    public var includeRetweets: Bool
    public var skipReplies: Bool
    public var keepForeignVideos: Bool
    public var limit: Int

    public init(
        handle: String = "",
        userId: String = "",
        authToken: String = "",
        ct0: String = "",
        includeRetweets: Bool = false,
        skipReplies: Bool = false,
        keepForeignVideos: Bool = false,
        limit: Int = 0
    ) {
        self.handle = handle
        self.userId = userId
        self.authToken = authToken
        self.ct0 = ct0
        self.includeRetweets = includeRetweets
        self.skipReplies = skipReplies
        self.keepForeignVideos = keepForeignVideos
        self.limit = limit
    }
}

/// `x.collect` 返回值。
public struct XCollectResult: Codable, Equatable, Sendable {
    public var account: String
    public var ownerId: String
    public var json: String
    public var markdown: String
    public var kept: Int
    public var skippedRetweets: Int
    public var skippedReplies: Int
    public var skippedNoVideo: Int
    public var skippedForeign: Int
    public var skippedSafety: Int
    public var safetyIds: [String]
    public var warnings: [String]
    public var complete: Bool

    public init(
        account: String = "",
        ownerId: String = "",
        json: String = "",
        markdown: String = "",
        kept: Int = 0,
        skippedRetweets: Int = 0,
        skippedReplies: Int = 0,
        skippedNoVideo: Int = 0,
        skippedForeign: Int = 0,
        skippedSafety: Int = 0,
        safetyIds: [String] = [],
        warnings: [String] = [],
        complete: Bool = false
    ) {
        self.account = account
        self.ownerId = ownerId
        self.json = json
        self.markdown = markdown
        self.kept = kept
        self.skippedRetweets = skippedRetweets
        self.skippedReplies = skippedReplies
        self.skippedNoVideo = skippedNoVideo
        self.skippedForeign = skippedForeign
        self.skippedSafety = skippedSafety
        self.safetyIds = safetyIds
        self.warnings = warnings
        self.complete = complete
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.account = try container.decodeIfPresent(String.self, forKey: .account) ?? ""
        self.ownerId = try container.decodeIfPresent(String.self, forKey: .ownerId) ?? ""
        self.json = try container.decodeIfPresent(String.self, forKey: .json) ?? ""
        self.markdown = try container.decodeIfPresent(String.self, forKey: .markdown) ?? ""
        self.kept = try container.decodeIfPresent(Int.self, forKey: .kept) ?? 0
        self.skippedRetweets = try container.decodeIfPresent(Int.self, forKey: .skippedRetweets) ?? 0
        self.skippedReplies = try container.decodeIfPresent(Int.self, forKey: .skippedReplies) ?? 0
        self.skippedNoVideo = try container.decodeIfPresent(Int.self, forKey: .skippedNoVideo) ?? 0
        self.skippedForeign = try container.decodeIfPresent(Int.self, forKey: .skippedForeign) ?? 0
        self.skippedSafety = try container.decodeIfPresent(Int.self, forKey: .skippedSafety) ?? 0
        self.safetyIds = try container.decodeIfPresent([String].self, forKey: .safetyIds) ?? []
        self.warnings = try container.decodeIfPresent([String].self, forKey: .warnings) ?? []
        self.complete = try container.decodeIfPresent(Bool.self, forKey: .complete) ?? false
    }

    enum CodingKeys: String, CodingKey {
        case account, ownerId, json, markdown, kept
        case skippedRetweets, skippedReplies, skippedNoVideo, skippedForeign, skippedSafety
        case safetyIds, warnings, complete
    }

    public func buildSummary() -> String {
        var lines: [String] = []
        lines.append("账号：@\(account)（\(kept) 条保留，完整=\(complete ? "是" : "否")）")
        lines.append("跳过：转帖 \(skippedRetweets)，回复 \(skippedReplies)，无视频 \(skippedNoVideo)，非原创 \(skippedForeign)，安全过滤 \(skippedSafety)")
        if !safetyIds.isEmpty {
            let preview = safetyIds.prefix(20).joined(separator: ", ")
            lines.append("安全过滤帖子 id：\(preview)")
        }
        for warning in warnings {
            lines.append("提示：\(warning)")
        }
        return lines.joined(separator: "\n")
    }
}
