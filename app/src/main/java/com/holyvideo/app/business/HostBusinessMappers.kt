package com.holyvideo.app.business

import com.holyvideo.app.catalog.ClipBuild
import com.holyvideo.app.catalog.FeedClip
import com.holyvideo.app.catalog.ParsedFile
import com.holyvideo.app.catalog.PostRecord
import com.holyvideo.app.catalog.ResolvedSource
import com.holyvideo.app.catalog.SourceDocument
import com.holyvideo.app.catalog.SourceKind
import com.holyvideo.app.catalog.SourceVariant
import com.holyvideo.app.catalog.VideoAsset
import com.holyvideo.app.cms.CmsAuthor
import com.holyvideo.app.cms.CmsAuthorDirectory
import com.holyvideo.app.cms.CmsCategory
import com.holyvideo.app.cms.CmsComment
import com.holyvideo.app.cms.CmsCommentPage
import com.holyvideo.app.cms.CmsCounts
import com.holyvideo.app.cms.CmsDetail
import com.holyvideo.app.cms.CmsEpisode
import com.holyvideo.app.cms.CmsItem
import com.holyvideo.app.cms.CmsLine
import com.holyvideo.app.cms.CmsPage
import com.holyvideo.app.cms.CmsPlayDecrypt
import com.holyvideo.app.cms.CmsTagChip
import com.holyvideo.app.cms.CmsTagDirectory
import com.holyvideo.app.cms.CmsTagGroup
import com.holyvideo.app.cms.SubscriptionDraft
import com.holyvideo.app.cms.SubscriptionSite
import com.holyvideo.app.plugin.CoverCipherSpec
import com.holyvideo.app.plugin.ImportDecision
import com.holyvideo.app.plugin.PluginAccountField
import com.holyvideo.app.plugin.PluginHotSearch
import com.holyvideo.app.plugin.PluginPlayQuality
import com.holyvideo.app.plugin.PluginPlayResult
import com.holyvideo.app.plugin.PostBody
import com.holyvideo.app.plugin.PluginAccountLogin
import com.holyvideo.app.plugin.PluginCapabilities
import com.holyvideo.app.plugin.PluginChannel
import com.holyvideo.app.plugin.PluginChip
import com.holyvideo.app.plugin.PluginDocument
import com.holyvideo.app.plugin.PluginSort
import com.holyvideo.app.xcollect.XCatalogDraft
import com.holyvideo.app.xcollect.XLinkedTweet
import com.holyvideo.app.xcollect.XRawPost
import com.holyvideo.app.xcollect.XRawVideo
import com.holyvideo.app.xcollect.XTimelinePage
import com.holyvideo.app.xcollect.XUserProfile
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

internal fun JsonElement?.asObject(): JsonObject? = this as? JsonObject
internal fun JsonElement?.asArray(): JsonArray? = this as? JsonArray
internal fun JsonElement?.str(): String = (this as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun JsonElement?.num(): Int = (this as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() } ?: 0
internal fun JsonElement?.longNum(): Long = (this as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() } ?: 0L
internal fun JsonElement?.flag(): Boolean = (this as? JsonPrimitive)?.booleanOrNull == true

internal fun objectField(root: JsonObject, key: String): JsonObject = root[key]?.jsonObject ?: JsonObject(emptyMap())
internal fun arrayField(root: JsonObject, key: String): JsonArray = root[key]?.jsonArray ?: JsonArray(emptyList())

internal fun toSourceVariant(el: JsonElement): SourceVariant = SourceVariant(
    url = el.asObject()?.get("url").str(),
    width = el.asObject()?.get("width").num(),
    height = el.asObject()?.get("height").num(),
    bitRate = el.asObject()?.get("bitRate").num(),
    contentType = el.asObject()?.get("contentType").str(),
    label = el.asObject()?.get("label").str(),
)

internal fun toVideoAsset(el: JsonElement): VideoAsset = VideoAsset(
    mediaKey = el.asObject()?.get("mediaKey").str(),
    mediaType = el.asObject()?.get("mediaType").str(),
    durationMs = el.asObject()?.get("durationMs").longNum(),
    durationLabel = el.asObject()?.get("durationLabel").str(),
    width = el.asObject()?.get("width").num(),
    height = el.asObject()?.get("height").num(),
    previewImageUrl = el.asObject()?.get("previewImageUrl").str(),
    mp4Url = el.asObject()?.get("mp4Url").str(),
    bitRate = el.asObject()?.get("bitRate").num(),
    account = el.asObject()?.get("account").str(),
    postUrl = el.asObject()?.get("postUrl").str(),
    caption = el.asObject()?.get("caption").str(),
    createdAtShanghai = el.asObject()?.get("createdAtShanghai").str(),
    possiblySensitive = el.asObject()?.get("possiblySensitive").flag(),
    variants = arrayField(el.asObject() ?: JsonObject(emptyMap()), "variants").map(::toSourceVariant),
)

internal fun toPostRecord(el: JsonElement): PostRecord = PostRecord(
    account = el.asObject()?.get("account").str(),
    postId = el.asObject()?.get("postId").str(),
    postUrl = el.asObject()?.get("postUrl").str(),
    caption = el.asObject()?.get("caption").str(),
    createdAtShanghai = el.asObject()?.get("createdAtShanghai").str(),
    durationLabel = el.asObject()?.get("durationLabel").str(),
    possiblySensitive = el.asObject()?.get("possiblySensitive").flag(),
    videos = arrayField(el.asObject() ?: JsonObject(emptyMap()), "videos").map(::toVideoAsset),
)

internal fun toParsedFile(el: JsonElement): ParsedFile = ParsedFile(
    suggestedName = el.asObject()?.get("suggestedName").str(),
    format = el.asObject()?.get("format").str(),
    posts = arrayField(el.asObject() ?: JsonObject(emptyMap()), "posts").map(::toPostRecord),
    warnings = arrayField(el.asObject() ?: JsonObject(emptyMap()), "warnings").map { it.str() },
)

internal fun toFeedClip(el: JsonElement): FeedClip {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return FeedClip(
        itemKey = obj["itemKey"].str(),
        postId = obj["postId"].str(),
        mediaKey = obj["mediaKey"].str(),
        account = obj["account"].str(),
        postUrl = obj["postUrl"].str(),
        caption = obj["caption"].str(),
        createdAtShanghai = obj["createdAtShanghai"].str(),
        createdAtEpochMs = obj["createdAtEpochMs"].longNum(),
        possiblySensitive = obj["possiblySensitive"].flag(),
        mediaType = obj["mediaType"].str(),
        durationMs = obj["durationMs"].longNum(),
        durationLabel = obj["durationLabel"].str(),
        width = obj["width"].num(),
        height = obj["height"].num(),
        previewImageUrl = obj["previewImageUrl"].str(),
        mp4Url = obj["mp4Url"].str(),
        bitRate = obj["bitRate"].num(),
        variants = arrayField(obj, "variants").map(::toSourceVariant),
        sortIndex = obj["sortIndex"].num(),
    )
}

internal fun toClipBuild(el: JsonElement): ClipBuild {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return ClipBuild(
        clips = arrayField(obj, "clips").map(::toFeedClip),
        duplicatesSkipped = obj["duplicatesSkipped"].num(),
    )
}

internal fun toResolvedSource(el: JsonElement): ResolvedSource {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    val kind = runCatching { SourceKind.valueOf(obj["kind"].str()) }.getOrDefault(SourceKind.NeedsConfig)
    return ResolvedSource(
        kind = kind,
        handles = arrayField(obj, "handles").map { it.str() },
        message = obj["message"].str(),
    )
}

internal fun toSubscriptionDraft(el: JsonElement): SubscriptionDraft {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    val items = arrayField(obj, "items").map { item ->
        val row = item.asObject() ?: JsonObject(emptyMap())
        SubscriptionSite(
            key = row["key"].str(),
            name = row["name"].str(),
            api = row["api"].str(),
            host = row["host"].str(),
            installed = row["installed"].flag(),
            cleartext = row["cleartext"].flag(),
        )
    }
    return SubscriptionDraft(
        items = items,
        httpSkipped = obj["httpSkipped"].num(),
        deduped = obj["deduped"].num(),
        rejected = obj["rejected"].num(),
        overLimit = obj["overLimit"].num(),
        listedApis = arrayField(obj, "listedApis").map { it.str() }.toCollection(linkedSetOf()),
        sources = arrayField(obj, "sources").map { it.str() },
    )
}

internal fun toPluginSort(el: JsonElement): PluginSort {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return PluginSort(
        key = obj["key"].str(),
        name = obj["name"].str(),
        default = obj["default"].flag(),
    )
}

internal fun toPluginDocument(el: JsonElement): PluginDocument {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    val capObj = objectField(obj, "capabilities")
    val capabilities = PluginCapabilities(
        home = capObj["home"].flag(),
        search = capObj["search"].flag(),
        categories = capObj["categories"].flag(),
        tags = capObj["tags"].flag(),
        episodes = capObj["episodes"].flag(),
        related = capObj["related"].flag(),
        hls = capObj["hls"].flag(),
        mp4 = capObj["mp4"].flag(),
        lines = capObj["lines"].flag(),
        topics = capObj["topics"].flag(),
        authors = capObj["authors"].flag(),
        rankings = capObj["rankings"].flag(),
        posts = capObj["posts"].flag(),
        topicsDeclared = capObj["topicsDeclared"].flag(),
        comments = capObj["comments"].flag(),
        account = capObj["account"].flag(),
    )
    val coverObj = obj["cover"]?.asObject()
    val cover = coverObj?.let {
        CoverCipherSpec(
            algorithm = it["algorithm"].str(),
            key = it["key"].str(),
            iv = it["iv"].str(),
        )
    }
    val loginObj = obj["accountLogin"]?.asObject()
    val login = loginObj?.let { row ->
        PluginAccountLogin(
            enabled = row["enabled"].flag(),
            fields = arrayField(row, "fields").map { fieldEl ->
                val field = fieldEl.asObject() ?: JsonObject(emptyMap())
                PluginAccountField(
                    name = field["name"].str(),
                    type = field["type"].str(),
                    label = field["label"].str(),
                    placeholder = field["placeholder"].str(),
                    required = field["required"].flag(),
                    minLength = field["minLength"].num(),
                    maxLength = field["maxLength"].num(),
                )
            },
            submitLabel = row["submitLabel"].str().ifBlank { "登录" },
        )
    }
    return PluginDocument(
        rawJson = obj["rawJson"].str(),
        id = obj["id"].str(),
        name = obj["name"].str(),
        version = obj["version"].str(),
        apiVersion = obj["apiVersion"].str(),
        code = obj["code"].str(),
        updateUrls = arrayField(obj, "updateUrls").map { it.str() },
        origins = arrayField(obj, "origins").map { it.str() },
        mediaOrigins = arrayField(obj, "mediaOrigins").map { it.str() },
        publishOrigins = arrayField(obj, "publishOrigins").map { it.str() },
        capabilities = capabilities,
        shortcuts = arrayField(obj, "shortcuts").map { chipEl ->
            val chip = chipEl.asObject() ?: JsonObject(emptyMap())
            PluginChip(
                id = chip["id"].str(),
                label = chip["label"].str(),
                sorts = arrayField(chip, "sorts").map(::toPluginSort),
            )
        },
        channels = arrayField(obj, "channels").map { channelEl ->
            val channel = channelEl.asObject() ?: JsonObject(emptyMap())
            PluginChannel(
                id = channel["id"].str(),
                label = channel["label"].str(),
                sorts = arrayField(channel, "sorts").map(::toPluginSort),
                kind = channel["kind"].str(),
                route = channel["route"].str(),
            )
        },
        cover = cover,
        poster = obj["poster"].str(),
        description = obj["description"].str(),
        author = obj["author"].str(),
        signaturePresent = obj["signaturePresent"].flag(),
        accountLogin = login,
        catalogSorts = arrayField(obj, "catalogSorts").map(::toPluginSort),
    )
}

internal fun toImportDecision(el: JsonElement): ImportDecision {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return when (obj["kind"].str()) {
        "Plugin" -> ImportDecision.Plugin(toPluginDocument(obj["document"] ?: JsonNull))
        "Plugins" -> ImportDecision.Plugins(
            documents = arrayField(obj, "documents").map(::toPluginDocument),
            skipped = arrayField(obj, "skipped").map { it.str() },
        )
        "Fetch" -> ImportDecision.Fetch(obj["url"].str())
        "MacCms" -> ImportDecision.MacCms(obj["json"].str())
        "Playlist" -> ImportDecision.Playlist(obj["text"].str())
        "Failed" -> ImportDecision.Failed(obj["message"].str())
        else -> ImportDecision.Plain(obj["text"].str())
    }
}

internal fun toXUserProfile(el: JsonElement): XUserProfile {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return XUserProfile(
        id = obj["id"].str(),
        screenName = obj["screenName"].str(),
        protectedAccount = obj["protectedAccount"].flag(),
    )
}

internal fun toXRawVideo(el: JsonElement): XRawVideo {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return XRawVideo(
        mediaType = obj["mediaType"].str(),
        mediaKey = obj["mediaKey"].str(),
        durationMs = obj["durationMs"].longNum(),
        width = obj["width"].num(),
        height = obj["height"].num(),
        preview = obj["preview"].str(),
        sourceUserId = obj["sourceUserId"].str(),
        variants = arrayField(obj, "variants").map(::toSourceVariant),
    )
}

internal fun toXRawPost(el: JsonElement): XRawPost {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return XRawPost(
        id = obj["id"].str(),
        caption = obj["caption"].str(),
        createdAt = obj["createdAt"].str(),
        isRetweet = obj["isRetweet"].flag(),
        isReply = obj["isReply"].flag(),
        possiblySensitive = obj["possiblySensitive"].flag(),
        hashtags = arrayField(obj, "hashtags").map { it.str() },
        videos = arrayField(obj, "videos").map(::toXRawVideo),
        linkStatusIds = arrayField(obj, "linkStatusIds").map { it.str() },
    )
}

internal fun toXTimelinePage(el: JsonElement): XTimelinePage {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    val cursorEl = obj["cursor"]
    val cursor = if (cursorEl == null || cursorEl is JsonNull) null else cursorEl.str()
    return XTimelinePage(
        posts = arrayField(obj, "posts").map(::toXRawPost),
        cursor = cursor,
    )
}

internal fun toXLinkedTweet(el: JsonElement): XLinkedTweet {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return XLinkedTweet(
        videos = arrayField(obj, "videos").map(::toXRawVideo),
        caption = obj["caption"].str(),
        hashtags = arrayField(obj, "hashtags").map { it.str() },
    )
}

internal fun toXCatalogDraft(el: JsonElement): XCatalogDraft {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return XCatalogDraft(
        json = obj["json"].str(),
        markdown = obj["markdown"].str(),
        kept = obj["kept"].num(),
        skippedRetweets = obj["skippedRetweets"].num(),
        skippedReplies = obj["skippedReplies"].num(),
        skippedNoVideo = obj["skippedNoVideo"].num(),
        skippedForeign = obj["skippedForeign"].num(),
        skippedSafety = obj["skippedSafety"].num(),
        safetyIds = arrayField(obj, "safetyIds").map { it.str() },
    )
}

// ---- Kotlin model -> Rust payload JSON ----

internal fun variantJson(variant: SourceVariant): JsonObject = buildJsonObject {
    put("url", variant.url)
    put("width", variant.width)
    put("height", variant.height)
    put("bitRate", variant.bitRate)
    put("contentType", variant.contentType)
    put("label", variant.label)
}

internal fun videoAssetJson(video: VideoAsset): JsonObject = buildJsonObject {
    put("mediaKey", video.mediaKey)
    put("mediaType", video.mediaType)
    put("durationMs", video.durationMs)
    put("durationLabel", video.durationLabel)
    put("width", video.width)
    put("height", video.height)
    put("previewImageUrl", video.previewImageUrl)
    put("mp4Url", video.mp4Url)
    put("bitRate", video.bitRate)
    put("account", video.account)
    put("postUrl", video.postUrl)
    put("caption", video.caption)
    put("createdAtShanghai", video.createdAtShanghai)
    put("possiblySensitive", video.possiblySensitive)
    put("variants", buildJsonArray { video.variants.forEach { add(variantJson(it)) } })
}

internal fun postJson(post: PostRecord): JsonObject = buildJsonObject {
    put("account", post.account)
    put("postId", post.postId)
    put("postUrl", post.postUrl)
    put("caption", post.caption)
    put("createdAtShanghai", post.createdAtShanghai)
    put("durationLabel", post.durationLabel)
    put("possiblySensitive", post.possiblySensitive)
    put("videos", buildJsonArray { post.videos.forEach { add(videoAssetJson(it)) } })
}

internal fun feedClipJson(clip: FeedClip): JsonObject = buildJsonObject {
    put("itemKey", clip.itemKey)
    put("postId", clip.postId)
    put("mediaKey", clip.mediaKey)
    put("account", clip.account)
    put("postUrl", clip.postUrl)
    put("caption", clip.caption)
    put("createdAtShanghai", clip.createdAtShanghai)
    put("createdAtEpochMs", clip.createdAtEpochMs)
    put("possiblySensitive", clip.possiblySensitive)
    put("mediaType", clip.mediaType)
    put("durationMs", clip.durationMs)
    put("durationLabel", clip.durationLabel)
    put("width", clip.width)
    put("height", clip.height)
    put("previewImageUrl", clip.previewImageUrl)
    put("mp4Url", clip.mp4Url)
    put("bitRate", clip.bitRate)
    put("variants", buildJsonArray { clip.variants.forEach { add(variantJson(it)) } })
    put("sortIndex", clip.sortIndex)
}

internal fun sourceDocumentJson(document: SourceDocument): JsonObject = buildJsonObject {
    put("rawText", document.rawText)
    put("posts", buildJsonArray { document.posts.forEach { add(postJson(it)) } })
    put("displayTitle", document.displayTitle)
    put("catalogName", document.catalogName)
    put("storedPlatform", document.storedPlatform)
    put("storedAccounts", document.storedAccounts)
}

internal fun rawVideoJson(video: XRawVideo): JsonObject = buildJsonObject {
    put("mediaType", video.mediaType)
    put("mediaKey", video.mediaKey)
    put("durationMs", video.durationMs)
    put("width", video.width)
    put("height", video.height)
    put("preview", video.preview)
    put("sourceUserId", video.sourceUserId)
    put("variants", buildJsonArray { video.variants.forEach { add(variantJson(it)) } })
}

internal fun rawPostJson(post: XRawPost): JsonObject = buildJsonObject {
    put("id", post.id)
    put("caption", post.caption)
    put("createdAt", post.createdAt)
    put("isRetweet", post.isRetweet)
    put("isReply", post.isReply)
    put("possiblySensitive", post.possiblySensitive)
    put("hashtags", buildJsonArray { post.hashtags.forEach { add(JsonPrimitive(it)) } })
    put("videos", buildJsonArray { post.videos.forEach { add(rawVideoJson(it)) } })
    put("linkStatusIds", buildJsonArray { post.linkStatusIds.forEach { add(JsonPrimitive(it)) } })
}


internal fun nullableStr(el: JsonElement?): String? {
    if (el == null || el is JsonNull) return null
    return (el as? JsonPrimitive)?.contentOrNull
}

internal fun nullableInt(el: JsonElement?): Int? {
    if (el == null || el is JsonNull) return null
    return (el as? JsonPrimitive)?.intOrNull
}

internal fun toCmsCategory(el: JsonElement): CmsCategory {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return CmsCategory(obj["typeId"].str(), obj["typeName"].str())
}

internal fun toCmsItem(el: JsonElement): CmsItem {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return CmsItem(
        vodId = obj["vodId"].str(),
        name = obj["name"].str(),
        pic = obj["pic"].str(),
        blurb = obj["blurb"].str(),
        typeName = obj["typeName"].str(),
        year = obj["year"].str(),
        area = obj["area"].str(),
        remarks = obj["remarks"].str(),
        playFrom = obj["playFrom"].str(),
        playUrl = obj["playUrl"].str(),
        stream = obj["stream"].str(),
        pics = arrayField(obj, "pics").map { it.str() },
        score = obj["score"].str(),
        hits = obj["hits"].str(),
        tag = obj["tag"].str(),
        marks = arrayField(obj, "marks").map { it.str() },
        slug = obj["slug"].str(),
        duration = obj["duration"].str(),
        kind = obj["kind"].str(),
        seriesId = obj["seriesId"].str(),
        season = obj["season"].num(),
    )
}

internal fun toCmsEpisode(el: JsonElement): CmsEpisode {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return CmsEpisode(
        title = obj["title"].str(),
        url = obj["url"].str(),
        token = obj["token"].str(),
    )
}

internal fun toCmsLine(el: JsonElement): CmsLine {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return CmsLine(
        name = obj["name"].str(),
        episodes = arrayField(obj, "episodes").map(::toCmsEpisode),
    )
}

internal fun toCmsPage(el: JsonElement): CmsPage {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return CmsPage(
        items = arrayField(obj, "items").map(::toCmsItem),
        page = obj["page"].num(),
        pageCount = obj["pageCount"].num(),
        total = obj["total"].num(),
    )
}

internal fun toCmsDetail(el: JsonElement): CmsDetail {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    val countsObj = objectField(obj, "counts")
    return CmsDetail(
        item = toCmsItem(obj["item"] ?: JsonNull),
        lines = arrayField(obj, "lines").map(::toCmsLine),
        lineIndex = obj["lineIndex"].num(),
        tags = arrayField(obj, "tags").map { it.str() },
        related = arrayField(obj, "related").map(::toCmsItem),
        bodyImages = arrayField(obj, "bodyImages").map { it.str() },
        counts = CmsCounts(
            like = countsObj["like"].longNum(),
            collect = countsObj["collect"].longNum(),
            comment = countsObj["comment"].longNum(),
        ),
        finished = obj["finished"].num(),
        totalEpisodes = obj["totalEpisodes"].num(),
        seriesId = obj["seriesId"].str(),
        season = obj["season"].num(),
        seasons = arrayField(obj, "seasons").map(::toCmsItem),
    )
}

internal fun toCmsTagChip(el: JsonElement): CmsTagChip {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return CmsTagChip(obj["name"].str(), nullableStr(obj["heat"]))
}

internal fun toCmsTagGroup(el: JsonElement): CmsTagGroup {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return CmsTagGroup(
        title = obj["title"].str(),
        tags = arrayField(obj, "tags").map(::toCmsTagChip),
    )
}

internal fun toCmsTagDirectory(el: JsonElement): CmsTagDirectory {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return CmsTagDirectory(
        groups = arrayField(obj, "groups").map(::toCmsTagGroup),
        total = nullableInt(obj["total"]),
        groupCount = nullableInt(obj["groupCount"]),
        missing = obj["missing"].flag(),
    )
}

internal fun toCmsAuthor(el: JsonElement): CmsAuthor {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return CmsAuthor(
        id = obj["id"].str(),
        name = obj["name"].str(),
        fans = nullableStr(obj["fans"]),
        group = nullableStr(obj["group"]),
        username = obj["username"].str(),
        avatar = obj["avatar"].str(),
        works = nullableStr(obj["works"]),
        bio = obj["bio"].str(),
    )
}

internal fun toCmsAuthorDirectory(el: JsonElement): CmsAuthorDirectory {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return CmsAuthorDirectory(
        people = arrayField(obj, "people").map(::toCmsAuthor),
        total = nullableInt(obj["total"]),
        missing = obj["missing"].flag(),
        pages = obj["pages"].num().coerceAtLeast(1),
    )
}

internal fun cmsTagDirectoryJson(directory: CmsTagDirectory): JsonObject = buildJsonObject {
    put("total", directory.total)
    put("groupCount", directory.groupCount)
    put("missing", directory.missing)
    put("groups", buildJsonArray {
        directory.groups.forEach { group ->
            add(buildJsonObject {
                put("title", group.title)
                put("tags", buildJsonArray {
                    group.tags.forEach { chip ->
                        add(buildJsonObject {
                            put("name", chip.name)
                            if (chip.heat != null) put("heat", chip.heat) else put("heat", JsonNull)
                        })
                    }
                })
            })
        }
    })
}

internal fun cmsAuthorDirectoryJson(directory: CmsAuthorDirectory): JsonObject = buildJsonObject {
    put("total", directory.total)
    put("missing", directory.missing)
    put("pages", directory.pages)
    put("people", buildJsonArray {
        directory.people.forEach { person ->
            add(buildJsonObject {
                put("id", person.id)
                put("name", person.name)
                if (person.fans != null) put("fans", person.fans) else put("fans", JsonNull)
                if (person.group != null) put("group", person.group) else put("group", JsonNull)
                put("username", person.username)
                put("avatar", person.avatar)
                if (person.works != null) put("works", person.works) else put("works", JsonNull)
                put("bio", person.bio)
            })
        }
    })
}


internal fun toPostBody(el: JsonElement): PostBody {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return PostBody(
        text = obj["text"].str(),
        images = arrayField(obj, "images").map { it.str() },
    )
}

internal fun toPluginHotSearch(el: JsonElement): PluginHotSearch {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return PluginHotSearch(
        videoId = obj["videoId"].str(),
        title = obj["title"].str(),
        plays = obj["plays"].str(),
    )
}

internal fun toCmsComment(el: JsonElement): CmsComment {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return CmsComment(
        id = obj["id"].str(),
        nickname = obj["nickname"].str(),
        avatar = obj["avatar"].str(),
        text = obj["text"].str(),
        time = obj["time"].str(),
        likeCount = obj["likeCount"].longNum(),
        pinned = obj["pinned"].flag(),
    )
}

internal fun toCmsCommentPage(el: JsonElement): CmsCommentPage {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    return CmsCommentPage(
        ep = obj["ep"].num(),
        items = arrayField(obj, "items").map(::toCmsComment),
        page = obj["page"].num(),
        pages = obj["pages"].num(),
        total = obj["total"].num(),
    )
}

internal fun cmsEpisodeJson(episode: CmsEpisode): JsonObject = buildJsonObject {
    put("title", episode.title)
    put("url", episode.url)
    put("token", episode.token)
}

internal fun cmsLineJson(line: CmsLine): JsonObject = buildJsonObject {
    put("name", line.name)
    put("episodes", buildJsonArray { line.episodes.forEach { add(cmsEpisodeJson(it)) } })
}

internal fun cmsItemJson(item: CmsItem): JsonObject = buildJsonObject {
    put("vodId", item.vodId)
    put("name", item.name)
    put("pic", item.pic)
    put("blurb", item.blurb)
    put("typeName", item.typeName)
    put("year", item.year)
    put("area", item.area)
    put("remarks", item.remarks)
    put("playFrom", item.playFrom)
    put("playUrl", item.playUrl)
    put("stream", item.stream)
    put("pics", buildJsonArray { item.pics.forEach { add(JsonPrimitive(it)) } })
    put("score", item.score)
    put("hits", item.hits)
    put("tag", item.tag)
    put("marks", buildJsonArray { item.marks.forEach { add(JsonPrimitive(it)) } })
    put("slug", item.slug)
    put("duration", item.duration)
    put("kind", item.kind)
    put("seriesId", item.seriesId)
    put("season", item.season)
}

internal fun cmsPageJson(page: CmsPage): JsonObject = buildJsonObject {
    put("items", buildJsonArray { page.items.forEach { add(cmsItemJson(it)) } })
    put("page", page.page)
    put("pageCount", page.pageCount)
    put("total", page.total)
}

internal fun cmsDetailJson(detail: CmsDetail): JsonObject = buildJsonObject {
    put("item", cmsItemJson(detail.item))
    put("lines", buildJsonArray { detail.lines.forEach { add(cmsLineJson(it)) } })
    put("lineIndex", detail.lineIndex)
    put("tags", buildJsonArray { detail.tags.forEach { add(JsonPrimitive(it)) } })
    put("related", buildJsonArray { detail.related.forEach { add(cmsItemJson(it)) } })
    put("bodyImages", buildJsonArray { detail.bodyImages.forEach { add(JsonPrimitive(it)) } })
    put("counts", buildJsonObject {
        put("like", detail.counts.like)
        put("collect", detail.counts.collect)
        put("comment", detail.counts.comment)
    })
    put("finished", detail.finished)
    put("totalEpisodes", detail.totalEpisodes)
    put("seriesId", detail.seriesId)
    put("season", detail.season)
    put("seasons", buildJsonArray { detail.seasons.forEach { add(cmsItemJson(it)) } })
}


internal fun toCmsPlayDecrypt(el: JsonElement?): CmsPlayDecrypt? {
    val obj = el?.asObject() ?: return null
    val key = arrayField(obj, "key").map { it.num().toByte() }.toByteArray()
    val kid = if (obj["kid"] == null || obj["kid"] is JsonNull) {
        null
    } else {
        arrayField(obj, "kid").map { it.num().toByte() }.toByteArray()
    }
    return CmsPlayDecrypt(
        kind = obj["kind"].str(),
        key = key,
        kid = kid,
    )
}

internal fun toPluginPlayResult(el: JsonElement): PluginPlayResult {
    val obj = el.asObject() ?: JsonObject(emptyMap())
    val headers = linkedMapOf<String, String>()
    arrayField(obj, "headers").forEach { entry ->
        val row = entry.asObject() ?: return@forEach
        headers[row["name"].str()] = row["value"].str()
    }
    val qualities = arrayField(obj, "qualities").map { entry ->
        val row = entry.asObject() ?: JsonObject(emptyMap())
        PluginPlayQuality(
            id = row["id"].str(),
            label = row["label"].str(),
            url = row["url"].str(),
            isDefault = row["isDefault"].flag(),
            isAuto = row["isAuto"].flag(),
        )
    }
    return PluginPlayResult(
        url = obj["url"].str(),
        headers = headers,
        decrypt = toCmsPlayDecrypt(obj["decrypt"]),
        qualities = qualities,
        hevcUrl = obj["hevcUrl"].str(),
    )
}
