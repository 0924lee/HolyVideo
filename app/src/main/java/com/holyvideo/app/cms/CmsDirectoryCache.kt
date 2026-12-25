package com.holyvideo.app.cms

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.cmsAuthorDirectoryJson
import com.holyvideo.app.business.cmsTagDirectoryJson
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.business.toCmsAuthorDirectoryOrNull
import com.holyvideo.app.business.toCmsTagDirectoryOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import com.holyvideo.app.business.HostBusinessCaller

/** Compact cache body for directory screens. Plugin payloads stay in their own rows. */
internal object CmsDirectoryCache {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun writeTags(directory: CmsTagDirectory, caller: HostBusinessCaller = HostBusinessNative): String {
        if (caller === HostBusinessNative) return writeTagsLegacy(directory)
        when (val result = caller.call("cmsDirectoryCache.writeTags", buildJsonObject {
            put("directory", cmsTagDirectoryJson(directory))
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsDirectoryCache.writeTags") {
                    expectStringValue(it, "cmsDirectoryCache.writeTags")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return writeTagsLegacy(directory)
    }

    internal fun writeTagsLegacy(directory: CmsTagDirectory): String {
        return buildJsonObject {
            put("total", directory.total ?: -1)
            put("groupCount", directory.groupCount ?: -1)
            put("missing", directory.missing)
            put(
                "groups",
                buildJsonArray {
                    directory.groups.forEach { group ->
                        add(
                            buildJsonObject {
                                put("title", group.title)
                                put(
                                    "tags",
                                    buildJsonArray {
                                        group.tags.forEach { chip ->
                                            add(
                                                buildJsonObject {
                                                    put("name", chip.name)
                                                    put("heat", chip.heat.orEmpty())
                                                },
                                            )
                                        }
                                    },
                                )
                            },
                        )
                    }
                },
            )
        }.toString()
    }

    fun readTags(payload: String, caller: HostBusinessCaller = HostBusinessNative): CmsTagDirectory? {
        when (val result = caller.call("cmsDirectoryCache.readTags", buildJsonObject { put("payload", payload) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsDirectoryCache.readTags") { toCmsTagDirectoryOrNull(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return readTagsLegacy(payload)
    }

    internal fun readTagsLegacy(payload: String): CmsTagDirectory? {
        val root = json.parseToJsonElement(payload) as? JsonObject ?: return null
        val groups = (root["groups"] as? JsonArray)?.mapNotNull { element ->
            val group = element as? JsonObject ?: return@mapNotNull null
            val title = text(group, "title")
            val tags = (group["tags"] as? JsonArray)?.mapNotNull { chip ->
                val row = chip as? JsonObject ?: return@mapNotNull null
                val name = text(row, "name")
                if (name.isBlank()) null else CmsTagChip(name, text(row, "heat").ifBlank { null })
            }.orEmpty()
            CmsTagGroup(title, tags)
        }.orEmpty()
        return CmsTagDirectory(
            groups = groups,
            total = number(root, "total"),
            groupCount = number(root, "groupCount"),
            missing = (root["missing"] as? JsonPrimitive)?.booleanOrNull == true,
        )
    }

    fun writeAuthors(directory: CmsAuthorDirectory, caller: HostBusinessCaller = HostBusinessNative): String {
        if (caller === HostBusinessNative) return writeAuthorsLegacy(directory)
        when (val result = caller.call("cmsDirectoryCache.writeAuthors", buildJsonObject {
            put("directory", cmsAuthorDirectoryJson(directory))
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsDirectoryCache.writeAuthors") {
                    expectStringValue(it, "cmsDirectoryCache.writeAuthors")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return writeAuthorsLegacy(directory)
    }

    internal fun writeAuthorsLegacy(directory: CmsAuthorDirectory): String {
        return buildJsonObject {
            put("total", directory.total ?: -1)
            put("missing", directory.missing)
            put("pages", directory.pages)
            put(
                "people",
                buildJsonArray {
                    directory.people.forEach { person ->
                        add(
                            buildJsonObject {
                                put("id", person.id)
                                put("name", person.name)
                                put("fans", person.fans.orEmpty())
                                put("group", person.group.orEmpty())
                                put("username", person.username)
                                put("avatar", person.avatar)
                                put("works", person.works.orEmpty())
                                put("bio", person.bio)
                            },
                        )
                    }
                },
            )
        }.toString()
    }

    fun readAuthors(payload: String, caller: HostBusinessCaller = HostBusinessNative): CmsAuthorDirectory? {
        when (val result = caller.call("cmsDirectoryCache.readAuthors", buildJsonObject { put("payload", payload) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsDirectoryCache.readAuthors") { toCmsAuthorDirectoryOrNull(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return readAuthorsLegacy(payload)
    }

    internal fun readAuthorsLegacy(payload: String): CmsAuthorDirectory? {
        val root = json.parseToJsonElement(payload) as? JsonObject ?: return null
        val people = (root["people"] as? JsonArray)?.mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val name = text(row, "name")
            if (name.isBlank() && text(row, "id").isBlank()) return@mapNotNull null
            CmsAuthor(
                id = text(row, "id").ifBlank { name },
                name = name.ifBlank { text(row, "id") },
                fans = text(row, "fans").ifBlank { null },
                group = text(row, "group").ifBlank { null },
                username = text(row, "username"),
                avatar = text(row, "avatar"),
                works = text(row, "works").ifBlank { null },
                bio = text(row, "bio"),
            )
        }.orEmpty()
        return CmsAuthorDirectory(
            people = people,
            total = number(root, "total"),
            missing = (root["missing"] as? JsonPrimitive)?.booleanOrNull == true,
            pages = (root["pages"] as? JsonPrimitive)?.intOrNull?.coerceAtLeast(1) ?: 1,
            pending = false,
        )
    }

    private fun text(row: JsonObject, key: String): String {
        return (row[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
    }

    private fun number(row: JsonObject, key: String): Int? {
        val value = (row[key] as? JsonPrimitive)?.intOrNull ?: return null
        return value.takeIf { it >= 0 }
    }
}
