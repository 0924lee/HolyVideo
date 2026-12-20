import Foundation

public struct PikPakShareLinkResult: Codable, Equatable, Sendable {
    public var shareId: String
    public var passCode: String
    public var canonicalUrl: String

    public init(shareId: String = "", passCode: String = "", canonicalUrl: String = "") {
        self.shareId = shareId
        self.passCode = passCode
        self.canonicalUrl = canonicalUrl
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.shareId = try container.decodeIfPresent(String.self, forKey: .shareId) ?? ""
        self.passCode = try container.decodeIfPresent(String.self, forKey: .passCode) ?? ""
        self.canonicalUrl = try container.decodeIfPresent(String.self, forKey: .canonicalUrl) ?? ""
    }

    enum CodingKeys: String, CodingKey {
        case shareId, passCode, canonicalUrl
    }
}

public struct PikPakVariant: Codable, Equatable, Sendable {
    public var mediaId: String
    public var label: String
    public var width: Int
    public var height: Int
    public var bitRate: Int
    public var original: Bool

    public init(
        mediaId: String = "",
        label: String = "",
        width: Int = 0,
        height: Int = 0,
        bitRate: Int = 0,
        original: Bool = false
    ) {
        self.mediaId = mediaId
        self.label = label
        self.width = width
        self.height = height
        self.bitRate = bitRate
        self.original = original
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.mediaId = try container.decodeIfPresent(String.self, forKey: .mediaId) ?? ""
        self.label = try container.decodeIfPresent(String.self, forKey: .label) ?? ""
        self.width = try container.decodeIfPresent(Int.self, forKey: .width) ?? 0
        self.height = try container.decodeIfPresent(Int.self, forKey: .height) ?? 0
        self.bitRate = try container.decodeIfPresent(Int.self, forKey: .bitRate) ?? 0
        self.original = try container.decodeIfPresent(Bool.self, forKey: .original) ?? false
    }

    enum CodingKeys: String, CodingKey {
        case mediaId, label, width, height, bitRate, original
    }
}

public struct PikPakNode: Codable, Equatable, Sendable {
    public var id: String
    public var name: String
    public var folder: Bool
    public var mime: String
    public var fileExtension: String
    public var size: Int64
    public var hash: String
    public var thumbnail: String
    public var durationSec: Int64
    public var width: Int
    public var height: Int
    public var variants: [PikPakVariant]

    public var displayTitle: String {
        folder ? "[目录] \(name)" : name
    }

    public var displaySubtitle: String {
        var parts: [String] = []
        if width > 0 && height > 0 {
            parts.append("\(width)×\(height)")
        }
        if durationSec > 0 {
            parts.append("\(durationSec) 秒")
        }
        if size > 0 {
            parts.append(PikPakNode.formatSize(size))
        }
        if !fileExtension.isEmpty {
            parts.append(fileExtension)
        }
        return parts.joined(separator: " · ")
    }

    public static func formatSize(_ bytes: Int64) -> String {
        if bytes < 1024 {
            return "\(bytes) B"
        }
        if bytes < 1024 * 1024 {
            return String(format: "%.1f KB", Double(bytes) / 1024.0)
        }
        if bytes < 1024 * 1024 * 1024 {
            return String(format: "%.1f MB", Double(bytes) / (1024.0 * 1024.0))
        }
        return String(format: "%.2f GB", Double(bytes) / (1024.0 * 1024.0 * 1024.0))
    }

    public init(
        id: String = "",
        name: String = "",
        folder: Bool = false,
        mime: String = "",
        fileExtension: String = "",
        size: Int64 = 0,
        hash: String = "",
        thumbnail: String = "",
        durationSec: Int64 = 0,
        width: Int = 0,
        height: Int = 0,
        variants: [PikPakVariant] = []
    ) {
        self.id = id
        self.name = name
        self.folder = folder
        self.mime = mime
        self.fileExtension = fileExtension
        self.size = size
        self.hash = hash
        self.thumbnail = thumbnail
        self.durationSec = durationSec
        self.width = width
        self.height = height
        self.variants = variants
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try container.decodeIfPresent(String.self, forKey: .id) ?? ""
        self.name = try container.decodeIfPresent(String.self, forKey: .name) ?? ""
        self.folder = try container.decodeIfPresent(Bool.self, forKey: .folder) ?? false
        self.mime = try container.decodeIfPresent(String.self, forKey: .mime) ?? ""
        self.fileExtension = try container.decodeIfPresent(String.self, forKey: .fileExtension) ?? ""
        self.size = try container.decodeIfPresent(Int64.self, forKey: .size) ?? 0
        self.hash = try container.decodeIfPresent(String.self, forKey: .hash) ?? ""
        self.thumbnail = try container.decodeIfPresent(String.self, forKey: .thumbnail) ?? ""
        self.durationSec = try container.decodeIfPresent(Int64.self, forKey: .durationSec) ?? 0
        self.width = try container.decodeIfPresent(Int.self, forKey: .width) ?? 0
        self.height = try container.decodeIfPresent(Int.self, forKey: .height) ?? 0
        self.variants = try container.decodeIfPresent([PikPakVariant].self, forKey: .variants) ?? []
    }

    enum CodingKeys: String, CodingKey {
        case id, name, folder, mime
        case fileExtension = "extension"
        case size, hash, thumbnail, durationSec, width, height, variants
    }
}

public struct PikPakFileList: Codable, Equatable, Sendable {
    public var files: [PikPakNode]
    public var nextPageToken: String
    public var syncTime: String
    public var version: String
    public var versionOutdated: Bool

    public init(
        files: [PikPakNode] = [],
        nextPageToken: String = "",
        syncTime: String = "",
        version: String = "",
        versionOutdated: Bool = false
    ) {
        self.files = files
        self.nextPageToken = nextPageToken
        self.syncTime = syncTime
        self.version = version
        self.versionOutdated = versionOutdated
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.files = try container.decodeIfPresent([PikPakNode].self, forKey: .files) ?? []
        self.nextPageToken = try container.decodeIfPresent(String.self, forKey: .nextPageToken) ?? ""
        self.syncTime = try container.decodeIfPresent(String.self, forKey: .syncTime) ?? ""
        self.version = try container.decodeIfPresent(String.self, forKey: .version) ?? ""
        self.versionOutdated = try container.decodeIfPresent(Bool.self, forKey: .versionOutdated) ?? false
    }

    enum CodingKeys: String, CodingKey {
        case files, nextPageToken, syncTime, version, versionOutdated
    }
}

public struct PikPakDownloadLink: Codable, Equatable, Sendable {
    public var url: String
    public var token: String
    public var expire: String

    public init(url: String = "", token: String = "", expire: String = "") {
        self.url = url
        self.token = token
        self.expire = expire
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.url = try container.decodeIfPresent(String.self, forKey: .url) ?? ""
        self.token = try container.decodeIfPresent(String.self, forKey: .token) ?? ""
        self.expire = try container.decodeIfPresent(String.self, forKey: .expire) ?? ""
    }

    enum CodingKeys: String, CodingKey {
        case url, token, expire
    }
}

public struct PikPakVideoInfo: Codable, Equatable, Sendable {
    public var width: Int
    public var height: Int
    public var duration: Int64
    public var bitRate: Int64
    public var frameRate: Int
    public var videoCodec: String
    public var audioCodec: String

    public init(
        width: Int = 0,
        height: Int = 0,
        duration: Int64 = 0,
        bitRate: Int64 = 0,
        frameRate: Int = 0,
        videoCodec: String = "",
        audioCodec: String = ""
    ) {
        self.width = width
        self.height = height
        self.duration = duration
        self.bitRate = bitRate
        self.frameRate = frameRate
        self.videoCodec = videoCodec
        self.audioCodec = audioCodec
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.width = try container.decodeIfPresent(Int.self, forKey: .width) ?? 0
        self.height = try container.decodeIfPresent(Int.self, forKey: .height) ?? 0
        self.duration = try container.decodeIfPresent(Int64.self, forKey: .duration) ?? 0
        self.bitRate = try container.decodeIfPresent(Int64.self, forKey: .bitRate) ?? 0
        self.frameRate = try container.decodeIfPresent(Int.self, forKey: .frameRate) ?? 0
        self.videoCodec = try container.decodeIfPresent(String.self, forKey: .videoCodec) ?? ""
        self.audioCodec = try container.decodeIfPresent(String.self, forKey: .audioCodec) ?? ""
    }

    enum CodingKeys: String, CodingKey {
        case width, height, duration, bitRate, frameRate, videoCodec, audioCodec
    }
}

public struct PikPakMediaDetail: Codable, Equatable, Sendable {
    public var mediaId: String
    public var mediaName: String
    public var resolutionName: String
    public var isOrigin: Bool
    public var isDefault: Bool
    public var url: String?
    public var video: PikPakVideoInfo?

    public var displayTitle: String {
        if !resolutionName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return resolutionName
        }
        return mediaName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? mediaId : mediaName
    }

    public init(
        mediaId: String = "",
        mediaName: String = "",
        resolutionName: String = "",
        isOrigin: Bool = false,
        isDefault: Bool = false,
        url: String? = nil,
        video: PikPakVideoInfo? = nil
    ) {
        self.mediaId = mediaId
        self.mediaName = mediaName
        self.resolutionName = resolutionName
        self.isOrigin = isOrigin
        self.isDefault = isDefault
        self.url = url
        self.video = video
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.mediaId = try container.decodeIfPresent(String.self, forKey: .mediaId) ?? ""
        self.mediaName = try container.decodeIfPresent(String.self, forKey: .mediaName) ?? ""
        self.resolutionName = try container.decodeIfPresent(String.self, forKey: .resolutionName) ?? ""
        self.isOrigin = try container.decodeIfPresent(Bool.self, forKey: .isOrigin) ?? false
        self.isDefault = try container.decodeIfPresent(Bool.self, forKey: .isDefault) ?? false
        self.url = try container.decodeIfPresent(String.self, forKey: .url)
        self.video = try container.decodeIfPresent(PikPakVideoInfo.self, forKey: .video)
    }

    enum CodingKeys: String, CodingKey {
        case mediaId, mediaName, resolutionName, isOrigin, isDefault, url, video
    }
}

public struct PikPakFileDetail: Codable, Equatable, Sendable {
    public var node: PikPakNode
    public var webContentLink: String
    public var downloadUrl: String?
    public var links: [String: PikPakDownloadLink]
    public var medias: [PikPakMediaDetail]

    public init(
        node: PikPakNode = PikPakNode(),
        webContentLink: String = "",
        downloadUrl: String? = nil,
        links: [String: PikPakDownloadLink] = [:],
        medias: [PikPakMediaDetail] = []
    ) {
        self.node = node
        self.webContentLink = webContentLink
        self.downloadUrl = downloadUrl
        self.links = links
        self.medias = medias
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.node = try container.decodeIfPresent(PikPakNode.self, forKey: .node) ?? PikPakNode()
        self.webContentLink = try container.decodeIfPresent(String.self, forKey: .webContentLink) ?? ""
        self.downloadUrl = try container.decodeIfPresent(String.self, forKey: .downloadUrl)
        self.links = try container.decodeIfPresent([String: PikPakDownloadLink].self, forKey: .links) ?? [:]
        self.medias = try container.decodeIfPresent([PikPakMediaDetail].self, forKey: .medias) ?? []
    }

    enum CodingKeys: String, CodingKey {
        case node, webContentLink, downloadUrl, links, medias
    }
}

public struct PikPakShareInfo: Codable, Equatable, Sendable {
    public var shareStatus: String
    public var shareStatusText: String
    public var passCodeToken: String
    public var title: String
    public var fileNum: String
    public var expirationAt: String
    public var ownerId: String
    public var files: [PikPakNode]
    public var nextPageToken: String
    public var forbidFollow: Bool

    public init(
        shareStatus: String = "",
        shareStatusText: String = "",
        passCodeToken: String = "",
        title: String = "",
        fileNum: String = "",
        expirationAt: String = "",
        ownerId: String = "",
        files: [PikPakNode] = [],
        nextPageToken: String = "",
        forbidFollow: Bool = false
    ) {
        self.shareStatus = shareStatus
        self.shareStatusText = shareStatusText
        self.passCodeToken = passCodeToken
        self.title = title
        self.fileNum = fileNum
        self.expirationAt = expirationAt
        self.ownerId = ownerId
        self.files = files
        self.nextPageToken = nextPageToken
        self.forbidFollow = forbidFollow
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.shareStatus = try container.decodeIfPresent(String.self, forKey: .shareStatus) ?? ""
        self.shareStatusText = try container.decodeIfPresent(String.self, forKey: .shareStatusText) ?? ""
        self.passCodeToken = try container.decodeIfPresent(String.self, forKey: .passCodeToken) ?? ""
        self.title = try container.decodeIfPresent(String.self, forKey: .title) ?? ""
        self.fileNum = try container.decodeIfPresent(String.self, forKey: .fileNum) ?? ""
        self.expirationAt = try container.decodeIfPresent(String.self, forKey: .expirationAt) ?? ""
        self.ownerId = try container.decodeIfPresent(String.self, forKey: .ownerId) ?? ""
        self.files = try container.decodeIfPresent([PikPakNode].self, forKey: .files) ?? []
        self.nextPageToken = try container.decodeIfPresent(String.self, forKey: .nextPageToken) ?? ""
        self.forbidFollow = try container.decodeIfPresent(Bool.self, forKey: .forbidFollow) ?? false
    }

    enum CodingKeys: String, CodingKey {
        case shareStatus, shareStatusText, passCodeToken, title, fileNum
        case expirationAt, ownerId, files, nextPageToken, forbidFollow
    }
}

public struct PikPakSession: Codable, Equatable, Sendable {
    public var accessToken: String
    public var refreshToken: String
    public var sub: String
    public var expiresAtMillis: Int64
    public var profileId: String
    public var deviceId: String
    public var scope: String

    public init(
        accessToken: String = "",
        refreshToken: String = "",
        sub: String = "",
        expiresAtMillis: Int64 = 0,
        profileId: String = "",
        deviceId: String = "",
        scope: String = ""
    ) {
        self.accessToken = accessToken
        self.refreshToken = refreshToken
        self.sub = sub
        self.expiresAtMillis = expiresAtMillis
        self.profileId = profileId
        self.deviceId = deviceId
        self.scope = scope
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.accessToken = try container.decodeIfPresent(String.self, forKey: .accessToken) ?? ""
        self.refreshToken = try container.decodeIfPresent(String.self, forKey: .refreshToken) ?? ""
        self.sub = try container.decodeIfPresent(String.self, forKey: .sub) ?? ""
        self.expiresAtMillis = try container.decodeIfPresent(Int64.self, forKey: .expiresAtMillis) ?? 0
        self.profileId = try container.decodeIfPresent(String.self, forKey: .profileId) ?? ""
        self.deviceId = try container.decodeIfPresent(String.self, forKey: .deviceId) ?? ""
        self.scope = try container.decodeIfPresent(String.self, forKey: .scope) ?? ""
    }

    enum CodingKeys: String, CodingKey {
        case accessToken, refreshToken, sub, expiresAtMillis, profileId, deviceId, scope
    }
}

public struct PikPakSignInPayload: Equatable, Sendable {
    public var clientId: String
    public var clientSecret: String
    public var deviceId: String
    public var username: String
    public var password: String
    public var captchaToken: String
    public var userBase: String
    public var driveBase: String

    public init(
        clientId: String = "",
        clientSecret: String = "",
        deviceId: String = "",
        username: String = "",
        password: String = "",
        captchaToken: String = "",
        userBase: String = "",
        driveBase: String = ""
    ) {
        self.clientId = clientId
        self.clientSecret = clientSecret
        self.deviceId = deviceId
        self.username = username
        self.password = password
        self.captchaToken = captchaToken
        self.userBase = userBase
        self.driveBase = driveBase
    }
}
