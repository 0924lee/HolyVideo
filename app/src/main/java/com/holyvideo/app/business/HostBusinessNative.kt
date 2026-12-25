package com.holyvideo.app.business

import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Outcome of one coarse-grained Rust host-business call. */
sealed interface HostBusinessResult {
    data class Success(val data: JsonElement) : HostBusinessResult
    data class Failure(val kind: String, val message: String) : HostBusinessResult
    data object Unavailable : HostBusinessResult
}

/**
 * Strategy parameter for one host-business call. Production passes the immutable
 * [HostBusinessNative] singleton; tests pass a pure caller that returns a crafted
 * result for one op and delegates the rest to production. No mutable global hook
 * exists on the production call path.
 */
fun interface HostBusinessCaller {
    fun call(op: String, payload: JsonObject): HostBusinessResult
}

/**
 * Bridge to the independent host-business Rust crate (libhost_business.so).
 * Loading failures and native/fallback failures are reported as [HostBusinessResult.Unavailable]
 * so every caller can fall back to the unchanged Kotlin implementation.
 */
internal object HostBusinessNative : HostBusinessCaller {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val loaded = AtomicBoolean(false)
    private val shapeFallbacks = AtomicInteger(0)
    @Volatile private var attempted = false
    @Volatile var lastError: String? = null
        private set

    fun isAvailable(): Boolean = load()

    internal fun noteShapeFallback() {
        shapeFallbacks.incrementAndGet()
    }

    internal fun shapeFallbackCount(): Int = shapeFallbacks.get()

    private fun load(): Boolean {
        if (loaded.get()) return true
        if (attempted) return false
        synchronized(this) {
            if (loaded.get()) return true
            if (attempted) return false
            attempted = true
            val configured = System.getProperty("hv.business.path").orEmpty().trim()
            val located = configured.ifBlank { locateTestLibrary()?.absolutePath.orEmpty() }
            try {
                if (located.isNotBlank()) System.load(located) else System.loadLibrary("host_business")
                loaded.set(true)
                lastError = null
            } catch (error: UnsatisfiedLinkError) {
                loaded.set(false)
                lastError = error.message ?: "host_business load failed"
            } catch (error: SecurityException) {
                loaded.set(false)
                lastError = error.message ?: "host_business load denied"
            }
        }
        return loaded.get()
    }

    private fun locateTestLibrary(): File? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        val candidates = listOf(
            "app/build/host-business/linux-x86_64/libhost_business.so",
            "build/host-business/linux-x86_64/libhost_business.so",
            "app/src/test/resources/natives/linux-x86_64/libhost_business.so",
        )
        repeat(6) {
            val current = dir ?: return@repeat
            for (candidate in candidates) {
                val found = File(current, candidate)
                if (found.isFile) return found
            }
            dir = current.parentFile
        }
        return null
    }

    override fun call(op: String, payload: JsonObject): HostBusinessResult {
        if (!load()) return HostBusinessResult.Unavailable
        return try {
            val raw = nativeCall(op, payload.toString()) ?: run {
                lastError = "native call returned null for $op"
                return HostBusinessResult.Unavailable
            }
            val root = json.parseToJsonElement(raw).jsonObject
            val okElement = root["ok"] as? JsonPrimitive
            if (okElement == null || okElement is JsonNull || okElement.isString || okElement.booleanOrNull == null) {
                lastError = "malformed host_business envelope for $op"
                return HostBusinessResult.Unavailable
            }
            if (okElement.booleanOrNull == true) {
                if (!root.containsKey("data")) {
                    lastError = "host_business Success without data for $op"
                    return HostBusinessResult.Unavailable
                }
                HostBusinessResult.Success(root["data"] ?: JsonNull)
            } else {
                val kindElement = root["kind"] as? JsonPrimitive
                val messageElement = root["message"] as? JsonPrimitive
                if (kindElement == null || kindElement is JsonNull || !kindElement.isString ||
                    messageElement == null || messageElement is JsonNull || !messageElement.isString
                ) {
                    lastError = "malformed host_business failure envelope for $op"
                    return HostBusinessResult.Unavailable
                }
                val kind = kindElement.content
                val message = messageElement.content
                if (kind == "native" || kind == "fallback") {
                    lastError = message.ifBlank { "host_business fallback requested" }
                    HostBusinessResult.Unavailable
                } else {
                    HostBusinessResult.Failure(kind, message)
                }
            }
        } catch (error: Throwable) {
            lastError = error.message ?: error.javaClass.simpleName
            HostBusinessResult.Unavailable
        }
    }

    /**
     * Whole-buffer cover decrypt. Returns null when the native library is unavailable
     * or the native call failed outside a business error; callers then use the Kotlin path.
     */
    fun decryptCover(bytes: ByteArray, algorithm: String, key: String, iv: String): ByteArray? {
        if (!load()) return null
        return try {
            nativeDecryptCover(bytes, algorithm, key, iv)
        } catch (error: IllegalArgumentException) {
            throw HostBusinessNativeException(error.message ?: "封面没有解开。")
        } catch (error: UnsatisfiedLinkError) {
            lastError = error.message
            null
        }
    }

    @JvmStatic
    private external fun nativeCall(op: String, payloadJson: String): String?

    @JvmStatic
    private external fun nativeDecryptCover(
        encrypted: ByteArray,
        algorithm: String,
        key: String,
        iv: String,
    ): ByteArray?
}

internal class HostBusinessNativeException(message: String) : RuntimeException(message)
