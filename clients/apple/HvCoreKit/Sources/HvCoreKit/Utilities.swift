import Foundation
import CryptoKit

/// 目录导入/导出与记录转换的纯业务逻辑。
public enum CatalogMapping {
    public static func inferSourcePlatform(_ document: CatalogDocument) -> String {
        let declared = document.meta.source.trimmingCharacters(in: .whitespacesAndNewlines)
        if !declared.isEmpty {
            return declared
        }

        let hasTelegram = document.posts.contains { post in
            post.videos.contains { $0.mediaType.caseInsensitiveCompare("telegram") == .orderedSame }
        }
        if hasTelegram { return "telegram" }

        let hasPikPak = document.posts.contains { post in
            post.videos.contains { $0.mediaType.caseInsensitiveCompare("pikpak") == .orderedSame }
        }
        if hasPikPak { return "pikpak" }

        var urls: [String] = []
        for post in document.posts {
            urls.append(post.url)
            for video in post.videos {
                urls.append(video.mp4Url)
            }
        }
        let isX = urls.contains { raw in
            let lower = raw.lowercased()
            return lower.contains("x.com/") || lower.contains("twitter.com/")
        }
        return isX ? "x" : "imported"
    }

    public static func collectAccounts(_ document: CatalogDocument) -> String {
        var accounts: [String] = []
        var seen = Set<String>()
        let separators = CharacterSet(charactersIn: ",; \n\r，")

        func add(_ raw: String?) {
            let name = (raw ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            if name.isEmpty { return }
            for part in name.components(separatedBy: separators) {
                var cleaned = part.trimmingCharacters(in: .whitespacesAndNewlines)
                while cleaned.hasPrefix("@") {
                    cleaned.removeFirst()
                }
                cleaned = cleaned.trimmingCharacters(in: .whitespacesAndNewlines)
                if cleaned.isEmpty { continue }
                let key = cleaned.lowercased()
                if seen.insert(key).inserted {
                    accounts.append(cleaned)
                }
            }
        }

        add(document.meta.account)
        if let list = document.meta.accounts {
            for account in list {
                add(account)
            }
        }
        for post in document.posts {
            add(post.account)
        }
        return accounts.prefix(64).joined(separator: ",")
    }

    public static func findCoverUrl(_ document: CatalogDocument) -> String? {
        for post in document.posts {
            for video in post.videos where !video.previewImageUrl.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return video.previewImageUrl
            }
        }
        return nil
    }

    public static func buildRecord(
        parse: CatalogParseResult,
        id: String,
        fileName: String,
        storedPath: String,
        importedAt: Int64
    ) -> CatalogRecord {
        let document = parse.catalog
        let metaName = document.meta.name.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedFileName = fileName.trimmingCharacters(in: .whitespacesAndNewlines)
        let name: String
        if !metaName.isEmpty {
            name = metaName
        } else if trimmedFileName.isEmpty {
            name = "未命名目录"
        } else {
            name = URL(fileURLWithPath: trimmedFileName).deletingPathExtension().lastPathComponent
        }
        return CatalogRecord(
            id: id,
            name: name,
            sourceKind: "imported",
            fileName: trimmedFileName.isEmpty ? "\(id).json" : fileName,
            storedPath: storedPath,
            importedAt: importedAt,
            clipCount: parse.clipCount,
            playableCount: parse.playableCount,
            customName: "",
            sourcePlatform: inferSourcePlatform(document),
            sourceAccounts: collectAccounts(document),
            refreshedAt: 0,
            coverUrl: findCoverUrl(document) ?? "",
            listOrder: 0
        )
    }

    public static func toClipRecord(catalogId: String, clip: FeedClip) -> ClipRecord {
        let variantsJson: String
        if let variants = clip.variants, !variants.isEmpty,
           let data = try? JSONEncoder().encode(variants),
           let text = String(data: data, encoding: .utf8) {
            variantsJson = text
        } else {
            variantsJson = "[]"
        }
        return ClipRecord(
            catalogId: catalogId,
            itemKey: clip.itemKey,
            postId: clip.postId,
            mediaKey: clip.mediaKey,
            account: clip.account,
            postUrl: clip.postUrl,
            caption: clip.caption,
            createdAtShanghai: clip.createdAtShanghai,
            createdAtEpochMs: clip.createdAtEpochMs,
            possiblySensitive: clip.possiblySensitive,
            mediaType: clip.mediaType,
            durationMs: clip.durationMs,
            durationLabel: clip.durationLabel,
            width: clip.width,
            height: clip.height,
            previewImageUrl: clip.previewImageUrl,
            mp4Url: clip.mp4Url,
            bitRate: clip.bitRate,
            sortIndex: clip.sortIndex,
            variantsJson: variantsJson
        )
    }

    public static func toFavorite(_ clip: ClipRecord, createdAtEpochSeconds: Int64? = nil) -> FavoriteRecord {
        let siteKey = clip.catalogId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "local" : clip.catalogId
        let dramaId = clip.itemKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? clip.mediaKey : clip.itemKey
        return FavoriteRecord(
            siteKey: siteKey,
            dramaId: dramaId,
            title: clip.displayTitle,
            coverUrl: clip.previewImageUrl,
            rating: "",
            categoryTag: clip.mediaType,
            totalEpisodes: 1,
            finished: 0,
            stream: clip.mp4Url,
            createdAt: createdAtEpochSeconds ?? Int64(Date().timeIntervalSince1970)
        )
    }

    public static func toHistory(
        _ clip: ClipRecord,
        positionMs: Int64,
        durationMs: Int64,
        finished: Bool = false,
        watchedAtEpochSeconds: Int64? = nil
    ) -> HistoryRecord {
        let siteKey = clip.catalogId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "local" : clip.catalogId
        let dramaId = clip.itemKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? clip.mediaKey : clip.itemKey
        return HistoryRecord(
            siteKey: siteKey,
            dramaId: dramaId,
            title: clip.displayTitle,
            coverUrl: clip.previewImageUrl,
            episodeIndex: 0,
            episodeTitle: clip.durationLabel,
            lineIndex: 0,
            lineName: "",
            totalEpisodes: 1,
            positionMs: max(0, positionMs),
            durationMs: max(0, durationMs),
            lastWatchedAt: watchedAtEpochSeconds ?? Int64(Date().timeIntervalSince1970),
            stream: clip.mp4Url,
            score: "",
            categoryTag: clip.mediaType,
            finished: finished ? 1 : 0
        )
    }

    public static func toHistory(
        request: PlayRequest,
        positionMs: Int64,
        durationMs: Int64,
        finished: Bool = false,
        watchedAtEpochSeconds: Int64? = nil
    ) -> HistoryRecord {
        let siteKey = (request.catalogId ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? "local"
            : (request.catalogId ?? "local")
        let itemKey = request.itemKey ?? request.url
        let dramaId = itemKey.isEmpty ? request.url : itemKey
        let title: String
        if request.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            title = (request.itemKey ?? "").isEmpty ? "未命名视频" : (request.itemKey ?? "未命名视频")
        } else {
            title = request.title
        }
        return HistoryRecord(
            siteKey: siteKey,
            dramaId: dramaId,
            title: title,
            coverUrl: request.previewImageUrl ?? "",
            episodeIndex: 0,
            episodeTitle: request.subtitle,
            lineIndex: 0,
            lineName: "",
            totalEpisodes: 1,
            positionMs: max(0, positionMs),
            durationMs: max(0, durationMs),
            lastWatchedAt: watchedAtEpochSeconds ?? Int64(Date().timeIntervalSince1970),
            stream: request.url,
            score: "",
            categoryTag: request.mediaType ?? "",
            finished: finished ? 1 : 0
        )
    }

    public static func computeCatalogId(_ canonicalJson: String) -> String {
        let digest = SHA256.hash(data: Data(canonicalJson.utf8))
        let hex = digest.map { String(format: "%02x", $0) }.joined()
        return "cat-" + String(hex.prefix(16))
    }
}

public struct ClipGroup: Equatable, Sendable, Identifiable {
    public let key: String
    public let title: String
    public var items: [ClipRecord]

    public var id: String { key }

    public init(key: String, title: String, items: [ClipRecord]) {
        self.key = key
        self.title = title
        self.items = items
    }
}

/// 目录片段的搜索、筛选与分组纯逻辑。
public enum CatalogQuery {
    public static let groupNone = "none"
    public static let groupAccount = "account"
    public static let groupMediaType = "mediaType"
    public static let groupDate = "date"

    public static let filterAll = "all"
    public static let filterPlayable = "playable"
    public static let filterVideo = "video"
    public static let filterPikPak = "pikpak"
    public static let filterTelegram = "telegram"

    public static func filter(clips: [ClipRecord], searchText: String?, filterMode: String?) -> [ClipRecord] {
        let search = (searchText ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let mode = (filterMode ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? filterAll
            : (filterMode ?? filterAll)
        return clips.filter { clip in
            guard matchesFilter(clip, mode: mode) else { return false }
            if !search.isEmpty && !matchesSearch(clip, search: search) { return false }
            return true
        }
    }

    public static func matchesFilter(_ clip: ClipRecord, mode: String) -> Bool {
        switch mode {
        case filterPlayable:
            return clip.isPlayable
        case filterVideo:
            let lower = clip.mp4Url.lowercased()
            return clip.mediaType.caseInsensitiveCompare("video") == .orderedSame
                || lower.hasPrefix("http://")
                || lower.hasPrefix("https://")
        case filterPikPak:
            return clip.mediaType.caseInsensitiveCompare("pikpak") == .orderedSame
        case filterTelegram:
            return clip.mediaType.caseInsensitiveCompare("telegram") == .orderedSame
        default:
            return true
        }
    }

    public static func matchesSearch(_ clip: ClipRecord, search: String) -> Bool {
        return contains(clip.caption, search)
            || contains(clip.account, search)
            || contains(clip.postId, search)
            || contains(clip.mediaKey, search)
            || contains(clip.createdAtShanghai, search)
    }

    private static func contains(_ value: String, _ search: String) -> Bool {
        !value.isEmpty && value.range(of: search, options: .caseInsensitive) != nil
    }

    public static func filterAndGroup(
        clips: [ClipRecord],
        searchText: String?,
        filterMode: String?,
        groupBy: String?
    ) -> [ClipGroup] {
        let filtered = filter(clips: clips, searchText: searchText, filterMode: filterMode)
        let rawMode = (groupBy ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let mode = rawMode.isEmpty ? groupNone : rawMode

        func keyOf(_ clip: ClipRecord) -> String {
            switch mode {
            case groupAccount:
                var account = clip.account.trimmingCharacters(in: .whitespacesAndNewlines)
                while account.hasPrefix("@") {
                    account.removeFirst()
                }
                return account.lowercased()
            case groupMediaType:
                let value = clip.mediaType.trimmingCharacters(in: .whitespacesAndNewlines)
                return value.isEmpty ? "unknown" : value.lowercased()
            case groupDate:
                let text = clip.createdAtShanghai.trimmingCharacters(in: .whitespacesAndNewlines)
                return String(text.prefix(10))
            default:
                return "all"
            }
        }

        func titleOf(_ key: String) -> String {
            switch mode {
            case groupAccount:
                return key.isEmpty ? "未知账号" : "@\(key)"
            case groupMediaType:
                switch key {
                case "video": return "视频"
                case "pikpak": return "PikPak"
                case "telegram": return "Telegram"
                case "unknown": return "未知类型"
                default: return key
                }
            case groupDate:
                return key.isEmpty ? "未知日期" : key
            default:
                return "全部片段"
            }
        }

        var groups: [ClipGroup] = []
        var index: [String: Int] = [:]
        for clip in filtered {
            let key = keyOf(clip)
            if let position = index[key] {
                groups[position].items.append(clip)
            } else {
                index[key] = groups.count
                groups.append(ClipGroup(key: key, title: titleOf(key), items: [clip]))
            }
        }
        return groups
    }
}

public struct XCookieParseResult: Equatable, Sendable {
    public let success: Bool
    public let authToken: String
    public let ct0: String
    public let error: String?

    public init(success: Bool, authToken: String, ct0: String, error: String?) {
        self.success = success
        self.authToken = authToken
        self.ct0 = ct0
        self.error = error
    }
}

/// 解析用户粘贴的 X Cookie（兼容 "auth_token=...; ct0=..."、多行键值、JSON）。
public enum XCookieParser {
    public static func parse(_ pasted: String?) -> XCookieParseResult {
        let raw = (pasted ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if raw.isEmpty {
            return XCookieParseResult(success: false, authToken: "", ct0: "", error: "请粘贴包含 auth_token 和 ct0 的 Cookie。")
        }

        var values: [String: String] = [:]

        if raw.hasPrefix("{") {
            guard let data = raw.data(using: .utf8),
                  let object = try? JSONSerialization.jsonObject(with: data),
                  let dict = object as? [String: Any] else {
                return XCookieParseResult(success: false, authToken: "", ct0: "", error: "JSON 格式的 Cookie 无法解析。")
            }
            for (rawKey, rawValue) in dict {
                guard let value = rawValue as? String else { continue }
                let key = normalizeKey(rawKey)
                let trimmed = value.trimmingCharacters(in: .whitespacesAndNewlines)
                if !trimmed.isEmpty {
                    values[key] = trimmed
                }
            }
        } else {
            let separators = CharacterSet(charactersIn: ";\n\r&")
            for segmentRaw in raw.components(separatedBy: separators) {
                let segment = segmentRaw.trimmingCharacters(in: .whitespacesAndNewlines)
                if segment.isEmpty { continue }
                guard let equalsIndex = segment.firstIndex(of: "=") else { continue }
                let keyPart = String(segment[..<equalsIndex])
                let valueStart = segment.index(after: equalsIndex)
                if valueStart >= segment.endIndex { continue }
                let valuePart = String(segment[valueStart...])
                    .trimmingCharacters(in: .whitespacesAndNewlines)
                    .trimmingCharacters(in: CharacterSet(charactersIn: "\""))
                let key = normalizeKey(keyPart)
                if !valuePart.isEmpty {
                    values[key] = valuePart
                }
            }
        }

        let authToken = values["auth_token"] ?? ""
        let ct0 = values["ct0"] ?? ""
        if authToken.isEmpty || ct0.isEmpty {
            return XCookieParseResult(
                success: false,
                authToken: authToken,
                ct0: ct0,
                error: "Cookie 里缺少 auth_token 或 ct0。"
            )
        }
        if !isValidHeaderValue(authToken) || !isValidHeaderValue(ct0) {
            return XCookieParseResult(
                success: false,
                authToken: "",
                ct0: "",
                error: "Cookie 值里不能包含换行或分号。"
            )
        }
        return XCookieParseResult(success: true, authToken: authToken, ct0: ct0, error: nil)
    }

    public static func isValidHeaderValue(_ value: String?) -> Bool {
        guard let value = value else { return false }
        if value.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return false }
        return !value.contains("\r") && !value.contains("\n") && !value.contains(";")
    }

    private static func normalizeKey(_ raw: String) -> String {
        let key = raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        switch key {
        case "auth_token", "authtoken": return "auth_token"
        case "ct0": return "ct0"
        default: return key
        }
    }
}

/// 判断 WebView 嗅探到的 URL 是否可能是可播放媒体地址。
public enum MediaUrlSniffer {
    private static let extensions = [
        ".mp4", ".m3u8", ".mpd", ".webm", ".mov", ".mkv", ".ts", ".flv"
    ]

    public static func isLikelyMediaUrl(_ url: String?, contentType: String? = nil) -> Bool {
        if let rawType = contentType?.trimmingCharacters(in: .whitespacesAndNewlines), !rawType.isEmpty {
            let type = rawType.lowercased()
            if type.contains("video/")
                || type.contains("mpegurl")
                || type.contains("dash+xml")
                || type.contains("octet-stream") {
                return true
            }
        }
        guard let rawUrl = url?.trimmingCharacters(in: .whitespacesAndNewlines), !rawUrl.isEmpty,
              let parsed = URL(string: rawUrl), let scheme = parsed.scheme?.lowercased(),
              scheme == "http" || scheme == "https" else {
            return false
        }
        let path = parsed.path.lowercased()
        return extensions.contains { path.hasSuffix($0) }
    }
}

/// 解析 Park 插件 feed/search/detail 的原始 JSON 返回值。
public enum PluginResultParser {
    public static func parsePage(_ value: Any, fallbackPage: Int = 1) -> PluginPageResult {
        var result = PluginPageResult(items: [], page: fallbackPage, hasNext: false)
        var rawItems: [Any]?

        if let array = value as? [Any] {
            rawItems = array
        } else if let object = value as? [String: Any] {
            rawItems = (object["items"] as? [Any])
                ?? (object["list"] as? [Any])
                ?? (object["data"] as? [Any])
            if let page = HvJSON.anyInt(object["page"]) {
                result.page = page
            }
            if let hasNext = HvJSON.anyBool(object["hasNext"]) {
                result.hasNext = hasNext
            }
        }

        if let items = rawItems {
            for raw in items {
                guard let itemObject = raw as? [String: Any] else { continue }
                let item = parseItem(itemObject)
                if !item.id.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    || !item.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    result.items.append(item)
                }
            }
        }
        return result
    }

    public static func parseItem(_ object: [String: Any]) -> PluginItem {
        let id = HvJSON.anyString(object["id"])
            ?? HvJSON.anyString(object["slug"])
            ?? ""
        let title = HvJSON.anyString(object["title"])
            ?? HvJSON.anyString(object["name"])
            ?? ""
        let cover = HvJSON.anyString(object["cover"])
            ?? HvJSON.anyString(object["image"])
            ?? HvJSON.anyString(object["thumbnail"])
            ?? ""
        let description = HvJSON.anyString(object["description"])
            ?? HvJSON.anyString(object["desc"])
            ?? ""
        let url = HvJSON.anyString(object["url"]) ?? ""
        return PluginItem(id: id, title: title, cover: cover, description: description, url: url)
    }

    public static func parseDetail(_ value: Any?) -> PluginDetail {
        guard let value = value, let object = value as? [String: Any] else {
            return PluginDetail(raw: value.map { JSONValue.from(any: $0) })
        }
        var detail = PluginDetail(raw: JSONValue.from(any: value))
        detail.id = HvJSON.anyString(object["id"]) ?? ""
        detail.title = HvJSON.anyString(object["title"]) ?? HvJSON.anyString(object["name"]) ?? ""
        detail.cover = HvJSON.anyString(object["cover"]) ?? ""
        detail.description = HvJSON.anyString(object["description"]) ?? HvJSON.anyString(object["summary"]) ?? ""

        if let tags = object["tags"] as? [Any] {
            for tag in tags {
                if let text = HvJSON.anyString(tag), !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    detail.tags.append(text)
                }
            }
        }
        if let chapters = object["chapters"] as? [Any] {
            for raw in chapters {
                guard let chapterObject = raw as? [String: Any] else { continue }
                detail.chapters.append(PluginChapter(
                    id: HvJSON.anyString(chapterObject["id"]) ?? "",
                    title: HvJSON.anyString(chapterObject["title"]) ?? "",
                    url: HvJSON.anyString(chapterObject["url"]) ?? ""
                ))
            }
        }
        return detail
    }
}

/// 从目录片段构造播放请求（含 PikPak/Telegram 引用提示）。
public enum ClipPlayback {
    public static func buildRequest(
        clip: ClipRecord,
        catalog: CatalogRecord?,
        startPositionMs: Int64? = nil
    ) -> PlayRequest {
        var parts: [String] = []
        if let title = catalog?.displayTitle, !title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            parts.append(title)
        }
        if !clip.account.isEmpty { parts.append(clip.account) }
        if !clip.durationLabel.isEmpty { parts.append(clip.durationLabel) }
        if !clip.resolutionLabel.isEmpty { parts.append(clip.resolutionLabel) }
        return PlayRequest(
            title: clip.displayTitle,
            subtitle: parts.joined(separator: " · "),
            url: resolveStreamUrl(clip),
            catalogId: clip.catalogId,
            itemKey: clip.itemKey,
            postId: clip.postId,
            account: clip.account,
            previewImageUrl: clip.previewImageUrl,
            postUrl: clip.postUrl,
            mediaType: clip.mediaType,
            startPositionMs: startPositionMs,
            startRate: 1.0
        )
    }

    public static func resolveStreamUrl(_ clip: ClipRecord) -> String {
        let raw = clip.mp4Url
        let lower = raw.lowercased()
        if lower.hasPrefix("http://")
            || lower.hasPrefix("https://")
            || lower.hasPrefix("holyvideo-pp://")
            || lower.hasPrefix("holyvideo-tg://")
            || lower.hasPrefix("file://") {
            return raw
        }

        let variantsText = clip.variantsJson.trimmingCharacters(in: .whitespacesAndNewlines)
        if !variantsText.isEmpty,
           let data = variantsText.data(using: .utf8),
           let variants = try? JSONDecoder().decode([SourceVariant].self, from: data),
           let direct = variants.first(where: { variant in
               let value = variant.url.lowercased()
               return value.hasPrefix("http://") || value.hasPrefix("https://") || value.hasPrefix("holyvideo-pp://")
           }), !direct.url.isEmpty {
            return direct.url
        }

        if clip.mediaType.caseInsensitiveCompare("pikpak") == .orderedSame, clip.mediaKey.hasPrefix("pp1.") {
            let parts = clip.mediaKey.split(separator: ".", omittingEmptySubsequences: false).map(String.init)
            if parts.count == 5 {
                let media = parts[3] == "-" ? "-" : parts[3]
                return "holyvideo-pp://\(parts[1])/\(parts[2])/\(media)"
            }
        }
        return ""
    }
}
