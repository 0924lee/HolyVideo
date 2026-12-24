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
import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.data.ClipEntity
import com.holyvideo.app.cms.CmsAuthor
import com.holyvideo.app.cms.CmsAuthorDirectory
import com.holyvideo.app.cms.CmsCardSeed
import com.holyvideo.app.cms.CmsWrite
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
import com.holyvideo.app.pikpak.PikPakNode
import com.holyvideo.app.pikpak.PikPakQuality
import com.holyvideo.app.pikpak.PikPakVariantDraft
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
import com.holyvideo.app.telegram.TelegramVideoMessage
import com.holyvideo.app.xcollect.XCatalogDraft
import com.holyvideo.app.xcollect.LoginChoice
import com.holyvideo.app.xcollect.ParsedLogin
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

internal fun toSourceVariant(el: JsonElement): SourceVariant {
    val obj = expectJsonObject(el, "sourceVariant")
    return SourceVariant(
        url = objString(obj, "url", "sourceVariant"),
        width = objInt(obj, "width", "sourceVariant"),
        height = objInt(obj, "height", "sourceVariant"),
        bitRate = objInt(obj, "bitRate", "sourceVariant"),
        contentType = objString(obj, "contentType", "sourceVariant"),
        label = objString(obj, "label", "sourceVariant"),
    )
}

internal fun toSourceVariantOrNull(el: JsonElement): SourceVariant? =
    if (el is JsonNull) null else toSourceVariant(el)

internal fun toVideoAsset(el: JsonElement): VideoAsset {
    val obj = expectJsonObject(el, "videoAsset")
    return VideoAsset(
        mediaKey = objString(obj, "mediaKey", "videoAsset"),
        mediaType = objString(obj, "mediaType", "videoAsset"),
        durationMs = objLong(obj, "durationMs", "videoAsset"),
        durationLabel = objString(obj, "durationLabel", "videoAsset"),
        width = objInt(obj, "width", "videoAsset"),
        height = objInt(obj, "height", "videoAsset"),
        previewImageUrl = objString(obj, "previewImageUrl", "videoAsset"),
        mp4Url = objString(obj, "mp4Url", "videoAsset"),
        bitRate = objInt(obj, "bitRate", "videoAsset"),
        account = objString(obj, "account", "videoAsset"),
        postUrl = objString(obj, "postUrl", "videoAsset"),
        caption = objString(obj, "caption", "videoAsset"),
        createdAtShanghai = objString(obj, "createdAtShanghai", "videoAsset"),
        possiblySensitive = objBool(obj, "possiblySensitive", "videoAsset"),
        variants = expectJsonArray(requiredField(obj, "variants", "videoAsset"), "videoAsset.variants")
            .mapIndexed { index, item -> toSourceVariant(expectJsonObject(item, "videoAsset.variants[$index]")) },
    )
}

internal fun toPostRecord(el: JsonElement): PostRecord {
    val obj = expectJsonObject(el, "postRecord")
    return PostRecord(
        account = objString(obj, "account", "postRecord"),
        postId = objString(obj, "postId", "postRecord"),
        postUrl = objString(obj, "postUrl", "postRecord"),
        caption = objString(obj, "caption", "postRecord"),
        createdAtShanghai = objString(obj, "createdAtShanghai", "postRecord"),
        durationLabel = objString(obj, "durationLabel", "postRecord"),
        possiblySensitive = objBool(obj, "possiblySensitive", "postRecord"),
        videos = expectJsonArray(requiredField(obj, "videos", "postRecord"), "postRecord.videos")
            .mapIndexed { index, item -> toVideoAsset(expectJsonObject(item, "postRecord.videos[$index]")) },
    )
}

internal fun toParsedFile(el: JsonElement): ParsedFile {
    val obj = expectJsonObject(el, "parsedFile")
    return ParsedFile(
        suggestedName = objString(obj, "suggestedName", "parsedFile"),
        format = objString(obj, "format", "parsedFile"),
        posts = expectJsonArray(requiredField(obj, "posts", "parsedFile"), "parsedFile.posts")
            .mapIndexed { index, item -> toPostRecord(expectJsonObject(item, "parsedFile.posts[$index]")) },
        warnings = objStringList(obj, "warnings", "parsedFile"),
    )
}

internal fun toFeedClip(el: JsonElement): FeedClip {
    val obj = expectJsonObject(el, "feedClip")
    return FeedClip(
        itemKey = objString(obj, "itemKey", "feedClip"),
        postId = objString(obj, "postId", "feedClip"),
        mediaKey = objString(obj, "mediaKey", "feedClip"),
        account = objString(obj, "account", "feedClip"),
        postUrl = objString(obj, "postUrl", "feedClip"),
        caption = objString(obj, "caption", "feedClip"),
        createdAtShanghai = objString(obj, "createdAtShanghai", "feedClip"),
        createdAtEpochMs = objLong(obj, "createdAtEpochMs", "feedClip"),
        possiblySensitive = objBool(obj, "possiblySensitive", "feedClip"),
        mediaType = objString(obj, "mediaType", "feedClip"),
        durationMs = objLong(obj, "durationMs", "feedClip"),
        durationLabel = objString(obj, "durationLabel", "feedClip"),
        width = objInt(obj, "width", "feedClip"),
        height = objInt(obj, "height", "feedClip"),
        previewImageUrl = objString(obj, "previewImageUrl", "feedClip"),
        mp4Url = objString(obj, "mp4Url", "feedClip"),
        bitRate = objInt(obj, "bitRate", "feedClip"),
        variants = expectJsonArray(requiredField(obj, "variants", "feedClip"), "feedClip.variants")
            .mapIndexed { index, item -> toSourceVariant(expectJsonObject(item, "feedClip.variants[$index]")) },
        sortIndex = objInt(obj, "sortIndex", "feedClip"),
    )
}

internal fun toClipBuild(el: JsonElement): ClipBuild {
    val obj = expectJsonObject(el, "clipBuild")
    return ClipBuild(
        clips = expectJsonArray(requiredField(obj, "clips", "clipBuild"), "clipBuild.clips")
            .mapIndexed { index, item -> toFeedClip(expectJsonObject(item, "clipBuild.clips[$index]")) },
        duplicatesSkipped = objInt(obj, "duplicatesSkipped", "clipBuild"),
    )
}

internal fun toJoinerIndex(el: JsonElement): Map<String, List<VideoAsset>> {
    val entries = expectJsonArray(el, "joinerIndex")
    val out = linkedMapOf<String, List<VideoAsset>>()
    entries.forEachIndexed { index, entry ->
        val row = expectJsonObject(entry, "joinerIndex[$index]")
        val what = "joinerIndex[$index]"
        val postId = objString(row, "postId", what)
        val assets = expectJsonArray(requiredField(row, "assets", what), "$what.assets")
            .mapIndexed { assetIndex, asset ->
                toVideoAsset(expectJsonObject(asset, "$what.assets[$assetIndex]"))
            }
        out[postId] = assets
    }
    return out
}

internal fun toResolvedSource(el: JsonElement): ResolvedSource {
    val obj = expectJsonObject(el, "resolvedSource")
    val kindText = objString(obj, "kind", "resolvedSource")
    val kind = runCatching { SourceKind.valueOf(kindText) }.getOrElse {
        invalidShape("resolvedSource.kind=$kindText")
    }
    objString(obj, "platform", "resolvedSource")
    return ResolvedSource(
        kind = kind,
        handles = objStringList(obj, "handles", "resolvedSource"),
        message = objString(obj, "message", "resolvedSource"),
    )
}

internal fun toSubscriptionDraft(el: JsonElement): SubscriptionDraft {
    val obj = expectJsonObject(el, "subscriptionDraft")
    val items = expectJsonArray(requiredField(obj, "items", "subscriptionDraft"), "subscriptionDraft.items")
        .mapIndexed { index, item -> toSubscriptionSite(item) }
    return SubscriptionDraft(
        items = items,
        httpSkipped = objInt(obj, "httpSkipped", "subscriptionDraft"),
        deduped = objInt(obj, "deduped", "subscriptionDraft"),
        rejected = objInt(obj, "rejected", "subscriptionDraft"),
        overLimit = objInt(obj, "overLimit", "subscriptionDraft"),
        listedApis = objStringList(obj, "listedApis", "subscriptionDraft").toCollection(linkedSetOf()),
        sources = objStringList(obj, "sources", "subscriptionDraft"),
    )
}

internal fun toPluginSort(el: JsonElement): PluginSort {
    val obj = expectJsonObject(el, "pluginSort")
    return PluginSort(
        key = objString(obj, "key", "pluginSort"),
        name = objString(obj, "name", "pluginSort"),
        default = objBool(obj, "default", "pluginSort"),
    )
}

internal fun toPluginChip(el: JsonElement): PluginChip {
    val obj = expectJsonObject(el, "pluginChip")
    return PluginChip(
        id = objString(obj, "id", "pluginChip"),
        label = objString(obj, "label", "pluginChip"),
        sorts = expectJsonArray(requiredField(obj, "sorts", "pluginChip"), "pluginChip.sorts")
            .mapIndexed { index, item -> toPluginSort(expectJsonObject(item, "pluginChip.sorts[$index]")) },
    )
}

internal fun toPluginChannel(el: JsonElement): PluginChannel {
    val obj = expectJsonObject(el, "pluginChannel")
    return PluginChannel(
        id = objString(obj, "id", "pluginChannel"),
        label = objString(obj, "label", "pluginChannel"),
        sorts = expectJsonArray(requiredField(obj, "sorts", "pluginChannel"), "pluginChannel.sorts")
            .mapIndexed { index, item -> toPluginSort(expectJsonObject(item, "pluginChannel.sorts[$index]")) },
        kind = objString(obj, "kind", "pluginChannel"),
        route = objString(obj, "route", "pluginChannel"),
    )
}

private fun toPluginCapabilities(el: JsonElement): PluginCapabilities {
    val obj = expectJsonObject(el, "capabilities")
    return PluginCapabilities(
        home = objBool(obj, "home", "capabilities"),
        search = objBool(obj, "search", "capabilities"),
        categories = objBool(obj, "categories", "capabilities"),
        tags = objBool(obj, "tags", "capabilities"),
        episodes = objBool(obj, "episodes", "capabilities"),
        related = objBool(obj, "related", "capabilities"),
        hls = objBool(obj, "hls", "capabilities"),
        mp4 = objBool(obj, "mp4", "capabilities"),
        lines = objBool(obj, "lines", "capabilities"),
        topics = objBool(obj, "topics", "capabilities"),
        authors = objBool(obj, "authors", "capabilities"),
        rankings = objBool(obj, "rankings", "capabilities"),
        posts = objBool(obj, "posts", "capabilities"),
        topicsDeclared = objBool(obj, "topicsDeclared", "capabilities"),
        comments = objBool(obj, "comments", "capabilities"),
        account = objBool(obj, "account", "capabilities"),
    )
}

private fun toPluginAccountField(el: JsonElement): PluginAccountField {
    val obj = expectJsonObject(el, "accountField")
    return PluginAccountField(
        name = objString(obj, "name", "accountField"),
        type = objString(obj, "type", "accountField"),
        label = objString(obj, "label", "accountField"),
        placeholder = objString(obj, "placeholder", "accountField"),
        required = objBool(obj, "required", "accountField"),
        minLength = objInt(obj, "minLength", "accountField"),
        maxLength = objInt(obj, "maxLength", "accountField"),
    )
}

private fun toPluginAccountLogin(el: JsonElement): PluginAccountLogin {
    val obj = expectJsonObject(el, "accountLogin")
    return PluginAccountLogin(
        enabled = objBool(obj, "enabled", "accountLogin"),
        fields = expectJsonArray(requiredField(obj, "fields", "accountLogin"), "accountLogin.fields")
            .mapIndexed { index, item -> toPluginAccountField(expectJsonObject(item, "accountLogin.fields[$index]")) },
        submitLabel = objString(obj, "submitLabel", "accountLogin"),
    )
}

internal fun toPluginDocument(el: JsonElement): PluginDocument {
    val obj = expectJsonObject(el, "pluginDocument")
    val what = "pluginDocument"
    val cover = objOptObject(obj, "cover", what)?.let { row ->
        CoverCipherSpec(
            algorithm = objString(row, "algorithm", "cover"),
            key = objString(row, "key", "cover"),
            iv = objString(row, "iv", "cover"),
        )
    }
    val accountLogin = objOptObject(obj, "accountLogin", what)?.let(::toPluginAccountLogin)
    return PluginDocument(
        rawJson = objString(obj, "rawJson", what),
        id = objString(obj, "id", what),
        name = objString(obj, "name", what),
        version = objString(obj, "version", what),
        apiVersion = objString(obj, "apiVersion", what),
        code = objString(obj, "code", what),
        updateUrls = objStringList(obj, "updateUrls", what),
        origins = objStringList(obj, "origins", what),
        mediaOrigins = objStringList(obj, "mediaOrigins", what),
        publishOrigins = objStringList(obj, "publishOrigins", what),
        capabilities = toPluginCapabilities(requiredField(obj, "capabilities", what)),
        shortcuts = expectJsonArray(requiredField(obj, "shortcuts", what), "$what.shortcuts")
            .mapIndexed { index, item -> toPluginChip(expectJsonObject(item, "$what.shortcuts[$index]")) },
        channels = expectJsonArray(requiredField(obj, "channels", what), "$what.channels")
            .mapIndexed { index, item -> toPluginChannel(expectJsonObject(item, "$what.channels[$index]")) },
        cover = cover,
        poster = objString(obj, "poster", what),
        description = objString(obj, "description", what),
        author = objString(obj, "author", what),
        signaturePresent = objBool(obj, "signaturePresent", what),
        accountLogin = accountLogin,
        catalogSorts = expectJsonArray(requiredField(obj, "catalogSorts", what), "$what.catalogSorts")
            .mapIndexed { index, item -> toPluginSort(expectJsonObject(item, "$what.catalogSorts[$index]")) },
    )
}

internal fun toPluginBundle(el: JsonElement): Pair<List<PluginDocument>, List<String>> {
    val obj = expectJsonObject(el, "pluginBundle")
    val documents = expectJsonArray(requiredField(obj, "documents", "pluginBundle"), "pluginBundle.documents")
        .mapIndexed { index, item ->
            toPluginDocument(expectJsonObject(item, "pluginBundle.documents[$index]"))
        }
    return documents to objStringList(obj, "skipped", "pluginBundle")
}

internal fun toImportDecision(el: JsonElement): ImportDecision {
    val obj = expectJsonObject(el, "importDecision")
    val what = "importDecision"
    return when (val kind = objString(obj, "kind", what)) {
        "Plugin" -> ImportDecision.Plugin(
            toPluginDocument(expectJsonObject(requiredField(obj, "document", what), "$what.document")),
        )
        "Plugins" -> ImportDecision.Plugins(
            documents = expectJsonArray(requiredField(obj, "documents", what), "$what.documents")
                .mapIndexed { index, item -> toPluginDocument(expectJsonObject(item, "$what.documents[$index]")) },
            skipped = objStringList(obj, "skipped", what),
        )
        "Fetch" -> ImportDecision.Fetch(objString(obj, "url", what))
        "MacCms" -> ImportDecision.MacCms(objString(obj, "json", what))
        "Playlist" -> ImportDecision.Playlist(objString(obj, "text", what))
        "Failed" -> ImportDecision.Failed(objString(obj, "message", what))
        "Plain" -> ImportDecision.Plain(objString(obj, "text", what))
        else -> invalidShape("importDecision.kind=$kind")
    }
}

internal fun toXUserProfile(el: JsonElement): XUserProfile {
    val obj = expectJsonObject(el, "xUserProfile")
    return XUserProfile(
        id = objString(obj, "id", "xUserProfile"),
        screenName = objString(obj, "screenName", "xUserProfile"),
        protectedAccount = objBool(obj, "protectedAccount", "xUserProfile"),
    )
}

internal fun toXUserProfileOrNull(el: JsonElement): XUserProfile? =
    if (el is JsonNull) null else toXUserProfile(el)

internal fun toXRawVideo(el: JsonElement): XRawVideo {
    val obj = expectJsonObject(el, "xRawVideo")
    return XRawVideo(
        mediaType = objString(obj, "mediaType", "xRawVideo"),
        mediaKey = objString(obj, "mediaKey", "xRawVideo"),
        durationMs = objLong(obj, "durationMs", "xRawVideo"),
        width = objInt(obj, "width", "xRawVideo"),
        height = objInt(obj, "height", "xRawVideo"),
        preview = objString(obj, "preview", "xRawVideo"),
        sourceUserId = objString(obj, "sourceUserId", "xRawVideo"),
        variants = expectJsonArray(requiredField(obj, "variants", "xRawVideo"), "xRawVideo.variants")
            .mapIndexed { index, item -> toSourceVariant(expectJsonObject(item, "xRawVideo.variants[$index]")) },
    )
}

internal fun toXRawPost(el: JsonElement): XRawPost {
    val obj = expectJsonObject(el, "xRawPost")
    return XRawPost(
        id = objString(obj, "id", "xRawPost"),
        caption = objString(obj, "caption", "xRawPost"),
        createdAt = objString(obj, "createdAt", "xRawPost"),
        isRetweet = objBool(obj, "isRetweet", "xRawPost"),
        isReply = objBool(obj, "isReply", "xRawPost"),
        possiblySensitive = objBool(obj, "possiblySensitive", "xRawPost"),
        hashtags = objStringList(obj, "hashtags", "xRawPost"),
        videos = expectJsonArray(requiredField(obj, "videos", "xRawPost"), "xRawPost.videos")
            .mapIndexed { index, item -> toXRawVideo(expectJsonObject(item, "xRawPost.videos[$index]")) },
        linkStatusIds = objStringList(obj, "linkStatusIds", "xRawPost"),
    )
}

internal fun toXTimelinePage(el: JsonElement): XTimelinePage {
    val obj = expectJsonObject(el, "xTimelinePage")
    return XTimelinePage(
        posts = expectJsonArray(requiredField(obj, "posts", "xTimelinePage"), "xTimelinePage.posts")
            .mapIndexed { index, item -> toXRawPost(expectJsonObject(item, "xTimelinePage.posts[$index]")) },
        cursor = objOptString(obj, "cursor", "xTimelinePage"),
    )
}

internal fun toXLinkedTweet(el: JsonElement): XLinkedTweet {
    val obj = expectJsonObject(el, "xLinkedTweet")
    return XLinkedTweet(
        videos = expectJsonArray(requiredField(obj, "videos", "xLinkedTweet"), "xLinkedTweet.videos")
            .mapIndexed { index, item -> toXRawVideo(expectJsonObject(item, "xLinkedTweet.videos[$index]")) },
        caption = objString(obj, "caption", "xLinkedTweet"),
        hashtags = objStringList(obj, "hashtags", "xLinkedTweet"),
    )
}

internal fun toXLinkedTweetOrNull(el: JsonElement): XLinkedTweet? =
    if (el is JsonNull) null else toXLinkedTweet(el)

internal fun toXCatalogDraft(el: JsonElement): XCatalogDraft {
    val obj = expectJsonObject(el, "xCatalogDraft")
    return XCatalogDraft(
        json = objString(obj, "json", "xCatalogDraft"),
        markdown = objString(obj, "markdown", "xCatalogDraft"),
        kept = objInt(obj, "kept", "xCatalogDraft"),
        skippedRetweets = objInt(obj, "skippedRetweets", "xCatalogDraft"),
        skippedReplies = objInt(obj, "skippedReplies", "xCatalogDraft"),
        skippedNoVideo = objInt(obj, "skippedNoVideo", "xCatalogDraft"),
        skippedForeign = objInt(obj, "skippedForeign", "xCatalogDraft"),
        skippedSafety = objInt(obj, "skippedSafety", "xCatalogDraft"),
        safetyIds = objStringList(obj, "safetyIds", "xCatalogDraft"),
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


internal fun toCmsCategory(el: JsonElement): CmsCategory {
    val obj = expectJsonObject(el, "cmsCategory")
    return CmsCategory(
        objString(obj, "typeId", "cmsCategory"),
        objString(obj, "typeName", "cmsCategory"),
    )
}

internal fun toCmsItem(el: JsonElement): CmsItem {
    val obj = expectJsonObject(el, "cmsItem")
    val what = "cmsItem"
    return CmsItem(
        vodId = objString(obj, "vodId", what),
        name = objString(obj, "name", what),
        pic = objString(obj, "pic", what),
        blurb = objString(obj, "blurb", what),
        typeName = objString(obj, "typeName", what),
        year = objString(obj, "year", what),
        area = objString(obj, "area", what),
        remarks = objString(obj, "remarks", what),
        playFrom = objString(obj, "playFrom", what),
        playUrl = objString(obj, "playUrl", what),
        stream = objString(obj, "stream", what),
        pics = objStringList(obj, "pics", what),
        score = objString(obj, "score", what),
        hits = objString(obj, "hits", what),
        tag = objString(obj, "tag", what),
        marks = objStringList(obj, "marks", what),
        slug = objString(obj, "slug", what),
        duration = objString(obj, "duration", what),
        kind = objString(obj, "kind", what),
        seriesId = objString(obj, "seriesId", what),
        season = objInt(obj, "season", what),
    )
}

internal fun toCmsEpisode(el: JsonElement): CmsEpisode {
    val obj = expectJsonObject(el, "cmsEpisode")
    return CmsEpisode(
        title = objString(obj, "title", "cmsEpisode"),
        url = objString(obj, "url", "cmsEpisode"),
        token = objString(obj, "token", "cmsEpisode"),
    )
}

internal fun toCmsLine(el: JsonElement): CmsLine {
    val obj = expectJsonObject(el, "cmsLine")
    return CmsLine(
        name = objString(obj, "name", "cmsLine"),
        episodes = expectJsonArray(requiredField(obj, "episodes", "cmsLine"), "cmsLine.episodes")
            .mapIndexed { index, item -> toCmsEpisode(expectJsonObject(item, "cmsLine.episodes[$index]")) },
    )
}

internal fun toCmsPage(el: JsonElement): CmsPage {
    val obj = expectJsonObject(el, "cmsPage")
    return CmsPage(
        items = expectJsonArray(requiredField(obj, "items", "cmsPage"), "cmsPage.items")
            .mapIndexed { index, item -> toCmsItem(expectJsonObject(item, "cmsPage.items[$index]")) },
        page = objInt(obj, "page", "cmsPage"),
        pageCount = objInt(obj, "pageCount", "cmsPage"),
        total = objInt(obj, "total", "cmsPage"),
    )
}

internal fun toCmsDetail(el: JsonElement): CmsDetail {
    val obj = expectJsonObject(el, "cmsDetail")
    val countsObj = objObject(obj, "counts", "cmsDetail")
    return CmsDetail(
        item = toCmsItem(expectJsonObject(requiredField(obj, "item", "cmsDetail"), "cmsDetail.item")),
        lines = expectJsonArray(requiredField(obj, "lines", "cmsDetail"), "cmsDetail.lines")
            .mapIndexed { index, item -> toCmsLine(expectJsonObject(item, "cmsDetail.lines[$index]")) },
        lineIndex = objInt(obj, "lineIndex", "cmsDetail"),
        tags = objStringList(obj, "tags", "cmsDetail"),
        related = expectJsonArray(requiredField(obj, "related", "cmsDetail"), "cmsDetail.related")
            .mapIndexed { index, item -> toCmsItem(expectJsonObject(item, "cmsDetail.related[$index]")) },
        bodyImages = objStringList(obj, "bodyImages", "cmsDetail"),
        counts = CmsCounts(
            like = objLong(countsObj, "like", "cmsCounts"),
            collect = objLong(countsObj, "collect", "cmsCounts"),
            comment = objLong(countsObj, "comment", "cmsCounts"),
        ),
        finished = objInt(obj, "finished", "cmsDetail"),
        totalEpisodes = objInt(obj, "totalEpisodes", "cmsDetail"),
        seriesId = objString(obj, "seriesId", "cmsDetail"),
        season = objInt(obj, "season", "cmsDetail"),
        seasons = expectJsonArray(requiredField(obj, "seasons", "cmsDetail"), "cmsDetail.seasons")
            .mapIndexed { index, item -> toCmsItem(expectJsonObject(item, "cmsDetail.seasons[$index]")) },
    )
}

internal fun toCmsTagChip(el: JsonElement): CmsTagChip {
    val obj = expectJsonObject(el, "cmsTagChip")
    return CmsTagChip(
        name = objString(obj, "name", "cmsTagChip"),
        heat = objOptString(obj, "heat", "cmsTagChip"),
    )
}

internal fun toCmsTagGroup(el: JsonElement): CmsTagGroup {
    val obj = expectJsonObject(el, "cmsTagGroup")
    return CmsTagGroup(
        title = objString(obj, "title", "cmsTagGroup"),
        tags = expectJsonArray(requiredField(obj, "tags", "cmsTagGroup"), "cmsTagGroup.tags")
            .mapIndexed { index, item -> toCmsTagChip(expectJsonObject(item, "cmsTagGroup.tags[$index]")) },
    )
}

internal fun toCmsTagDirectory(el: JsonElement): CmsTagDirectory {
    val obj = expectJsonObject(el, "cmsTagDirectory")
    return CmsTagDirectory(
        groups = expectJsonArray(requiredField(obj, "groups", "cmsTagDirectory"), "cmsTagDirectory.groups")
            .mapIndexed { index, item -> toCmsTagGroup(expectJsonObject(item, "cmsTagDirectory.groups[$index]")) },
        total = objOptInt(obj, "total", "cmsTagDirectory"),
        groupCount = objOptInt(obj, "groupCount", "cmsTagDirectory"),
        missing = objBool(obj, "missing", "cmsTagDirectory"),
    )
}

internal fun toCmsTagDirectoryOrNull(el: JsonElement): CmsTagDirectory? =
    if (el is JsonNull) null else toCmsTagDirectory(el)

internal fun toCmsAuthor(el: JsonElement): CmsAuthor {
    val obj = expectJsonObject(el, "cmsAuthor")
    val what = "cmsAuthor"
    return CmsAuthor(
        id = objString(obj, "id", what),
        name = objString(obj, "name", what),
        fans = objOptString(obj, "fans", what),
        group = objOptString(obj, "group", what),
        username = objString(obj, "username", what),
        avatar = objString(obj, "avatar", what),
        works = objOptString(obj, "works", what),
        bio = objString(obj, "bio", what),
    )
}

internal fun toCmsAuthorDirectory(el: JsonElement): CmsAuthorDirectory {
    val obj = expectJsonObject(el, "cmsAuthorDirectory")
    return CmsAuthorDirectory(
        people = expectJsonArray(requiredField(obj, "people", "cmsAuthorDirectory"), "cmsAuthorDirectory.people")
            .mapIndexed { index, item -> toCmsAuthor(expectJsonObject(item, "cmsAuthorDirectory.people[$index]")) },
        total = objOptInt(obj, "total", "cmsAuthorDirectory"),
        missing = objBool(obj, "missing", "cmsAuthorDirectory"),
        pages = objInt(obj, "pages", "cmsAuthorDirectory").coerceAtLeast(1),
    )
}

internal fun toCmsAuthorDirectoryOrNull(el: JsonElement): CmsAuthorDirectory? =
    if (el is JsonNull) null else toCmsAuthorDirectory(el)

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
    val obj = expectJsonObject(el, "postBody")
    return PostBody(
        text = objString(obj, "text", "postBody"),
        images = objStringList(obj, "images", "postBody"),
    )
}

internal fun toPluginHotSearch(el: JsonElement): PluginHotSearch {
    val obj = expectJsonObject(el, "pluginHotSearch")
    return PluginHotSearch(
        videoId = objString(obj, "videoId", "pluginHotSearch"),
        title = objString(obj, "title", "pluginHotSearch"),
        plays = objString(obj, "plays", "pluginHotSearch"),
    )
}

internal fun toCmsComment(el: JsonElement): CmsComment {
    val obj = expectJsonObject(el, "cmsComment")
    val what = "cmsComment"
    return CmsComment(
        id = objString(obj, "id", what),
        nickname = objString(obj, "nickname", what),
        avatar = objString(obj, "avatar", what),
        text = objString(obj, "text", what),
        time = objString(obj, "time", what),
        likeCount = objLong(obj, "likeCount", what),
        pinned = objBool(obj, "pinned", what),
    )
}

internal fun toCmsCommentPage(el: JsonElement): CmsCommentPage {
    val obj = expectJsonObject(el, "cmsCommentPage")
    return CmsCommentPage(
        ep = objInt(obj, "ep", "cmsCommentPage"),
        items = expectJsonArray(requiredField(obj, "items", "cmsCommentPage"), "cmsCommentPage.items")
            .mapIndexed { index, item -> toCmsComment(expectJsonObject(item, "cmsCommentPage.items[$index]")) },
        page = objInt(obj, "page", "cmsCommentPage"),
        pages = objInt(obj, "pages", "cmsCommentPage"),
        total = objInt(obj, "total", "cmsCommentPage"),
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


internal fun toCmsPlayDecryptOrNull(el: JsonElement): CmsPlayDecrypt? {
    if (el is JsonNull) return null
    val obj = expectJsonObject(el, "cmsPlayDecrypt")
    val key = expectByteList(requiredField(obj, "key", "cmsPlayDecrypt"), "cmsPlayDecrypt.key")
    val kidRaw = requiredField(obj, "kid", "cmsPlayDecrypt")
    val kid = if (kidRaw is JsonNull) null else expectByteList(kidRaw, "cmsPlayDecrypt.kid")
    return CmsPlayDecrypt(
        kind = objString(obj, "kind", "cmsPlayDecrypt"),
        key = key,
        kid = kid,
    )
}

internal fun toPluginPlayResult(el: JsonElement): PluginPlayResult {
    val obj = expectJsonObject(el, "pluginPlayResult")
    val what = "pluginPlayResult"
    val headers = linkedMapOf<String, String>()
    expectJsonArray(requiredField(obj, "headers", what), "$what.headers")
        .forEachIndexed { index, entry ->
            val row = expectJsonObject(entry, "$what.headers[$index]")
            headers[objString(row, "name", "$what.headers[$index]")] =
                objString(row, "value", "$what.headers[$index]")
        }
    val qualities = expectJsonArray(requiredField(obj, "qualities", what), "$what.qualities")
        .mapIndexed { index, entry ->
            val row = expectJsonObject(entry, "$what.qualities[$index]")
            val rowWhat = "$what.qualities[$index]"
            PluginPlayQuality(
                id = objString(row, "id", rowWhat),
                label = objString(row, "label", rowWhat),
                url = objString(row, "url", rowWhat),
                isDefault = objBool(row, "isDefault", rowWhat),
                isAuto = objBool(row, "isAuto", rowWhat),
            )
        }
    return PluginPlayResult(
        url = objString(obj, "url", what),
        headers = headers,
        decrypt = toCmsPlayDecryptOrNull(requiredField(obj, "decrypt", what)),
        qualities = qualities,
        hevcUrl = objString(obj, "hevcUrl", what),
    )
}

internal data class NativeInlineEntry(val url: String, val body: String, val contentType: String)

internal data class NativeInlineRegistration(val url: String, val entries: List<NativeInlineEntry>)

internal data class NativePlayOutput(
    val result: PluginPlayResult,
    val entries: List<NativeInlineEntry>,
)

private fun toNativeInlineEntry(el: JsonElement, what: String): NativeInlineEntry {
    val obj = expectJsonObject(el, what)
    val url = objString(obj, "url", what)
    if (url.isBlank()) invalidShape("$what.url 为空")
    return NativeInlineEntry(
        url = url,
        body = objString(obj, "body", what),
        contentType = objString(obj, "contentType", what),
    )
}

private fun toNativeInlineEntries(el: JsonElement, what: String): List<NativeInlineEntry> =
    expectJsonArray(el, what).mapIndexed { index, item ->
        toNativeInlineEntry(item, "$what[$index]")
    }

internal fun toNativeInlineRegistration(el: JsonElement): NativeInlineRegistration {
    val obj = expectJsonObject(el, "inlineRegistration")
    val url = objString(obj, "url", "inlineRegistration")
    if (url.isBlank()) invalidShape("inlineRegistration.url 为空")
    return NativeInlineRegistration(
        url = url,
        entries = toNativeInlineEntries(
            requiredField(obj, "entries", "inlineRegistration"),
            "inlineRegistration.entries",
        ),
    )
}

internal fun toNativePlayOutput(el: JsonElement): NativePlayOutput {
    val obj = expectJsonObject(el, "pluginPlayOutput")
    return NativePlayOutput(
        result = toPluginPlayResult(expectJsonObject(requiredField(obj, "result", "pluginPlayOutput"), "pluginPlayOutput.result")),
        entries = toNativeInlineEntries(
            requiredField(obj, "entries", "pluginPlayOutput"),
            "pluginPlayOutput.entries",
        ),
    )
}


internal fun toSubscriptionSite(el: JsonElement): SubscriptionSite {
    val row = expectJsonObject(el, "subscriptionSite")
    val what = "subscriptionSite"
    return SubscriptionSite(
        key = objString(row, "key", what),
        name = objString(row, "name", what),
        api = objString(row, "api", what),
        host = objString(row, "host", what),
        installed = objBool(row, "installed", what),
        cleartext = objBool(row, "cleartext", what),
    )
}

internal fun subscriptionSiteJson(site: SubscriptionSite): JsonObject = buildJsonObject {
    put("key", site.key)
    put("name", site.name)
    put("api", site.api)
    put("host", site.host)
    put("installed", site.installed)
    put("cleartext", site.cleartext)
}

internal fun toCmsCardSeed(el: JsonElement): CmsCardSeed {
    val obj = expectJsonObject(el, "cmsCardSeed")
    val what = "cmsCardSeed"
    return CmsCardSeed(
        id = objString(obj, "id", what),
        api = objString(obj, "api", what),
        name = objString(obj, "name", what),
        customName = objString(obj, "customName", what),
    )
}

internal fun cmsCardSeedJson(seed: CmsCardSeed): JsonObject = buildJsonObject {
    put("id", seed.id)
    put("api", seed.api)
    put("name", seed.name)
    put("customName", seed.customName)
}

internal fun toCmsWrite(el: JsonElement): CmsWrite {
    val obj = expectJsonObject(el, "cmsWrite")
    val what = "cmsWrite"
    val kind = objString(obj, "kind", what)
    val id = objString(obj, "id", what)
    val site = toSubscriptionSite(requiredField(obj, "site", what))
    return when (kind) {
        "Insert" -> CmsWrite.Insert(id, site)
        "Update" -> CmsWrite.Update(
            id = id,
            site = site,
            keepName = objBool(obj, "keepName", what),
            previousName = objString(obj, "previousName", what),
        )
        else -> invalidShape("cmsWrite.kind=$kind")
    }
}

internal fun catalogEntityJson(catalog: CatalogEntity): JsonObject = buildJsonObject {
    put("id", catalog.id)
    put("name", catalog.name)
    put("sourceKind", catalog.sourceKind)
    put("fileName", catalog.fileName)
    put("storedPath", catalog.storedPath)
    put("importedAt", catalog.importedAt)
    put("clipCount", catalog.clipCount)
    put("playableCount", catalog.playableCount)
    put("customName", catalog.customName)
    put("sourcePlatform", catalog.sourcePlatform)
    put("sourceAccounts", catalog.sourceAccounts)
    put("refreshedAt", catalog.refreshedAt)
    put("coverUrl", catalog.coverUrl)
    put("listOrder", catalog.listOrder)
}

internal fun clipEntityJson(clip: ClipEntity): JsonObject = buildJsonObject {
    put("catalogId", clip.catalogId)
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
    put("sortIndex", clip.sortIndex)
    put("variantsJson", clip.variantsJson)
}

private fun toSession(obj: JsonObject, what: String): com.holyvideo.app.xcollect.XSession =
    com.holyvideo.app.xcollect.XSession(
        authToken = objString(obj, "authToken", what),
        ct0 = objString(obj, "ct0", what),
    )

private fun optLongField(obj: JsonObject, key: String, what: String): Long? {
    val value = requiredField(obj, key, what)
    if (value is JsonNull) return null
    return expectLongValue(value, "$what.$key")
}

internal fun toParsedLogin(el: JsonElement): ParsedLogin {
    val obj = expectJsonObject(el, "parsedLogin")
    return ParsedLogin(
        session = toSession(obj, "parsedLogin"),
        expiresAtMillis = optLongField(obj, "expiresAtMillis", "parsedLogin"),
    )
}

internal fun toLoginChoice(el: JsonElement): LoginChoice {
    val obj = expectJsonObject(el, "loginChoice")
    return LoginChoice(
        session = toSession(obj, "loginChoice"),
        save = objBool(obj, "save", "loginChoice"),
        expiresAtMillis = optLongField(obj, "expiresAtMillis", "loginChoice"),
    )
}


internal fun telegramVideoJson(video: TelegramVideoMessage): JsonObject = buildJsonObject {
    put("chatId", video.chatId)
    put("messageId", video.messageId)
    put("dateUnix", video.dateUnix)
    put("caption", video.caption)
    put("width", video.width)
    put("height", video.height)
    put("durationSec", video.durationSec)
    put("mime", video.mime)
    put("albumId", video.albumId)
    put("protectedContent", video.protectedContent)
    put("username", video.username)
}

internal fun pikPakDraftJson(draft: PikPakVariantDraft): JsonObject = buildJsonObject {
    put("mediaId", draft.mediaId?.let(::JsonPrimitive) ?: JsonNull)
    put("label", draft.label)
    put("width", draft.width)
    put("height", draft.height)
    put("bitRate", draft.bitRate)
    put("original", draft.original)
}

internal fun pikPakNodeJson(node: PikPakNode): JsonObject = buildJsonObject {
    put("id", node.id)
    put("name", node.name)
    put("folder", node.folder)
    put("mime", node.mime)
    put("extension", node.extension)
    put("size", node.size)
    put("hash", node.hash)
    put("thumbnail", node.thumbnail)
    put("durationSec", node.durationSec)
    put("width", node.width)
    put("height", node.height)
    put("variants", buildJsonArray { node.variants.forEach { add(pikPakDraftJson(it)) } })
}

internal fun pikPakQualityJson(quality: PikPakQuality): JsonObject = buildJsonObject {
    put("mediaId", quality.mediaId?.let(::JsonPrimitive) ?: JsonNull)
    put("label", quality.label)
    put("width", quality.width)
    put("height", quality.height)
    put("bitRate", quality.bitRate)
    put("original", quality.original)
}

internal fun toPikPakQuality(el: JsonElement): PikPakQuality {
    val obj = expectJsonObject(el, "pikPakQuality")
    val what = "pikPakQuality"
    return PikPakQuality(
        mediaId = objOptString(obj, "mediaId", what),
        label = objString(obj, "label", what),
        width = objInt(obj, "width", what),
        height = objInt(obj, "height", what),
        bitRate = objInt(obj, "bitRate", what),
        original = objBool(obj, "original", what),
    )
}

internal fun toClipEntity(el: JsonElement): ClipEntity {
    val obj = expectJsonObject(el, "clipEntity")
    val what = "clipEntity"
    return ClipEntity(
        catalogId = objString(obj, "catalogId", what),
        itemKey = objString(obj, "itemKey", what),
        postId = objString(obj, "postId", what),
        mediaKey = objString(obj, "mediaKey", what),
        account = objString(obj, "account", what),
        postUrl = objString(obj, "postUrl", what),
        caption = objString(obj, "caption", what),
        createdAtShanghai = objString(obj, "createdAtShanghai", what),
        createdAtEpochMs = objLong(obj, "createdAtEpochMs", what),
        possiblySensitive = objBool(obj, "possiblySensitive", what),
        mediaType = objString(obj, "mediaType", what),
        durationMs = objLong(obj, "durationMs", what),
        durationLabel = objString(obj, "durationLabel", what),
        width = objInt(obj, "width", what),
        height = objInt(obj, "height", what),
        previewImageUrl = objString(obj, "previewImageUrl", what),
        mp4Url = objString(obj, "mp4Url", what),
        bitRate = objInt(obj, "bitRate", what),
        sortIndex = objInt(obj, "sortIndex", what),
        variantsJson = objString(obj, "variantsJson", what),
    )
}

internal fun toCatalogEntity(el: JsonElement): CatalogEntity {
    val obj = expectJsonObject(el, "catalogEntity")
    val what = "catalogEntity"
    return CatalogEntity(
        id = objString(obj, "id", what),
        name = objString(obj, "name", what),
        sourceKind = objString(obj, "sourceKind", what),
        fileName = objString(obj, "fileName", what),
        storedPath = objString(obj, "storedPath", what),
        importedAt = objLong(obj, "importedAt", what),
        clipCount = objInt(obj, "clipCount", what),
        playableCount = objInt(obj, "playableCount", what),
        customName = objString(obj, "customName", what),
        sourcePlatform = objString(obj, "sourcePlatform", what),
        sourceAccounts = objString(obj, "sourceAccounts", what),
        refreshedAt = objLong(obj, "refreshedAt", what),
        coverUrl = objString(obj, "coverUrl", what),
        listOrder = objInt(obj, "listOrder", what),
    )
}
