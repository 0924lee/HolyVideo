import Foundation

public struct ProxyInfo: Codable, Equatable, Sendable {
    public var address: String
    public var port: Int
    public var baseUrl: String

    public init(address: String = "", port: Int = 0, baseUrl: String = "") {
        self.address = address
        self.port = port
        self.baseUrl = baseUrl
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.address = try container.decodeIfPresent(String.self, forKey: .address) ?? ""
        self.port = try container.decodeIfPresent(Int.self, forKey: .port) ?? 0
        self.baseUrl = try container.decodeIfPresent(String.self, forKey: .baseUrl) ?? ""
    }

    enum CodingKeys: String, CodingKey {
        case address, port, baseUrl
    }
}

public struct ProxyRoute: Codable, Equatable, Sendable {
    public var localUrl: String

    public init(localUrl: String = "") {
        self.localUrl = localUrl
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.localUrl = try container.decodeIfPresent(String.self, forKey: .localUrl) ?? ""
    }

    enum CodingKeys: String, CodingKey {
        case localUrl
    }
}

public struct ProxyStatus: Codable, Equatable, Sendable {
    public var running: Bool
    public var address: String?
    public var routes: Int

    public init(running: Bool = false, address: String? = nil, routes: Int = 0) {
        self.running = running
        self.address = address
        self.routes = routes
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.running = try container.decodeIfPresent(Bool.self, forKey: .running) ?? false
        self.address = try container.decodeIfPresent(String.self, forKey: .address)
        self.routes = try container.decodeIfPresent(Int.self, forKey: .routes) ?? 0
    }

    enum CodingKeys: String, CodingKey {
        case running, address, routes
    }
}

/// 跳转播放器时传递的播放请求。
public struct PlayRequest: Equatable, Sendable {
    public var title: String
    public var subtitle: String
    public var url: String
    public var headers: [String: String]?
    public var catalogId: String?
    public var itemKey: String?
    public var postId: String?
    public var account: String?
    public var previewImageUrl: String?
    public var postUrl: String?
    public var mediaType: String?
    public var startPositionMs: Int64?
    public var startRate: Double

    public init(
        title: String = "",
        subtitle: String = "",
        url: String = "",
        headers: [String: String]? = nil,
        catalogId: String? = nil,
        itemKey: String? = nil,
        postId: String? = nil,
        account: String? = nil,
        previewImageUrl: String? = nil,
        postUrl: String? = nil,
        mediaType: String? = nil,
        startPositionMs: Int64? = nil,
        startRate: Double = 1.0
    ) {
        self.title = title
        self.subtitle = subtitle
        self.url = url
        self.headers = headers
        self.catalogId = catalogId
        self.itemKey = itemKey
        self.postId = postId
        self.account = account
        self.previewImageUrl = previewImageUrl
        self.postUrl = postUrl
        self.mediaType = mediaType
        self.startPositionMs = startPositionMs
        self.startRate = startRate
    }

    public var hasHistoryIdentity: Bool {
        !(itemKey ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }
}

/// 播放准备结果：本地回环地址或明确的能力缺失提示。
public struct PlaybackPreparation: Equatable, Sendable {
    public var ready: Bool
    public var sourceUrl: String
    public var proxied: Bool
    public var message: String
    public var requiresTdlib: Bool
    public var requiresPikPakResolve: Bool

    public init(
        ready: Bool = false,
        sourceUrl: String = "",
        proxied: Bool = false,
        message: String = "",
        requiresTdlib: Bool = false,
        requiresPikPakResolve: Bool = false
    ) {
        self.ready = ready
        self.sourceUrl = sourceUrl
        self.proxied = proxied
        self.message = message
        self.requiresTdlib = requiresTdlib
        self.requiresPikPakResolve = requiresPikPakResolve
    }
}
