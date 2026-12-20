import Foundation

public struct PluginFeedInfo: Codable, Equatable, Sendable {
    public var key: String
    public var label: String

    public init(key: String = "", label: String = "") {
        self.key = key
        self.label = label
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.key = try container.decodeIfPresent(String.self, forKey: .key) ?? ""
        self.label = try container.decodeIfPresent(String.self, forKey: .label) ?? ""
    }

    enum CodingKeys: String, CodingKey {
        case key, label
    }
}

public struct PluginManifest: Codable, Equatable, Sendable {
    public var apiVersion: JSONValue?
    public var key: String
    public var name: String
    public var version: String
    public var type: String
    public var category: String
    public var description: String
    public var homepage: String
    public var domains: [String]?
    public var feeds: [PluginFeedInfo]?
    public var defaultFeed: String
    public var capabilities: [String: JSONValue]?

    public init(
        apiVersion: JSONValue? = nil,
        key: String = "",
        name: String = "",
        version: String = "",
        type: String = "",
        category: String = "",
        description: String = "",
        homepage: String = "",
        domains: [String]? = nil,
        feeds: [PluginFeedInfo]? = nil,
        defaultFeed: String = "",
        capabilities: [String: JSONValue]? = nil
    ) {
        self.apiVersion = apiVersion
        self.key = key
        self.name = name
        self.version = version
        self.type = type
        self.category = category
        self.description = description
        self.homepage = homepage
        self.domains = domains
        self.feeds = feeds
        self.defaultFeed = defaultFeed
        self.capabilities = capabilities
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.apiVersion = try container.decodeIfPresent(JSONValue.self, forKey: .apiVersion)
        self.key = try container.decodeIfPresent(String.self, forKey: .key) ?? ""
        self.name = try container.decodeIfPresent(String.self, forKey: .name) ?? ""
        self.version = try container.decodeIfPresent(String.self, forKey: .version) ?? ""
        self.type = try container.decodeIfPresent(String.self, forKey: .type) ?? ""
        self.category = try container.decodeIfPresent(String.self, forKey: .category) ?? ""
        self.description = try container.decodeIfPresent(String.self, forKey: .description) ?? ""
        self.homepage = try container.decodeIfPresent(String.self, forKey: .homepage) ?? ""
        self.domains = try container.decodeIfPresent([String].self, forKey: .domains)
        self.feeds = try container.decodeIfPresent([PluginFeedInfo].self, forKey: .feeds)
        self.defaultFeed = try container.decodeIfPresent(String.self, forKey: .defaultFeed) ?? ""
        self.capabilities = try container.decodeIfPresent([String: JSONValue].self, forKey: .capabilities)
    }

    enum CodingKeys: String, CodingKey {
        case apiVersion, key, name, version, type, category, description
        case homepage, domains, feeds, defaultFeed, capabilities
    }

    public func displaySummary() -> String {
        let feedText: String
        if let feeds = feeds, !feeds.isEmpty {
            feedText = feeds.map { feed in
                label(for: feed)
            }.joined(separator: "、")
        } else {
            feedText = "无"
        }
        return "\(name) v\(version)（key=\(key)，类型=\(type)）\n\(description)\n首页：\(homepage)\n列表：\(feedText)"
    }

    private func label(for feed: PluginFeedInfo) -> String {
        feed.label.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? feed.key
            : "\(feed.label)(\(feed.key))"
    }
}

public struct PluginItem: Codable, Equatable, Sendable {
    public var id: String
    public var title: String
    public var cover: String
    public var description: String
    public var url: String

    public init(id: String = "", title: String = "", cover: String = "", description: String = "", url: String = "") {
        self.id = id
        self.title = title
        self.cover = cover
        self.description = description
        self.url = url
    }
}

public struct PluginPageResult: Equatable, Sendable {
    public var items: [PluginItem]
    public var page: Int
    public var hasNext: Bool

    public init(items: [PluginItem] = [], page: Int = 1, hasNext: Bool = false) {
        self.items = items
        self.page = page
        self.hasNext = hasNext
    }
}

public struct PluginChapter: Codable, Equatable, Sendable {
    public var id: String
    public var title: String
    public var url: String

    public init(id: String = "", title: String = "", url: String = "") {
        self.id = id
        self.title = title
        self.url = url
    }
}

public struct PluginDetail: Equatable, Sendable {
    public var id: String
    public var title: String
    public var cover: String
    public var description: String
    public var tags: [String]
    public var chapters: [PluginChapter]
    public var raw: JSONValue?

    public init(
        id: String = "",
        title: String = "",
        cover: String = "",
        description: String = "",
        tags: [String] = [],
        chapters: [PluginChapter] = [],
        raw: JSONValue? = nil
    ) {
        self.id = id
        self.title = title
        self.cover = cover
        self.description = description
        self.tags = tags
        self.chapters = chapters
        self.raw = raw
    }

    public func displaySummary() -> String {
        let tagText = tags.isEmpty ? "无" : tags.joined(separator: "、")
        return "标题：\(title)\n编号：\(id)\n简介：\(description)\n标签：\(tagText)\n章节数：\(chapters.count)"
    }
}

public struct PluginVideo: Codable, Equatable, Sendable {
    public var url: String
    public var label: String
    public var quality: Int?
    public var format: String
    public var preferred: Bool
    public var headers: [String: String]?

    public init(
        url: String = "",
        label: String = "",
        quality: Int? = nil,
        format: String = "",
        preferred: Bool = false,
        headers: [String: String]? = nil
    ) {
        self.url = url
        self.label = label
        self.quality = quality
        self.format = format
        self.preferred = preferred
        self.headers = headers
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.url = try container.decodeIfPresent(String.self, forKey: .url) ?? ""
        self.label = try container.decodeIfPresent(String.self, forKey: .label) ?? ""
        self.quality = try container.decodeIfPresent(Int.self, forKey: .quality)
        self.format = try container.decodeIfPresent(String.self, forKey: .format) ?? ""
        self.preferred = try container.decodeIfPresent(Bool.self, forKey: .preferred) ?? false
        self.headers = try container.decodeIfPresent([String: String].self, forKey: .headers)
    }

    enum CodingKeys: String, CodingKey {
        case url, label, quality, format, preferred, headers
    }

    public func displayLabel() -> String {
        let trimmedLabel = label.trimmingCharacters(in: .whitespacesAndNewlines)
        let base: String
        if !trimmedLabel.isEmpty {
            base = trimmedLabel
        } else if let quality = quality {
            base = "\(quality)P"
        } else {
            base = "视频"
        }
        let formatPart = format.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "" : " · \(format)"
        let preferredPart = preferred ? " · 推荐" : ""
        return "\(base)\(formatPart)\(preferredPart)"
    }
}
