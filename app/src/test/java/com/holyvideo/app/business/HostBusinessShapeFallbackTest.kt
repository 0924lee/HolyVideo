package com.holyvideo.app.business

import com.holyvideo.app.catalog.BatchProgress
import com.holyvideo.app.catalog.CatalogExport
import com.holyvideo.app.catalog.CatalogJoiner
import com.holyvideo.app.catalog.CatalogParsers
import com.holyvideo.app.catalog.CatalogRefresh
import com.holyvideo.app.catalog.ListedCatalog
import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.catalog.RefreshKind
import com.holyvideo.app.catalog.SourceVariant
import com.holyvideo.app.catalog.CatalogSource
import com.holyvideo.app.catalog.PostRecord
import com.holyvideo.app.catalog.SourceDocument
import com.holyvideo.app.catalog.SourceVariants
import com.holyvideo.app.catalog.VideoAsset
import com.holyvideo.app.cms.CmsAuthorDirectory
import com.holyvideo.app.cms.CmsCardSeed
import com.holyvideo.app.cms.CmsCacheFirst
import com.holyvideo.app.cms.IdempotentRetry
import com.holyvideo.app.cms.CmsCachePolicy
import com.holyvideo.app.cms.CmsDetail
import com.holyvideo.app.cms.CmsDirectoryCache
import com.holyvideo.app.cms.CmsError
import com.holyvideo.app.cms.CmsDiskRangeCache
import com.holyvideo.app.cms.CmsHlsPreheat
import com.holyvideo.app.cms.CmsImportPlan
import com.holyvideo.app.cms.CmsItem
import com.holyvideo.app.cms.CmsMediaHeadCache
import com.holyvideo.app.cms.CmsPlayCacheKey
import com.holyvideo.app.cms.CmsPlayDecrypt
import com.holyvideo.app.cms.CmsPlayPreheat
import com.holyvideo.app.cms.CmsProxy
import com.holyvideo.app.cms.CmsSearchMerge
import com.holyvideo.app.cms.CmsSeasons
import com.holyvideo.app.cms.CmsTagDirectory
import com.holyvideo.app.cms.CmsUrls
import com.holyvideo.app.cms.cmsBrowsePlanData
import com.holyvideo.app.cms.cmsBrowsePlanLegacy
import com.holyvideo.app.cms.cmsSearchPlanData
import com.holyvideo.app.cms.cmsSearchPlanLegacy
import com.holyvideo.app.data.libraryDedupeRows
import com.holyvideo.app.data.libraryDedupeRowsLegacy
import com.holyvideo.app.data.libraryPreferredCatalogId
import com.holyvideo.app.data.libraryPreferredCatalogIdLegacy
import com.holyvideo.app.data.librarySideShelf
import com.holyvideo.app.data.librarySideShelfLegacy
import com.holyvideo.app.pikpak.PikPakCatalog
import com.holyvideo.app.pikpak.PikPakNode
import com.holyvideo.app.pikpak.PikPakQualities
import com.holyvideo.app.pikpak.PikPakVariantDraft
import com.holyvideo.app.player.HttpNeighborPrefetch
import com.holyvideo.app.player.NeighborPreloader
import com.holyvideo.app.player.NeighborStartup
import com.holyvideo.app.player.NeighborTarget
import com.holyvideo.app.cms.SubscriptionSite
import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.data.ClipEntity
import com.holyvideo.app.cms.MacCmsJson
import com.holyvideo.app.cms.SubscriptionParser
import com.holyvideo.app.plugin.ImportFormatRouter
import com.holyvideo.app.plugin.PluginInlinePlaylists
import com.holyvideo.app.plugin.PluginPackageParser
import com.holyvideo.app.plugin.PluginPages
import com.holyvideo.app.plugin.PluginPlayInfo
import com.holyvideo.app.plugin.PluginPlayResult
import com.holyvideo.app.plugin.ShareCode
import com.holyvideo.app.plugin.acceptedPlaybackUrl
import com.holyvideo.app.plugin.acceptedPlaybackUrlLegacy
import com.holyvideo.app.plugin.pluginCacheQuery
import com.holyvideo.app.plugin.pluginCacheQueryLegacy
import com.holyvideo.app.plugin.pluginCacheVod
import com.holyvideo.app.plugin.pluginCacheVodLegacy
import com.holyvideo.app.plugin.pluginJsonQuote
import com.holyvideo.app.plugin.pluginJsonQuoteLegacy
import com.holyvideo.app.plugin.pluginSplitLines
import com.holyvideo.app.plugin.pluginSplitLinesLegacy
import com.holyvideo.app.telegram.TelegramCatalog
import com.holyvideo.app.telegram.TelegramRef
import com.holyvideo.app.telegram.TelegramThumbPlan
import com.holyvideo.app.telegram.TelegramVideoMessage
import com.holyvideo.app.xcollect.XCatalogWriter
import com.holyvideo.app.xcollect.XCookiePaste
import com.holyvideo.app.xcollect.XHandles
import com.holyvideo.app.xcollect.XSafety
import com.holyvideo.app.xcollect.XSession
import com.holyvideo.app.xcollect.XTimeline
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostBusinessShapeFallbackTest {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val scopeRegex = Regex("[0-9a-f]{16}")

    @Test
    fun wrongNativeShapesFallBackToKotlinLegacy() {
        val pack = """
            {"schemaVersion":1,"manifest":{"id":"com.example.shape","name":"形状","version":"1","apiVersion":"1",
            "runtime":{"kind":"quickjs","entry":"inline"},"capabilities":{"home":true}},"code":"module.exports={}"}
        """.trimIndent()
        val bundle = """{"bundleVersion":1,"sources":[$pack]}"""
        val subscription = """{"api_site":{"one":{"name":"甲","api":"https://cdn.example/api.php"}}}"""
        val share = ShareCode.encode("""{"a":1}""")
        val shareBody = share.removePrefix(ShareCode.PREFIX)
        val validPage = """{"items":[{"id":"1","name":"甲"}],"page":2,"pagecount":3,"total":4}"""
        val validDetail = """{"id":"1","title":"甲","lines":[{"name":"线路","episodes":[{"title":"第1集","url":"https://cdn.example/a.mp4"}]}]}"""
        val validBody = """{"text":"正文","images":["/a.jpg"]}"""
        val validAuthor = """{"people":[{"id":"1","name":"甲","fans":"10","group":"G","username":"u","avatar":"a","works":"2","bio":"b"}],"total":1,"missing":false,"pages":2}"""
        val validTags = """{"groups":[{"title":"G","tags":[{"name":"a","heat":"1"}]}],"total":1,"groupCount":1,"missing":false}"""
        val validComment = """{"ep":2,"items":[{"id":"1","nickname":"甲","avatar":"a","text":"好","time":"t","likeCount":3,"pinned":true}],"page":1,"pages":2,"total":1}"""
        val validCmsPage = """{"list":[{"vod_id":"1","vod_name":"甲","vod_pic":"/a.jpg"}],"page":2,"pagecount":3,"total":4}"""
        val validCmsDetail = """{"list":[{"vod_id":"1","vod_name":"甲","vod_play_from":"m3u8","vod_play_url":"a${'$'}https://cdn.example/a.m3u8"}]}"""
        val validXUser = """{"data":{"user":{"result":{"__typename":"User","rest_id":"1","core":{"screen_name":"@Demo"},"legacy":{}}}}}"""
        val validXLinked = """{"data":{"tweetResult":{"result":{"__typename":"Tweet","rest_id":"1","legacy":{"full_text":"hi"}}}}}"""
        val validXTimeline = """{"entryId":"tweet-1","content":{"itemContent":{"tweet_results":{"result":{"__typename":"Tweet","rest_id":"1","legacy":{"full_text":"hi"}}}}}}"""
        val validPlay = """{"video_url":"https://cdn.example/a.mp4"}"""
        val wrongObject = JsonObject(mapOf("unexpected" to JsonPrimitive(true)))
        val wrongString = JsonObject(mapOf("value" to JsonPrimitive("not-a-string")))

        // ShareCode
        fallback("share.encode", wrongObject, { ShareCode.encodeLegacy("""{"a":1}""") },{ caller -> ShareCode.encode("""{"a":1}""", caller = caller) })
        fallback("share.decode", wrongString, { ShareCode.decodeLegacy(share) },{ caller -> ShareCode.decode(share, caller = caller) })
        fallback("share.decodeBody", wrongObject, { ShareCode.decodeBodyLegacy(shareBody) },{ caller -> ShareCode.decodeBody(shareBody, caller = caller) })

        // Import router
        fallback("import.route", wrongObject, { ImportFormatRouter.routeLegacy(pack) },{ caller -> ImportFormatRouter.route(pack, caller = caller) })
        fallback(
            "import.route",
            buildJsonObject {
                put("kind", "Plugin")
                put("document", JsonNull)
            },
            { ImportFormatRouter.routeLegacy(pack) },{ caller -> ImportFormatRouter.route(pack, caller = caller) })
        fallback("import.route", buildJsonObject { put("kind", "Unknown") }, { ImportFormatRouter.routeLegacy(pack) },{ caller -> ImportFormatRouter.route(pack, caller = caller) })

        // SubscriptionParser
        fallback("subscription.looksLike", wrongObject, { SubscriptionParser.looksLikeLegacy(subscription) },{ caller -> SubscriptionParser.looksLike(subscription, caller = caller) })
        fallback("subscription.parse", wrongString, { SubscriptionParser.parseLegacy(subscription) },{ caller -> SubscriptionParser.parse(subscription, caller = caller) })
        fallback(
            "subscription.merge",
            buildJsonObject {
                put("items", JsonArray(emptyList()))
                put("httpSkipped", 0)
                put("deduped", 0)
                put("rejected", 0)
                put("overLimit", 0)
                put("listedApis", JsonArray(emptyList()))
            },
            { SubscriptionParser.mergeLegacy(listOf(subscription)) },{ caller -> SubscriptionParser.merge(listOf(subscription), caller = caller) })

        // PluginPackageParser
        fallback("pluginPackage.looksLikePackage", JsonPrimitive("true"), { PluginPackageParser.looksLikePackageLegacy(pack) },{ caller -> PluginPackageParser.looksLikePackage(pack, caller = caller) })
        fallback("pluginPackage.parse", wrongObject, { PluginPackageParser.parseLegacy(pack) },{ caller -> PluginPackageParser.parse(pack, caller = caller) })
        fallback("pluginPackage.looksLikeBundle", JsonArray(emptyList()), { PluginPackageParser.looksLikeBundleLegacy(bundle) },{ caller -> PluginPackageParser.looksLikeBundle(bundle, caller = caller) })
        fallback("pluginPackage.parseBundle", wrongObject, { PluginPackageParser.parseBundleLegacy(bundle) },{ caller -> PluginPackageParser.parseBundle(bundle, caller = caller) })

        // CatalogParsers
        val md = "| 账号 | 帖子 |\n| --- | --- |\n| u | https://x.com/u/status/9 |"
        val csv = "账号,标题,原帖\nA,cap,https://x.com/A/status/5\n"
        val jsonCatalog = """{"posts":[{"id":"1","account":"a","url":"https://x.com/a/status/1"}]}"""
        fallback("catalog.parseFile", wrongObject, { CatalogParsers.parseFileLegacy("a.md", md) },{ caller -> CatalogParsers.parseFile("a.md", md, caller = caller) })
        fallback("catalog.parseJson", wrongObject, { CatalogParsers.parseJsonLegacy("a.json", jsonCatalog) },{ caller -> CatalogParsers.parseJson("a.json", jsonCatalog, caller = caller) })
        fallback("catalog.parseMarkdown", wrongObject, { CatalogParsers.parseMarkdownLegacy("a.md", md) },{ caller -> CatalogParsers.parseMarkdown("a.md", md, caller = caller) })
        fallback("catalog.parseCsv", wrongObject, { CatalogParsers.parseCsvLegacy("a.csv", csv) },{ caller -> CatalogParsers.parseCsv("a.csv", csv, caller = caller) })
        fallback("catalog.parseCsvRows", JsonObject(emptyMap()), { CatalogParsers.parseCsvRowsLegacy(csv) },{ caller -> CatalogParsers.parseCsvRows(csv, caller = caller) })
        fallback("catalog.parseCsvRows", JsonArray(listOf(JsonPrimitive("not-row"))), { CatalogParsers.parseCsvRowsLegacy(csv) },{ caller -> CatalogParsers.parseCsvRows(csv, caller = caller) })
        fallback("catalog.parseCsvRows", JsonArray(listOf(JsonArray(listOf(JsonPrimitive(1))))), { CatalogParsers.parseCsvRowsLegacy(csv) },{ caller -> CatalogParsers.parseCsvRows(csv, caller = caller) })
        fallback("catalog.suggestName", wrongObject, { CatalogParsers.suggestNameLegacy("a.json", emptyList(), "") },{ caller -> CatalogParsers.suggestName("a.json", emptyList(), "", caller = caller) })
        fallback("catalog.groupName", wrongObject, { CatalogParsers.groupNameLegacy(emptyList()) },{ caller -> CatalogParsers.groupName(emptyList(), caller = caller) })
        fallback("catalog.canonicalPostUrl", wrongObject, { CatalogParsers.canonicalPostUrlLegacy("u", "1", "") },{ caller -> CatalogParsers.canonicalPostUrl("u", "1", "", caller = caller) })
        fallback("catalog.parseStatus", JsonPrimitive("not-array"), { CatalogParsers.parseStatusLegacy("https://x.com/u/status/9") },{ caller -> CatalogParsers.parseStatus("https://x.com/u/status/9", caller = caller) })
        fallback("catalog.parseStatus", JsonArray(listOf(JsonPrimitive("u"))), { CatalogParsers.parseStatusLegacy("https://x.com/u/status/9") },{ caller -> CatalogParsers.parseStatus("https://x.com/u/status/9", caller = caller) })
        fallback("catalog.parseStatus", JsonArray(listOf(JsonPrimitive(1), JsonPrimitive("9"))), { CatalogParsers.parseStatusLegacy("https://x.com/u/status/9") },{ caller -> CatalogParsers.parseStatus("https://x.com/u/status/9", caller = caller) })

        // CatalogSource
        val doc = SourceDocument(rawText = """{"meta":{"account":"Demo"}}""")
        fallback("catalogSource.resolve", wrongObject, { CatalogSource.resolveLegacy(doc, false) },{ caller -> CatalogSource.resolve(doc, false, caller = caller) })
        fallback("catalogSource.configure", wrongObject, { CatalogSource.configureLegacy("a") },{ caller -> CatalogSource.configure("a", caller = caller) })
        fallback("catalogSource.label", wrongObject, { CatalogSource.labelLegacy("x", listOf("a")) },{ caller -> CatalogSource.label("x", listOf("a"), caller = caller) })
        fallback("catalogSource.encodeAccounts", wrongObject, { CatalogSource.encodeAccountsLegacy(listOf("a", "b")) },{ caller -> CatalogSource.encodeAccounts(listOf("a", "b"), caller = caller) })
        fallback("catalogSource.decodeAccounts", wrongObject, { CatalogSource.decodeAccountsLegacy("a,b") },{ caller -> CatalogSource.decodeAccounts("a,b", caller = caller) })

        // CatalogJoiner
        val joinPosts = listOf(PostRecord(account = "a", postId = "1", postUrl = "https://x.com/a/status/1", videos = listOf(VideoAsset(mp4Url = "https://cdn/a.mp4"))))
        fallback("catalogJoiner.build", wrongObject, { CatalogJoiner.buildLegacy(joinPosts) },{ caller -> CatalogJoiner.build(joinPosts, caller = caller) })
        fallback("catalogJoiner.indexOf", wrongObject, { CatalogJoiner.indexOfLegacy(joinPosts) },{ caller -> CatalogJoiner.indexOf(joinPosts, caller = caller) })
        val clips = CatalogJoiner.buildLegacy(joinPosts).clips
        fallback("catalogJoiner.newestFirst", wrongObject, { CatalogJoiner.newestFirstLegacy(clips) },{ caller -> CatalogJoiner.newestFirst(clips, caller = caller) })

        // SourceVariants
        val variants = SourceVariants.normalizeLegacy(listOf(com.holyvideo.app.catalog.SourceVariant("https://cdn/a.mp4")), "", 0, 0, 0)
        fallback("sourceVariants.cleanLabel", wrongObject, { SourceVariants.cleanLabelLegacy("1080p") },{ caller -> SourceVariants.cleanLabel("1080p", caller = caller) })
        fallback("sourceVariants.normalize", wrongObject, { SourceVariants.normalizeLegacy(variants, "", 0, 0, 0) },{ caller -> SourceVariants.normalize(variants, "", 0, 0, 0, caller = caller) })
        fallback("sourceVariants.encode", wrongObject, { SourceVariants.encodeLegacy(variants) },{ caller -> SourceVariants.encode(variants, caller = caller) })
        fallback("sourceVariants.decode", wrongObject, { SourceVariants.decodeLegacy("""[{"url":"https://cdn/a.mp4"}]""") },{ caller -> SourceVariants.decode("""[{"url":"https://cdn/a.mp4"}]""", caller = caller) })
        fallback("sourceVariants.select", wrongObject, { SourceVariants.selectLegacy(variants, com.holyvideo.app.catalog.QualityTier.HIGHEST) },{ caller -> SourceVariants.select(variants, com.holyvideo.app.catalog.QualityTier.HIGHEST, caller = caller) })
        fallback("sourceVariants.choose", JsonArray(emptyList()), { SourceVariants.chooseLegacy(variants, com.holyvideo.app.catalog.QualityTier.HIGHEST) },{ caller -> SourceVariants.choose(variants, com.holyvideo.app.catalog.QualityTier.HIGHEST, caller = caller) })

        // CatalogExport
        val exportCatalog = CatalogEntity(
            id = "c",
            name = "目录",
            sourceKind = "imported",
            fileName = "demo.json",
            storedPath = "",
            importedAt = 0L,
            clipCount = 1,
            playableCount = 1,
            sourcePlatform = "x",
            sourceAccounts = "@Demo",
        )
        val exportClips = listOf(
            ClipEntity(
                catalogId = "c",
                itemKey = "p#m",
                postId = "p",
                mediaKey = "m",
                account = "Demo",
                postUrl = "https://x.com/Demo/status/p",
                caption = "cap",
                createdAtShanghai = "2026-01-01 00:00:00",
                createdAtEpochMs = 1L,
                possiblySensitive = false,
                mediaType = "video",
                durationMs = 1000L,
                durationLabel = "00:01",
                width = 1280,
                height = 720,
                previewImageUrl = "",
                mp4Url = "https://cdn.example/a.mp4",
                bitRate = 100,
                sortIndex = 0,
            ),
        )
        fallback(
            "catalogExport.postsOf",
            wrongObject,
            { CatalogExport.postsOfLegacy(exportClips) },{ caller -> CatalogExport.postsOf(exportClips, caller = caller) })
        fallback(
            "catalogExport.document",
            wrongObject,
            { CatalogExport.documentLegacy(exportCatalog, CatalogExport.postsOfLegacy(exportClips)) },{ caller -> CatalogExport.document(exportCatalog, CatalogExport.postsOf(exportClips), caller = caller) })
        fallback(
            "catalogExport.entryName",
            wrongObject,
            { CatalogExport.entryNameLegacy("目录", "demo.json", linkedSetOf("目录.json")) },{ caller -> CatalogExport.entryName("目录", "demo.json", linkedSetOf("目录.json"), caller = caller) })
        fallback(
            "catalogExport.zip",
            wrongObject,
            { CatalogExport.zipLegacy(listOf(ListedCatalog(exportCatalog, exportClips))).size },{ caller -> CatalogExport.zip(listOf(ListedCatalog(exportCatalog, exportClips)), caller = caller).size })

        // CmsImportPlan
        val seeds = listOf(CmsCardSeed("old", "https://a/api.php", "甲", ""))
        val sites = listOf(SubscriptionSite("a", "乙", "https://a/api.php", "a.example"))
        fallback(
            "cmsImport.plan",
            wrongObject,
            { CmsImportPlan.planLegacy(seeds, sites, setOf("old")) },{ caller -> CmsImportPlan.plan(seeds, sites, setOf("old"), caller = caller) })
        fallback(
            "cmsImport.missing",
            wrongObject,
            { CmsImportPlan.missingLegacy(seeds, emptySet()) },{ caller -> CmsImportPlan.missing(seeds, emptySet(), caller = caller) })
        fallback(
            "cmsImport.newId",
            wrongObject,
            { CmsImportPlan.newIdLegacy("A Site", "https://a", mutableSetOf()) },{ caller -> CmsImportPlan.newId("A Site", "https://a", mutableSetOf(), caller = caller) })
        fallback(
            "cmsImport.shortHash",
            wrongObject,
            { CmsImportPlan.shortHashLegacy("https://a") },{ caller -> CmsImportPlan.shortHash("https://a", caller = caller) })

        // CMS search merge / seasons / cache / HLS / preheat / player strategies
        val shapeItem = CmsItem(
            vodId = "1", name = "甲", pic = "", blurb = "", typeName = "",
            year = "", area = "", remarks = "",
        )
        fallback("cmsSearch.stableId", wrongObject, { CmsSearchMerge.stableIdLegacy(shapeItem) },{ caller -> CmsSearchMerge.stableId(shapeItem, caller = caller) })
        fallback("cmsSearch.gridKey", wrongObject, { CmsSearchMerge.gridKeyLegacy(shapeItem, 2) },{ caller -> CmsSearchMerge.gridKey(shapeItem, 2, caller = caller) })
        fallback(
            "cmsSearch.append",
            wrongObject,
            { CmsSearchMerge.appendLegacy(listOf(shapeItem), listOf(shapeItem)) },{ caller -> CmsSearchMerge.append(listOf(shapeItem), listOf(shapeItem), caller = caller) })
        fallback(
            "cmsSearch.append",
            JsonArray(listOf(JsonPrimitive(99))),
            { CmsSearchMerge.appendLegacy(listOf(shapeItem), listOf(shapeItem)) },{ caller -> CmsSearchMerge.append(listOf(shapeItem), listOf(shapeItem), caller = caller) })
        val shapeDetail = CmsDetail(
            item = shapeItem.copy(seriesId = "s", season = 1),
            lines = emptyList(),
            lineIndex = 0,
            seriesId = "s",
            season = 1,
            seasons = listOf(shapeItem.copy(vodId = "2", name = "乙", seriesId = "s", season = 2)),
        )
        fallback("cmsSeasons.isVideoSeason", wrongObject, { CmsSeasons.isVideoSeasonLegacy(shapeItem) },{ caller -> CmsSeasons.isVideoSeason(shapeItem, caller = caller) })
        fallback("cmsSeasons.sameSeries", wrongObject, { CmsSeasons.sameSeriesLegacy("s", shapeItem) },{ caller -> CmsSeasons.sameSeries("s", shapeItem, caller = caller) })
        fallback("cmsSeasons.label", wrongObject, { CmsSeasons.labelLegacy(shapeItem) },{ caller -> CmsSeasons.label(shapeItem, caller = caller) })
        fallback("cmsSeasons.query", wrongObject, { CmsSeasons.queryLegacy("示例 第2季") },{ caller -> CmsSeasons.query("示例 第2季", caller = caller) })
        fallback("cmsSeasons.selectedIndex", wrongObject, { CmsSeasons.selectedIndexLegacy(listOf(shapeItem), "1") },{ caller -> CmsSeasons.selectedIndex(listOf(shapeItem), "1", caller = caller) })
        fallback("cmsSeasons.options", wrongObject, { CmsSeasons.optionsLegacy(shapeDetail) },{ caller -> CmsSeasons.options(shapeDetail, caller = caller) })
        fallback(
            "cmsPlayCacheKey.stripClear",
            wrongObject,
            { CmsPlayCacheKey.stripClearLegacy("https://cdn/a${CmsPlayCacheKey.CLEAR_SUFFIX}") },{ caller -> CmsPlayCacheKey.stripClear("https://cdn/a${CmsPlayCacheKey.CLEAR_SUFFIX}", caller = caller) })
        fallback(
            "cmsPlayCacheKey.stripVolatileQuery",
            wrongObject,
            { CmsPlayCacheKey.stripVolatileQueryLegacy("https://cdn/a?sign=x&keep=1") },{ caller -> CmsPlayCacheKey.stripVolatileQuery("https://cdn/a?sign=x&keep=1", caller = caller) })
        fallback(
            "cmsPlayCacheKey.shouldPersist",
            wrongObject,
            { CmsPlayCacheKey.shouldPersistToDiskLegacy("https://cdn/a.mp4", "video/mp4", byteArrayOf(1, 2)) },{ caller -> CmsPlayCacheKey.shouldPersistToDisk("https://cdn/a.mp4", "video/mp4", byteArrayOf(1, 2), caller = caller) })
        val shapeUrl = "https://cdn.example/shape-key.mp4?sign=x"
        CmsPlayCacheKey.forgetSource("shapecat")
        val normBefore = HostBusinessNative.shapeFallbackCount()
        val normCaller = testCaller("cmsPlayCacheKey.normalizeUrl", wrongObject)
        try {
            CmsPlayCacheKey.rememberEpisode(shapeUrl, "shapecat", "vod", 0, 1, normCaller)
            val id = "ep:shapecat\u0000vod\u00000\u00001"
            assertEquals(id, CmsPlayCacheKey.stableLegacy(shapeUrl))
            assertEquals(id, CmsPlayCacheKey.stable(shapeUrl, normCaller))
            assertTrue(HostBusinessNative.shapeFallbackCount() > normBefore)
        } finally {
            CmsPlayCacheKey.forgetSource("shapecat")
        }
        val headUrl = "https://cdn.example/shape-head.mp4"
        CmsMediaHeadCache.clear()
        CmsMediaHeadCache.put(headUrl, CmsMediaHeadCache.Entry(ByteArray(64) { it.toByte() }, totalLength = 1000L))
        val headBefore = HostBusinessNative.shapeFallbackCount()
        try {
            val headCaller = testCaller("cmsMediaHead.takePlan", wrongObject)
            val legacyEntry = CmsMediaHeadCache.takePrefixLegacy(headUrl, 0L, 16L)
            val actualEntry = CmsMediaHeadCache.takePrefix(headUrl, 0L, 16L, headCaller)
            assertEquals(legacyEntry?.totalLength, actualEntry?.totalLength)
            assertEquals(legacyEntry?.bytes?.toList(), actualEntry?.bytes?.toList())
            assertTrue(HostBusinessNative.shapeFallbackCount() > headBefore)
        } finally {
            CmsMediaHeadCache.clear()
        }
        val hlsText = "#EXTM3U\n#EXTINF:1,\nseg.ts\n"
        fallback(
            "cmsHls.extractTargets",
            wrongObject,
            { CmsHlsPreheat.extractTargetsLegacy(hlsText, "https://cdn.example/a.m3u8", 2) },{ caller -> CmsHlsPreheat.extractTargets(hlsText, "https://cdn.example/a.m3u8", 2, caller = caller) })
        fallback(
            "cmsHls.guessType",
            wrongObject,
            { CmsHlsPreheat.guessTypeLegacy("https://cdn.example/a.ts", byteArrayOf(1)) },{ caller -> CmsHlsPreheat.guessType("https://cdn.example/a.ts", byteArrayOf(1), caller = caller) })
        val shapePlay = PluginPlayResult(url = "https://cdn.example/warm.mp4", headers = mapOf("X" to "1"))
        val preheatBefore = HostBusinessNative.shapeFallbackCount()
        try {
            val warmCaller = testCaller("cmsPlayPreheat.planWarm", wrongObject)
            assertEquals(null, CmsPlayPreheat.warmPlan(shapePlay, "https://api.example", true, warmCaller))
            assertTrue(HostBusinessNative.shapeFallbackCount() > preheatBefore)
        } finally {
            // no state to reset
        }
        val parseKeyUrl = "https://cdn.example/shape-parse.mp4?sign=a"
        CmsPlayPreheat.forgetSource("shapeparse")
        CmsPlayCacheKey.forgetSource("shapeparse")
        val parseBefore = HostBusinessNative.shapeFallbackCount()
        try {
            val parseCaller = testCaller("cmsPlayPreheat.parseCacheKey", wrongObject)
            CmsPlayPreheat.put(
                "shapeparse\u0000vod\u00001\u00002\u0000token",
                PluginPlayResult(url = parseKeyUrl),
                parseCaller,
            )
            assertEquals("ep:shapeparse\u0000vod\u00001\u00002", CmsPlayCacheKey.stableLegacy(parseKeyUrl))
            assertTrue(HostBusinessNative.shapeFallbackCount() > parseBefore)
        } finally {
            CmsPlayPreheat.forgetSource("shapeparse")
            CmsPlayCacheKey.forgetSource("shapeparse")
        }
        fallback(
            "cmsDiskRange.entryId",
            wrongObject,
            { CmsDiskRangeCache.entryIdLegacy("key", 1L) },{ caller -> CmsDiskRangeCache.entryId("key", 1L, caller = caller) })
        fallback(
            "neighbor.startupBytes",
            wrongObject,
            { NeighborStartup.bytesLegacy(1_000_000, true) },{ caller -> NeighborStartup.bytes(1_000_000, true, caller = caller) })
        fallback(
            "neighbor.hole",
            JsonPrimitive("bad"),
            { NeighborStartup.holeLegacy(10L, 100L) },{ caller -> NeighborStartup.hole(10L, 100L, caller = caller) })
        val neighborTargets = listOf(NeighborTarget("https://b", 1, false), NeighborTarget("https://a", 1, true))
        fallback(
            "neighbor.httpOnly",
            wrongObject,
            { HttpNeighborPrefetch({}, {}).httpOnlyLegacy(neighborTargets) },{ caller -> HttpNeighborPrefetch({}, {}).httpOnly(neighborTargets, caller = caller) })
        val planBefore = HostBusinessNative.shapeFallbackCount()
        try {
            val planCaller = testCaller("neighbor.preloadPlan", wrongObject)
            assertEquals(null, NeighborPreloader.nativePreloadPlan(neighborTargets, emptyMap(), planCaller))
            assertTrue(HostBusinessNative.shapeFallbackCount() > planBefore)
        } finally {
            // no state to reset
        }

        // X
        val xUserRoot = json.parseToJsonElement(validXUser).jsonObject
        val xLinkedRoot = json.parseToJsonElement(validXLinked).jsonObject
        val xPageRoot = json.parseToJsonElement(validXTimeline)
        fallback("xTimeline.user", JsonArray(emptyList()), { XTimeline.userLegacy(xUserRoot) },{ caller -> XTimeline.user(xUserRoot, caller = caller) })
        fallback("xTimeline.page", JsonObject(emptyMap()), { XTimeline.pageLegacy(xPageRoot) },{ caller -> XTimeline.page(xPageRoot, caller = caller) })
        fallback("xTimeline.linkedTweet", wrongObject, { XTimeline.linkedTweetLegacy(xLinkedRoot) },{ caller -> XTimeline.linkedTweet(xLinkedRoot, caller = caller) })
        fallback("xHandles.normalize", wrongObject, { XHandles.normalizeLegacy("@demo") },{ caller -> XHandles.normalize("@demo", caller = caller) })
        fallback("xHandles.userId", JsonArray(emptyList()), { XHandles.userIdLegacy("123") },{ caller -> XHandles.userId("123", caller = caller) })
        fallback("xCookie.parse", wrongObject, { XCookiePaste.parseLegacy("auth_token=t; ct0=c", Instant.EPOCH) },{ caller -> XCookiePaste.parse("auth_token=t; ct0=c", Instant.EPOCH, caller = caller) })
        fallback(
            "xCookie.choose",
            wrongObject,
            { XCookiePaste.chooseLegacy("", "t", "c", XSession("s", "c"), true, Instant.EPOCH) },{ caller -> XCookiePaste.choose("", "t", "c", XSession("s", "c"), true, Instant.EPOCH, caller = caller) })
        fallback("xSafety.disallowed", JsonPrimitive("false"), { XSafety.disallowedLegacy("loli dance") },{ caller -> XSafety.disallowed("loli dance", caller = caller) })
        fallback("xSafety.disallowed", JsonArray(emptyList()), { XSafety.disallowedLegacy("loli dance") },{ caller -> XSafety.disallowed("loli dance", caller = caller) })
        fallback(
            "xCatalogWriter.build",
            wrongObject,
            { XCatalogWriter.buildLegacy(emptyList(), "Demo", "1", Instant.EPOCH, false, false, false, 400) },{ caller -> XCatalogWriter.build(emptyList(), "Demo", "1", Instant.EPOCH, false, false, false, 400, caller = caller) })

        // MacCmsJson
        fallback("macCms.categories", JsonObject(emptyMap()), { MacCmsJson.categoriesLegacy("""{"class":[{"type_id":1,"type_name":"电影"}]}""") },{ caller -> MacCmsJson.categories("""{"class":[{"type_id":1,"type_name":"电影"}]}""", caller = caller) })
        fallback("macCms.categories", JsonPrimitive("not-array"), { MacCmsJson.categoriesLegacy("""{"class":[{"type_id":1,"type_name":"电影"}]}""") },{ caller -> MacCmsJson.categories("""{"class":[{"type_id":1,"type_name":"电影"}]}""", caller = caller) })
        fallback("macCms.page", wrongObject, { MacCmsJson.pageLegacy(validCmsPage, "https://api.example.com") },{ caller -> MacCmsJson.page(validCmsPage, "https://api.example.com", caller = caller) })
        fallback("macCms.detail", wrongObject, { MacCmsJson.detailLegacy(validCmsDetail, "https://api.example.com", "1") },{ caller -> MacCmsJson.detail(validCmsDetail, "https://api.example.com", "1", caller = caller) })

        // CmsDirectoryCache
        val tags = CmsTagDirectory()
        val authors = CmsAuthorDirectory()
        fallback("cmsDirectoryCache.writeTags", wrongObject, { CmsDirectoryCache.writeTagsLegacy(tags) },{ caller -> CmsDirectoryCache.writeTags(tags, caller = caller) })
        fallback("cmsDirectoryCache.readTags", JsonPrimitive(42), { CmsDirectoryCache.readTagsLegacy("""{"groups":[]}""") },{ caller -> CmsDirectoryCache.readTags("""{"groups":[]}""", caller = caller) })
        fallback("cmsDirectoryCache.writeAuthors", wrongObject, { CmsDirectoryCache.writeAuthorsLegacy(authors) },{ caller -> CmsDirectoryCache.writeAuthors(authors, caller = caller) })
        fallback("cmsDirectoryCache.readAuthors", JsonPrimitive(42), { CmsDirectoryCache.readAuthorsLegacy("""{"people":[]}""") },{ caller -> CmsDirectoryCache.readAuthors("""{"people":[]}""", caller = caller) })

        // PluginPages
        val detail = PluginPages.detailLegacy(validDetail, "1")
        fallback("pluginPages.page", wrongObject, { PluginPages.pageLegacy(validPage, 1) },{ caller -> PluginPages.page(validPage, 1, caller = caller) })
        fallback("pluginPages.works", wrongObject, { PluginPages.worksLegacy(validPage, 1) },{ caller -> PluginPages.works(validPage, 1, caller = caller) })
        fallback("pluginPages.detail", wrongObject, { PluginPages.detailLegacy(validDetail, "1") },{ caller -> PluginPages.detail(validDetail, "1", caller = caller) })
        fallback("pluginPages.comments", wrongObject, { PluginPages.commentsLegacy(validComment) },{ caller -> PluginPages.comments(validComment, caller = caller) })
        fallback("pluginPages.segments", wrongObject, { PluginPages.segmentsLegacy("""{"videos":["https://cdn/a.mp4"]}""") },{ caller -> PluginPages.segments("""{"videos":["https://cdn/a.mp4"]}""", caller = caller) })
        fallback("pluginPages.attachPlayback", wrongObject, { PluginPages.attachPlaybackLegacy(detail, "", "", "https://cdn.example") },{ caller -> PluginPages.attachPlayback(detail, "", "", "https://cdn.example", caller = caller) })
        fallback("pluginPages.body", wrongObject, { PluginPages.bodyLegacy("<p>hi</p>") },{ caller -> PluginPages.body("<p>hi</p>", caller = caller) })
        fallback("pluginPages.prose", wrongObject, { PluginPages.proseLegacy("a", "b") },{ caller -> PluginPages.prose("a", "b", caller = caller) })
        fallback("pluginPages.playbackUrl", wrongObject, { PluginPages.playbackUrlLegacy(validPlay) },{ caller -> PluginPages.playbackUrl(validPlay, caller = caller) })
        fallback("pluginPages.runtimeCategories", wrongObject, { PluginPages.runtimeCategoriesLegacy("""{"items":[{"id":"1","name":"甲"}]}""") },{ caller -> PluginPages.runtimeCategories("""{"items":[{"id":"1","name":"甲"}]}""", caller = caller) })
        fallback("pluginPages.tags", wrongObject, { PluginPages.tagsLegacy("""{"tags":["a"]}""") },{ caller -> PluginPages.tags("""{"tags":["a"]}""", caller = caller) })
        fallback("pluginPages.searchHot", wrongObject, { PluginPages.searchHotLegacy("""{"items":[{"title":"热"}]}""") },{ caller -> PluginPages.searchHot("""{"items":[{"title":"热"}]}""", caller = caller) })
        fallback("pluginPages.authorDirectory", wrongObject, { PluginPages.authorDirectoryLegacy(validAuthor) },{ caller -> PluginPages.authorDirectory(validAuthor, caller = caller) })
        fallback("pluginPages.tagDirectory", wrongObject, { PluginPages.tagDirectoryLegacy(validTags) },{ caller -> PluginPages.tagDirectory(validTags, caller = caller) })
        fallback("pluginPages.related", wrongObject, { PluginPages.relatedLegacy(validPage) },{ caller -> PluginPages.related(validPage, caller = caller) })
        fallback("pluginPages.mirrors", wrongObject, { PluginPages.mirrorsLegacy("""{"items":[{"name":"M","url":"https://m"}]}""") },{ caller -> PluginPages.mirrors("""{"items":[{"name":"M","url":"https://m"}]}""", caller = caller) })
        fallback("pluginPages.withCoversPage", wrongObject, { PluginPages.withCoversPageLegacy(PluginPages.pageLegacy(validPage, 1), "https://cdn.example") },{ caller -> PluginPages.withCovers(PluginPages.pageLegacy(validPage, 1), "https://cdn.example", caller = caller) })
        fallback("pluginPages.withCoversDetail", wrongObject, { PluginPages.withCoversDetailLegacy(detail, "https://cdn.example") },{ caller -> PluginPages.withCovers(detail, "https://cdn.example", caller = caller) })
        fallback("pluginPages.withCoversItems", wrongObject, { PluginPages.withCoversItemsLegacy(listOf(detail.item), "https://cdn.example") },{ caller -> PluginPages.withCovers(listOf(detail.item), "https://cdn.example", caller = caller) })

        // PluginPlayInfo / inline playlists
        fallback("pluginPlay.parse", wrongObject, { PluginPlayInfo.parseLegacy(validPlay, "demo") },{ caller -> PluginPlayInfo.parse(validPlay, "demo", caller = caller) })
        fallback(
            "pluginPlay.parse",
            buildJsonObject {
                put("result", wrongObject)
                put("entries", JsonArray(emptyList()))
            },
            { PluginPlayInfo.parseLegacy(validPlay, "demo") },{ caller -> PluginPlayInfo.parse(validPlay, "demo", caller = caller) })
        assertInlineRegistrationFallback()
    }

    @Test
    fun validNativePayloadsMapWithoutShapeFallback() {
        PluginInlinePlaylists.clear()
        val before = HostBusinessNative.shapeFallbackCount()
        try {
            val pack = """
                {"schemaVersion":1,"manifest":{"id":"com.example.shape","name":"形状","version":"1","apiVersion":"1",
                "runtime":{"kind":"quickjs","entry":"inline"},"capabilities":{"home":true}},"code":"module.exports={}"}
            """.trimIndent()
            val bundle = """{"bundleVersion":1,"sources":[$pack]}"""
            val subscription = """{"api_site":{"one":{"name":"甲","api":"https://cdn.example/api.php"}}}"""
            val share = ShareCode.encode("""{"a":1}""")
            ShareCode.decode(share)
            ShareCode.decodeBody(share.removePrefix(ShareCode.PREFIX))
            ImportFormatRouter.route(pack)
            SubscriptionParser.looksLike(subscription)
            SubscriptionParser.parse(subscription)
            SubscriptionParser.merge(listOf(subscription))
            PluginPackageParser.looksLikePackage(pack)
            PluginPackageParser.parse(pack)
            PluginPackageParser.looksLikeBundle(bundle)
            PluginPackageParser.parseBundle(bundle)
            val richPack = """
                {"schemaVersion":1,"manifest":{"id":"com.example.full","name":"完整","version":"1","apiVersion":"1",
                "description":"d","author":"a","runtime":{"kind":"quickjs","entry":"inline"},
                "network":{"origins":["https://example.com"],"mediaOrigins":[],"publishOrigins":[]},
                "capabilities":{"home":true,"search":true,"lines":true,
                "catalog":{"categories":true,"tags":true,"topics":true,"authors":true,"rankings":true,"posts":true},
                "detail":{"episodes":true,"related":true,"comments":true},
                "playback":{"hls":true,"mp4":true},"account":true},
                "catalog":{"shortcuts":[{"id":"s","label":"S","sorts":["hot",{"key":"new","name":"新","default":true}]}],
                "channels":[{"id":"c","label":"C","kind":"post","route":"cat","sorts":["a"]}],"sorts":["hot"]},
                "cover":{"algorithm":"aes-128-cbc","key":"0123456789abcdef","iv":"abcdef0123456789"},
                "poster":"https://cdn.example/p.jpg",
                "account":{"login":{"enabled":true,"fields":[{"name":"u","type":"text","label":"账号","placeholder":"p","required":true,"minLength":1,"maxLength":9}],"submitLabel":"登录"}}},
                "code":"c","signature":"sig","updateUrls":["https://cdn.example/u.json"]}
            """.trimIndent()
            PluginPackageParser.looksLikePackage(richPack)
            PluginPackageParser.parse(richPack)

            val md = "| 账号 | 帖子 |\n| --- | --- |\n| u | https://x.com/u/status/9 |"
            val csv = "账号,标题,原帖\nA,cap,https://x.com/A/status/5\n"
            CatalogParsers.parseFile("a.md", md)
            CatalogParsers.parseJson("a.json", """{"posts":[{"id":"1","account":"a","url":"https://x.com/a/status/1"}]}""")
            CatalogParsers.parseMarkdown("a.md", md)
            CatalogParsers.parseCsv("a.csv", csv)
            CatalogParsers.parseCsvRows(csv)
            CatalogParsers.suggestName("a.json", emptyList(), "")
            CatalogParsers.groupName(emptyList())
            CatalogParsers.canonicalPostUrl("u", "1", "")
            CatalogParsers.parseStatus("https://x.com/u/status/9")
            CatalogParsers.parseStatus("")

            val doc = SourceDocument(rawText = """{"meta":{"account":"Demo"}}""")
            CatalogSource.resolve(doc, false)
            CatalogSource.configure("a")
            CatalogSource.label("x", listOf("a"))
            CatalogSource.encodeAccounts(listOf("a", "b"))
            CatalogSource.decodeAccounts("a,b")
            val posts = listOf(PostRecord(account = "a", postId = "1", postUrl = "https://x.com/a/status/1", videos = listOf(VideoAsset(mp4Url = "https://cdn/a.mp4"))))
            CatalogJoiner.build(posts)
            CatalogJoiner.indexOf(posts)
            val clips = CatalogJoiner.build(posts).clips
            CatalogJoiner.newestFirst(clips)

            val variants = SourceVariants.normalize(listOf(com.holyvideo.app.catalog.SourceVariant("https://cdn/a.mp4")), "", 0, 0, 0)
            SourceVariants.cleanLabel("1080p")
            SourceVariants.normalize(variants, "", 0, 0, 0)
            SourceVariants.encode(variants)
            SourceVariants.decode(SourceVariants.encode(variants))
            SourceVariants.select(variants, com.holyvideo.app.catalog.QualityTier.HIGHEST)
            SourceVariants.choose(variants, com.holyvideo.app.catalog.QualityTier.HIGHEST)
            ShareCode.encode("""{"hello":"世界"}""")
            val exportCatalog = CatalogEntity(
                id = "c", name = "目录", sourceKind = "imported", fileName = "demo.json", storedPath = "",
                importedAt = 0L, clipCount = 1, playableCount = 1, sourcePlatform = "x", sourceAccounts = "@Demo",
            )
            val exportClips = listOf(
                ClipEntity(
                    catalogId = "c", itemKey = "p#m", postId = "p", mediaKey = "m", account = "Demo",
                    postUrl = "https://x.com/Demo/status/p", caption = "cap",
                    createdAtShanghai = "2026-01-01 00:00:00", createdAtEpochMs = 1L, possiblySensitive = false,
                    mediaType = "video", durationMs = 1000L, durationLabel = "00:01", width = 1280, height = 720,
                    previewImageUrl = "", mp4Url = "https://cdn.example/a.mp4", bitRate = 100, sortIndex = 0,
                ),
            )
            val exportedPosts = CatalogExport.postsOf(exportClips)
            CatalogExport.document(exportCatalog, exportedPosts)
            CatalogExport.entryName("目录", "demo.json", linkedSetOf())
            CatalogExport.zip(listOf(ListedCatalog(exportCatalog, exportClips)))
            val seeds = listOf(CmsCardSeed("old", "https://a/api.php", "甲", ""))
            val sites = listOf(SubscriptionSite("a", "乙", "https://a/api.php", "a.example"))
            CmsImportPlan.plan(seeds, sites, setOf("old"))
            CmsImportPlan.missing(seeds, emptySet())
            CmsImportPlan.newId("A Site", "https://a", mutableSetOf())
            CmsImportPlan.shortHash("https://a")
            XCookiePaste.parse("auth_token=t; ct0=c", Instant.EPOCH)
            XCookiePaste.choose("", "t", "c", XSession("s", "c"), true, Instant.EPOCH)
            val shapeItem = CmsItem(vodId = "1", name = "甲", pic = "", blurb = "", typeName = "", year = "", area = "", remarks = "")
            CmsSearchMerge.stableId(shapeItem)
            CmsSearchMerge.gridKey(shapeItem, 0)
            CmsSearchMerge.append(listOf(shapeItem), listOf(shapeItem))
            val shapeDetail = CmsDetail(
                item = shapeItem.copy(seriesId = "s", season = 1),
                lines = emptyList(),
                lineIndex = 0,
                seriesId = "s",
                season = 1,
                seasons = listOf(shapeItem.copy(vodId = "2", name = "乙", seriesId = "s", season = 2)),
            )
            CmsSeasons.isVideoSeason(shapeItem)
            CmsSeasons.sameSeries("s", shapeItem)
            CmsSeasons.label(shapeItem)
            CmsSeasons.query("示例 第2季")
            CmsSeasons.selectedIndex(listOf(shapeItem), "1")
            CmsSeasons.options(shapeDetail)
            CmsPlayCacheKey.stripClear("https://cdn/a${CmsPlayCacheKey.CLEAR_SUFFIX}")
            CmsPlayCacheKey.stripVolatileQuery("https://cdn/a?sign=x&keep=1")
            CmsPlayCacheKey.shouldPersistToDisk("https://cdn/a.mp4", "video/mp4", byteArrayOf(1, 2))
            CmsPlayCacheKey.rememberEpisode("https://cdn.example/valid-key.mp4?sign=x", "validcat", "vod", 0, 1)
            CmsPlayCacheKey.stable("https://cdn.example/valid-key.mp4?sign=y")
            CmsPlayCacheKey.stripClear("https://cdn/a${CmsPlayCacheKey.CLEAR_SUFFIX}")
            CmsPlayCacheKey.forgetSource("validcat")
            CmsMediaHeadCache.clear()
            CmsMediaHeadCache.put("https://cdn.example/valid-head.mp4", CmsMediaHeadCache.Entry(ByteArray(64), totalLength = 1000L))
            CmsMediaHeadCache.takePrefix("https://cdn.example/valid-head.mp4", 0L, 16L)
            CmsMediaHeadCache.takePrefix("https://cdn.example/valid-head.mp4", 100L, 16L)
            CmsMediaHeadCache.clear()
            CmsHlsPreheat.extractTargets("#EXTM3U\n#EXTINF:1,\nseg.ts\n", "https://cdn.example/a.m3u8", 2)
            CmsHlsPreheat.guessType("https://cdn.example/a.ts", byteArrayOf(1))
            CmsPlayPreheat.warmPlan(
                PluginPlayResult(url = "https://cdn.example/valid-warm.mp4", headers = mapOf("X" to "1")),
                "https://api.example",
                true,
            )
            CmsPlayPreheat.warmPlan(
                PluginPlayResult(url = "https://cdn.example/valid-warm.mp4", headers = emptyMap(), decrypt = CmsPlayDecrypt("mp4-cenc", ByteArray(16), ByteArray(16))),
                "https://x.com",
                true,
            )
            CmsPlayPreheat.put("validpre\u0000vod\u00001\u00002\u0000token", PluginPlayResult(url = "https://cdn.example/valid-pre.mp4"))
            CmsPlayPreheat.forgetSource("validpre")
            CmsPlayCacheKey.forgetSource("validpre")
            CmsDiskRangeCache.entryId("key", 1L)
            NeighborStartup.bytes(1_000_000, true)
            NeighborStartup.hole(10L, 100L)
            HttpNeighborPrefetch({}, {}).httpOnly(listOf(NeighborTarget("https://a", 1, true)))
            NeighborPreloader.nativePreloadPlan(
                listOf(NeighborTarget("https://a", 1, true)),
                mapOf("Referer" to "https://ref.example/"),
            )

            val xUserRoot = json.parseToJsonElement("""{"data":{"user":{"result":{"__typename":"User","rest_id":"1","core":{"screen_name":"@Demo"},"legacy":{}}}}}""").jsonObject
            val xLinkedRoot = json.parseToJsonElement("""{"data":{"tweetResult":{"result":{"__typename":"Tweet","rest_id":"1","legacy":{"full_text":"hi"}}}}}""").jsonObject
            val xPageRoot = json.parseToJsonElement("""{"entryId":"tweet-1","content":{"itemContent":{"tweet_results":{"result":{"__typename":"Tweet","rest_id":"1","legacy":{"full_text":"hi"}}}}}}""")
            XTimeline.user(xUserRoot)
            XTimeline.page(xPageRoot)
            XTimeline.linkedTweet(xLinkedRoot)
            XHandles.normalize("@demo")
            XHandles.userId("123")
            XSafety.disallowed("safe")
            XCatalogWriter.build(emptyList(), "Demo", "1", Instant.EPOCH, false, false, false, 400)

            MacCmsJson.categories("""{"class":[{"type_id":1,"type_name":"电影"}]}""")
            val cmsPage = """{"list":[{"vod_id":"1","vod_name":"甲","vod_pic":"/a.jpg"}],"page":2,"pagecount":3,"total":4}"""
            val cmsDetail = """{"list":[{"vod_id":"1","vod_name":"甲","vod_play_from":"m3u8","vod_play_url":"a${'$'}https://cdn.example/a.m3u8"}]}"""
            MacCmsJson.page(cmsPage, "https://api.example.com")
            MacCmsJson.detail(cmsDetail, "https://api.example.com", "1")
            CmsDirectoryCache.writeTags(CmsTagDirectory())
            CmsDirectoryCache.readTags("""{"groups":[]}""")
            CmsDirectoryCache.readTags("""{"groups":[{"title":"G","tags":[{"name":"a","heat":"1"}]}],"total":1}""")
            CmsDirectoryCache.writeAuthors(CmsAuthorDirectory())
            CmsDirectoryCache.readAuthors("""{"people":[]}""")
            CmsDirectoryCache.readAuthors("""{"people":[{"id":"1","name":"甲","fans":"10","group":"G","username":"u","avatar":"a","works":"2","bio":"b"}],"total":1,"missing":false,"pages":2}""")

            val pluginPage = PluginPages.page("""{"items":[{"id":"1","name":"甲"}]}""", 1)
            PluginPages.works("""{"items":[{"id":"1","name":"甲"}]}""", 1)
            val pluginDetail = PluginPages.detail("""{"id":"1","title":"甲","content":"<p>正文</p>","lines":[{"name":"线路","episodes":[{"title":"第1集","url":"https://cdn.example/a.mp4"}]}]}""", "1")
            PluginPages.comments("""{"ep":2,"items":[{"text":"好","nickname":"甲"}],"page":1,"pages":2,"total":1}""")
            PluginPages.segments("""{"videos":["https://cdn/a.mp4"]}""")
            PluginPages.attachPlayback(pluginDetail, "", "", "https://cdn.example")
            PluginPages.body("<p>hi</p>")
            PluginPages.prose("a", "b")
            PluginPages.playbackUrl("""{"video_url":"https://cdn.example/a.mp4"}""")
            PluginPages.runtimeCategories("""{"items":[{"id":"1","name":"甲"}]}""")
            PluginPages.tags("""{"tags":["a"]}""")
            PluginPages.searchHot("""{"items":[{"title":"热"}]}""")
            PluginPages.authorDirectory("""{"people":[{"id":"1","name":"甲","fans":"10","group":"G","username":"u","avatar":"a","works":"2","bio":"b"}],"total":1,"pages":2}""")
            PluginPages.tagDirectory("""{"groups":[{"title":"G","tags":[{"name":"a","heat":"1"}]}],"total":1}""")
            PluginPages.related("""{"items":[{"id":"1","name":"甲"}]}""")
            PluginPages.mirrors("""{"items":[{"name":"M","url":"https://m"}]}""")
            PluginPages.withCovers(pluginPage, "https://cdn.example")
            PluginPages.withCovers(pluginDetail, "https://cdn.example")
            PluginPages.withCovers(listOf(pluginDetail.item), "https://cdn.example")
            PluginPages.withCovers(emptyList<com.holyvideo.app.cms.CmsItem>(), "https://cdn.example")

            PluginInlinePlaylists.register("demo", "#EXTM3U\nseg.ts\n", "https://cdn.example/play/")
            PluginPlayInfo.parse("""{"video_url":"https://cdn.example/a.mp4"}""", "demo")
            PluginPlayInfo.parse(
                """{"video_url":"https://cdn.example/a.mp4","headers":{"Referer":"https://site.example/","User-Agent":"Ua/1"},"decrypt":{"kind":"mp4-cenc","key":"00112233445566778899aabbccddeeff","encoding":"hex","kid":"ffeeddccbbaa99887766554433221100"},"qualities":[{"id":"hd","label":"1080p","url":"https://cdn.example/hd.mp4","default":true,"auto":false}]}""",
                "demo",
            )
            PluginPlayInfo.parse(
                """{"playlist":"#EXTM3U\nseg0.ts\n","playlistBaseUrl":"https://cdn.example/play/","inlinePlaylists":{"child":"#EXTM3U\nseg1.ts\n"}}""",
                "demo-inline",
            )
        } finally {
            PluginInlinePlaylists.clear()
        }
        assertEquals("valid native results must not trigger shape fallback", before, HostBusinessNative.shapeFallbackCount())
    }

    @Test
    fun orchestrationWrongShapesFallBackToLegacy() {
        val wrongObject = JsonObject(mapOf("unexpected" to JsonPrimitive(true)))
        val wrongString = JsonObject(mapOf("value" to JsonPrimitive("not-a-string")))
        val video = TelegramVideoMessage(
            chatId = -1005L, messageId = 7L, dateUnix = 1_700_000_000L, caption = "v",
            width = 1280, height = 720, durationSec = 12, mime = "video/mp4", albumId = 0L,
            protectedContent = false, username = "demo",
        )
        val videos = listOf(video)
        fallback("telegram.document", wrongObject, { TelegramCatalog.documentLegacy("演示", "demo", -1005L, videos) },{ caller -> TelegramCatalog.document("演示", "demo", -1005L, videos, caller = caller) })
        fallback("telegram.coverMediaKey", wrongString, { TelegramCatalog.coverMediaKeyLegacy(videos) },{ caller -> TelegramCatalog.coverMediaKey(videos, caller = caller) })
        fallback("telegram.refreshTarget", wrongObject, { TelegramCatalog.refreshTargetLegacy("@demo", -1005L) },{ caller -> TelegramCatalog.refreshTarget("@demo", -1005L, caller = caller) })
        fallback("telegram.summarize", wrongObject, { TelegramCatalog.summarizeLegacy("演示", 1, 0, true) },{ caller -> TelegramCatalog.summarize("演示", 1, 0, true, caller = caller) })

        val keys = listOf(TelegramRef.mediaKey(-1005L, 1L), TelegramRef.mediaKey(-1005L, 2L))
        fallback("telegramThumb.ordered", wrongObject, { TelegramThumbPlan.orderedLegacy(keys, emptyList()) },{ caller -> TelegramThumbPlan.ordered(keys, emptyList(), caller = caller) })
        fallback("telegramThumb.stillSlots", JsonPrimitive("10"), { TelegramThumbPlan.stillSlotsLegacy(true, false) },{ caller -> TelegramThumbPlan.stillSlots(true, false, caller = caller) })
        val legacyBatches = TelegramThumbPlan.batchesLegacy(keys, TelegramRef::parseMediaKey)
        val beforeBatches = HostBusinessNative.shapeFallbackCount()
        try {
            val batchCaller = testCaller("telegramThumb.batches", wrongObject)
            val actual = TelegramThumbPlan.batches(keys, TelegramRef::parseMediaKey, caller = batchCaller)
            assertEquals(legacyBatches.size, actual.size)
            assertEquals(legacyBatches[0].keys, actual[0].keys)
            assertEquals(legacyBatches[0].messageIds.toList(), actual[0].messageIds.toList())
            assertTrue(HostBusinessNative.shapeFallbackCount() > beforeBatches)
        } finally {
            // no state to reset
        }
        val cached = listOf(TelegramThumbPlan.Cached("old", 50, 1L), TelegramThumbPlan.Cached("new", 40, 2L))
        fallback("telegramThumb.victims", wrongObject, { TelegramThumbPlan.victimsLegacy(cached, 50, emptySet()) },{ caller -> TelegramThumbPlan.victims(cached, 50, emptySet(), caller = caller) })
        val schedule = TelegramThumbPlan.Schedule(1, 5, 100, true)
        fallback("telegramThumb.simulate", wrongObject, { TelegramThumbPlan.simulateLegacy(18, 6, schedule, 5, 10) },{ caller -> TelegramThumbPlan.simulate(18, 6, schedule, 5, 10, caller = caller) })

        val node = PikPakNode(
            id = "file-1", name = "clip.mkv", folder = false, hash = "ABCDEF",
            thumbnail = "https://cdn.example/thumb", durationSec = 12, width = 1920, height = 1080,
            variants = listOf(PikPakVariantDraft(null, "原文件", 1920, 1080, original = true)),
        )
        fallback("pikpak.document", wrongObject, { PikPakCatalog.documentLegacy("片子", "u", "f", "p", listOf(node)) },{ caller -> PikPakCatalog.document("片子", "u", "f", "p", listOf(node), caller = caller) })
        val drafts = listOf(PikPakVariantDraft(null, "原文件", 1920, 1080, original = true), PikPakVariantDraft("m720", "720P", 1280, 720, bitRate = 1_000_000))
        val options = PikPakQualities.fromDraftsLegacy(drafts)
        fallback("pikpakQualities.fromDrafts", wrongObject, { PikPakQualities.fromDraftsLegacy(drafts) },{ caller -> PikPakQualities.fromDrafts(drafts, caller = caller) })
        fallback("pikpakQualities.select", wrongObject, { PikPakQualities.selectLegacy(options, QualityTier(QualityTier.SIDE, 720)) },{ caller -> PikPakQualities.select(options, QualityTier(QualityTier.SIDE, 720), caller = caller) })
        fallback("pikpakQualities.shown", wrongObject, { PikPakQualities.shownLegacy(options, QualityTier.HIGHEST, null) },{ caller -> PikPakQualities.shown(options, QualityTier.HIGHEST, null, caller = caller) })
        fallback("pikpakQualities.asVariants", wrongObject, { PikPakQualities.asVariantsLegacy("g", "f", options) },{ caller -> PikPakQualities.asVariants("g", "f", options, caller = caller) })
        fallback("pikpakQualities.compact", wrongObject, { PikPakQualities.compactLegacy(options[0]) },{ caller -> PikPakQualities.compact(options[0], caller = caller) })
        fallback("pikpakQualities.playingLabel", wrongObject, { PikPakQualities.playingLabelLegacy(options[0]) },{ caller -> PikPakQualities.playingLabel(options[0], caller = caller) })
        fallback("pikpakQualities.stripOriginalResolution", wrongObject, { PikPakQualities.stripOriginalResolutionLegacy("原文件 1080P") },{ caller -> PikPakQualities.stripOriginalResolution("原文件 1080P", caller = caller) })

        val refreshCatalog = CatalogEntity(
            id = "c", name = "目录", sourceKind = "imported", fileName = "a.json", storedPath = "",
            importedAt = 0L, clipCount = 0, playableCount = 0,
        )
        val refreshClips = listOf(
            ClipEntity(
                catalogId = "c", itemKey = "k", postId = "p", mediaKey = "m", account = "a",
                postUrl = "", caption = "", createdAtShanghai = "", createdAtEpochMs = 10L,
                possiblySensitive = false, mediaType = "video", durationMs = 0L, durationLabel = "",
                width = 0, height = 0, previewImageUrl = "", mp4Url = "https://cdn.example/a.mp4",
                bitRate = 0, sortIndex = 0,
            ),
        )
        fallback(
            "catalogRefresh.writeFor",
            wrongObject,
            { CatalogRefresh.writeForLegacy(refreshClips, refreshClips, true, RefreshKind.Updated) },{ caller -> CatalogRefresh.writeFor(refreshClips, refreshClips, true, RefreshKind.Updated, caller = caller) })
        fallback(
            "catalogRefresh.rowAfter",
            wrongObject,
            { CatalogRefresh.rowAfterLegacy(refreshCatalog, refreshClips, 99L) },{ caller -> CatalogRefresh.rowAfter(refreshCatalog, refreshClips, 99L, caller = caller) })
        fallback(
            "catalogRefresh.note",
            wrongObject,
            { CatalogRefresh.noteLegacy(BatchProgress(), RefreshKind.Auth) },{ caller -> CatalogRefresh.note(BatchProgress(), RefreshKind.Auth, caller = caller) })

        fallback(
            "cmsRepository.isFresh",
            wrongObject,
            { CmsCachePolicy.isFreshLegacy(100L, 50L, 60L, true) },{ caller -> CmsCachePolicy.isFresh(100L, 50L, 60L, true, caller = caller) })
        fallback(
            "cmsRepository.overflowIds",
            wrongObject,
            { CmsCachePolicy.overflowIdsLegacy(listOf("a", "b", "c"), 2) },{ caller -> CmsCachePolicy.overflowIds(listOf("a", "b", "c"), 2, caller = caller) })
        fallback(
            "cmsRepository.browsePlan",
            wrongObject,
            { cmsBrowsePlanLegacy("动作", 2) },{ caller -> cmsBrowsePlanData("动作", 2, caller = caller) })
        fallback(
            "cmsRepository.searchPlan",
            wrongObject,
            { cmsSearchPlanLegacy(" 词 ", 2) },{ caller -> cmsSearchPlanData(" 词 ", 2, caller = caller) })
        fallback(
            "cmsCacheFirst.retriable",
            wrongObject,
            { IdempotentRetry.retriableLegacy(CmsError.Timeout()) },{ caller -> IdempotentRetry.retriable(CmsError.Timeout(), caller = caller) })

        fallback(
            "pluginRepo.acceptedPlaybackUrl",
            wrongObject,
            { acceptedPlaybackUrlLegacy("https://cdn.example/a.mp4") },{ caller -> acceptedPlaybackUrl("https://cdn.example/a.mp4", caller = caller) })
        fallback(
            "pluginRepo.cacheQuery",
            wrongObject,
            { pluginCacheQueryLegacy("raw", " hot ") },{ caller -> pluginCacheQuery("raw", " hot ", caller = caller) })
        fallback(
            "pluginRepo.cacheVod",
            wrongObject,
            { pluginCacheVodLegacy("v1", "post") },{ caller -> pluginCacheVod("v1", "post", caller = caller) })
        fallback(
            "pluginRepo.jsonQuote",
            wrongObject,
            { pluginJsonQuoteLegacy("a\"b\\n") },{ caller -> pluginJsonQuote("a\"b\\n", caller = caller) })
        fallback(
            "pluginRepo.splitLines",
            wrongObject,
            { pluginSplitLinesLegacy(" a \nb ") },{ caller -> pluginSplitLines(" a \nb ", caller = caller) })
        fallback(
            "libraryRepository.dedupe",
            wrongObject,
            { libraryDedupeRowsLegacy(refreshClips) },{ caller -> libraryDedupeRows(refreshClips, caller = caller) })
        fallback(
            "libraryRepository.sideShelf",
            wrongObject,
            { librarySideShelfLegacy("plugin") },{ caller -> librarySideShelf("plugin", caller = caller) })
        fallback(
            "libraryRepository.preferredCatalogId",
            wrongObject,
            { libraryPreferredCatalogIdLegacy(listOf(refreshCatalog)) },{ caller -> libraryPreferredCatalogId(listOf(refreshCatalog), caller = caller) })
        fallback(
            "cmsUrls.host",
            wrongObject,
            { CmsUrls.hostLegacy("https://Example.com/a") },
            { caller -> CmsUrls.host("https://Example.com/a", caller) },
        )
        fallback(
            "cmsUrls.origin",
            wrongObject,
            { CmsUrls.originLegacy("https://Example.com/a") },
            { caller -> CmsUrls.origin("https://Example.com/a", caller) },
        )
        fallback(
            "cmsUrls.resolveCover",
            wrongObject,
            { CmsUrls.resolveCoverLegacy("https://Example.com/a", "/x.jpg") },
            { caller -> CmsUrls.resolveCover("https://Example.com/a", "/x.jpg", caller) },
        )
        fallback(
            "cmsUrls.blockedHost",
            wrongObject,
            { CmsUrls.blockedHostLegacy("127.0.0.1") },
            { caller -> CmsUrls.blockedHost("127.0.0.1", caller) },
        )
        fallback(
            "cmsUrls.classifyApi",
            wrongObject,
            { CmsUrls.classifyApiLegacy("https://example.com/a") },
            { caller -> CmsUrls.classifyApi("https://example.com/a", caller) },
        )
        fallback(
            "cmsUrls.normalizeListUrl",
            wrongObject,
            { CmsUrls.normalizeListUrlLegacy("example.com/a") },
            { caller -> CmsUrls.normalizeListUrl("example.com/a", caller) },
        )
        val proxySelected = listOf(java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress("127.0.0.1", 7890)))
        fallback(
            "cmsProxy.decide",
            wrongObject,
            { CmsProxy.decideLegacy(false, "", 1080, "", 80, "", 443, proxySelected) },
            { caller -> CmsProxy.decide(false, "", 1080, "", 80, "", 443, proxySelected, caller) },
        )
    }

    @Test
    fun orchestrationValidNativeResultsDoNotTriggerShapeFallback() {
        val before = HostBusinessNative.shapeFallbackCount()
        try {
            val video = TelegramVideoMessage(
                chatId = -1005L, messageId = 7L, dateUnix = 1_700_000_000L, caption = "v",
                width = 1280, height = 720, durationSec = 12, mime = "video/mp4", albumId = 0L,
                protectedContent = false, username = "demo",
            )
            TelegramCatalog.document("演示", "demo", -1005L, listOf(video))
            TelegramCatalog.coverMediaKey(listOf(video))
            TelegramCatalog.refreshTarget("@demo", -1005L)
            TelegramCatalog.summarize("演示", 1, 0, true)
            val keys = listOf(TelegramRef.mediaKey(-1005L, 1L), TelegramRef.mediaKey(-1005L, 2L))
            TelegramThumbPlan.ordered(keys, emptyList())
            TelegramThumbPlan.stillSlots(true, false)
            TelegramThumbPlan.batches(keys, TelegramRef::parseMediaKey)
            TelegramThumbPlan.victims(listOf(TelegramThumbPlan.Cached("old", 50, 1L)), 10, emptySet())
            TelegramThumbPlan.simulate(18, 6, TelegramThumbPlan.Schedule(1, 5, 100, true), 5, 10)
            val drafts = listOf(
                PikPakVariantDraft(null, "原文件", 1920, 1080, original = true),
                PikPakVariantDraft("m720", "720P", 1280, 720, bitRate = 1_000_000),
            )
            val node = PikPakNode(
                id = "file-1", name = "clip.mkv", folder = false, hash = "ABCDEF",
                thumbnail = "https://cdn.example/thumb", durationSec = 12, width = 1920, height = 1080,
                variants = drafts,
            )
            PikPakCatalog.document("片子", "u", "f", "p", listOf(node))
            val options = PikPakQualities.fromDrafts(drafts)
            PikPakQualities.select(options, QualityTier(QualityTier.SIDE, 720))
            PikPakQualities.shown(options, QualityTier.HIGHEST, null)
            PikPakQualities.asVariants("g", "f", options)
            PikPakQualities.compact(options[0])
            PikPakQualities.playingLabel(options[0])
            PikPakQualities.stripOriginalResolution("原文件 1080P")
            val refreshCatalog = CatalogEntity(
                id = "c", name = "目录", sourceKind = "imported", fileName = "a.json", storedPath = "",
                importedAt = 0L, clipCount = 0, playableCount = 0,
            )
            val refreshClips = listOf(
                ClipEntity(
                    catalogId = "c", itemKey = "k", postId = "p", mediaKey = "m", account = "a",
                    postUrl = "", caption = "", createdAtShanghai = "", createdAtEpochMs = 10L,
                    possiblySensitive = false, mediaType = "video", durationMs = 0L, durationLabel = "",
                    width = 0, height = 0, previewImageUrl = "", mp4Url = "https://cdn.example/a.mp4",
                    bitRate = 0, sortIndex = 0,
                ),
            )
            CatalogRefresh.writeFor(refreshClips, refreshClips, true, RefreshKind.Updated)
            CatalogRefresh.rowAfter(refreshCatalog, refreshClips, 99L)
            CatalogRefresh.note(BatchProgress(), RefreshKind.Updated)
            CmsCachePolicy.isFresh(100L, 50L, 60L, true)
            CmsCachePolicy.overflowIds(listOf("a", "b", "c"), 2)
            cmsBrowsePlanData("动作", 2)
            cmsSearchPlanData(" 词 ", 2)
            IdempotentRetry.retriable(CmsError.Protocol("x"))
            acceptedPlaybackUrl("https://cdn.example/a.mp4")
            pluginCacheQuery("raw", " hot ")
            pluginCacheVod("v1", "post")
            pluginJsonQuote("a\"b\\n")
            pluginSplitLines(" a \nb ")
            libraryDedupeRows(refreshClips)
            librarySideShelf("plugin")
            libraryPreferredCatalogId(listOf(refreshCatalog))
            CmsUrls.host("https://Example.com/a")
            CmsUrls.origin("https://Example.com/a")
            CmsUrls.resolveCover("https://Example.com/a", "/x.jpg")
            CmsUrls.blockedHost("127.0.0.1")
            CmsUrls.classifyApi("https://example.com/a")
            CmsUrls.normalizeListUrl("example.com/a")
            CmsProxy.decide(
                false, "", 1080, "http.prop", 8080, "", 443,
                listOf(java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress("127.0.0.1", 7890))),
            )
        } finally {
            // no persistent state changed by these pure calls
        }
        assertEquals("valid orchestration native results must not trigger shape fallback", before, HostBusinessNative.shapeFallbackCount())
    }

    private fun assertInlineRegistrationFallback() {
        PluginInlinePlaylists.clear()
        val legacy = PluginInlinePlaylists.registerLegacy("demo", "#EXTM3U\nseg.ts\n", "https://cdn.example/play/")
        val legacySnapshot = normalizedSnapshot()
        PluginInlinePlaylists.clear()
        val before = HostBusinessNative.shapeFallbackCount()
        try {
            val caller = testCaller(
                "pluginInline.register",
                JsonObject(mapOf("url" to JsonPrimitive(""), "entries" to JsonObject(emptyMap()))),
            )
            val actual = PluginInlinePlaylists.register(
                "demo",
                "#EXTM3U\nseg.ts\n",
                "https://cdn.example/play/",
                caller = caller,
            )
            assertEquals(normalize(legacy), normalize(actual))
            assertEquals(legacySnapshot, normalizedSnapshot())
            assertTrue("expected shape fallback for pluginInline.register", HostBusinessNative.shapeFallbackCount() > before)
        } finally {
            PluginInlinePlaylists.clear()
        }
    }

    private fun normalizedSnapshot(): Map<String, String> =
        PluginInlinePlaylists.snapshot().mapKeys { normalize(it.key) }
            .mapValues { normalize(String(it.value.body, Charsets.UTF_8)) + "|" + it.value.contentType }
            .toSortedMap()

    private fun normalize(value: String): String = scopeRegex.replace(value, "<SCOPE>")

    private fun testCaller(op: String, wrong: JsonElement): HostBusinessCaller =
        HostBusinessCaller { calledOp, payload ->
            if (calledOp == op) HostBusinessResult.Success(wrong) else HostBusinessNative.call(calledOp, payload)
        }

    private fun <T> fallback(
        op: String,
        wrong: JsonElement,
        legacy: () -> T,
        actual: (HostBusinessCaller) -> T,
    ) {
        val before = HostBusinessNative.shapeFallbackCount()
        val caller = testCaller(op, wrong)
        val expected = outcome(legacy)
        val observed = outcome { actual(caller) }
        assertEquals("wrong shape for $op must equal legacy result", expected, observed)
        assertTrue("wrong shape for $op must request fallback", HostBusinessNative.shapeFallbackCount() > before)
    }

    private fun outcome(block: () -> Any?): String {
        return try {
            "OK:" + block()
        } catch (error: Throwable) {
            "ERR:" + error.javaClass.name + ":" + error.message
        }
    }
}
