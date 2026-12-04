package com.holyvideo.app.plugin

import java.util.concurrent.ConcurrentHashMap

internal data class MethodPayload(val method: String, val json: String)

/**
 * Remembers the method that last returned usable rows.
 * A later call asks only that method. An empty answer from it is kept, so a
 * string of empty results does not walk every alias again. A missing method,
 * or a manual refresh, probes the full list once more.
 */
internal class PluginMethodMemory {
    private val hits = ConcurrentHashMap<String, String>()

    fun recall(catalogId: String, slot: String): String? = hits[key(catalogId, slot)]

    fun remember(catalogId: String, slot: String, name: String) {
        if (catalogId.isBlank() || slot.isBlank() || name.isBlank()) return
        hits[key(catalogId, slot)] = name
    }

    fun forget(catalogId: String, slot: String) {
        hits.remove(key(catalogId, slot))
    }

    fun forgetAll(catalogId: String) {
        val prefix = "$catalogId\u0000"
        hits.keys.removeAll { it.startsWith(prefix) }
    }

    suspend fun <T : Any> resolve(
        catalogId: String,
        slot: String,
        methods: List<String>,
        force: Boolean,
        parse: (String) -> T,
        hasItems: (T) -> Boolean,
        call: suspend (String) -> PluginCall,
    ): MethodPayload? {
        if (force) forget(catalogId, slot)
        val known = recall(catalogId, slot)
        if (known != null && known in methods) {
            when (val result = call(known)) {
                is PluginCall.Missing -> forget(catalogId, slot)
                is PluginCall.Value -> return MethodPayload(known, result.json)
            }
        }
        var empty: MethodPayload? = null
        for (method in methods) {
            when (val result = call(method)) {
                is PluginCall.Missing -> continue
                is PluginCall.Value -> {
                    val parsed = parse(result.json)
                    if (hasItems(parsed)) {
                        remember(catalogId, slot, method)
                        return MethodPayload(method, result.json)
                    }
                    if (empty == null) empty = MethodPayload(method, result.json)
                }
            }
        }
        return empty
    }

    suspend fun <T : Any> resolveRank(
        catalogId: String,
        force: Boolean,
        methods: List<String>,
        kinds: List<String>,
        parse: (String) -> T,
        hasItems: (T) -> Boolean,
        call: suspend (method: String, kind: String) -> PluginCall,
    ): MethodPayload? {
        if (force) forget(catalogId, RANK)
        val known = recall(catalogId, RANK)
        val knownMethod = known?.substringBefore('\u0001').orEmpty()
        val knownKind = known?.substringAfter('\u0001', "").orEmpty()
        if (knownMethod in methods && knownKind in kinds) {
            when (val result = call(knownMethod, knownKind)) {
                is PluginCall.Missing -> forget(catalogId, RANK)
                is PluginCall.Value -> return MethodPayload(rankName(knownMethod, knownKind), result.json)
            }
        }
        var empty: MethodPayload? = null
        for (method in methods) {
            for (kind in kinds) {
                when (val result = call(method, kind)) {
                    is PluginCall.Missing -> break
                    is PluginCall.Value -> {
                        val parsed = parse(result.json)
                        if (hasItems(parsed)) {
                            remember(catalogId, RANK, rankName(method, kind))
                            return MethodPayload(rankName(method, kind), result.json)
                        }
                        if (empty == null) empty = MethodPayload(rankName(method, kind), result.json)
                    }
                }
            }
        }
        return empty
    }

    private fun key(catalogId: String, slot: String) = "$catalogId\u0000$slot"

    private fun rankName(method: String, kind: String) = "$method\u0001$kind"

    companion object {
        const val RANK = "rank"
    }
}
