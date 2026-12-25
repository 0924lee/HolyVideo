package com.holyvideo.app.business

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * The native side returned a Success envelope whose data does not match the
 * agreed DTO shape. Callers treat this as an unavailable native result and run
 * the unchanged Kotlin legacy implementation instead of trusting a partial or
 * defaulted value.
 */
internal class HostBusinessShapeException(message: String) : RuntimeException(message)

internal fun invalidShape(what: String): Nothing =
    throw HostBusinessShapeException("原生业务结果形状不符合约定：$what")

private fun shapeError(what: String): Nothing = invalidShape(what)

internal fun expectJsonObject(el: JsonElement?, what: String): JsonObject =
    el as? JsonObject ?: shapeError("$what 应为对象")

internal fun expectJsonArray(el: JsonElement?, what: String): JsonArray =
    el as? JsonArray ?: shapeError("$what 应为数组")

internal fun expectStringValue(el: JsonElement?, what: String): String {
    if (el is JsonPrimitive && el !is JsonNull && el.isString) return el.content
    shapeError("$what 应为字符串")
}

internal fun expectBooleanValue(el: JsonElement?, what: String): Boolean {
    if (el is JsonPrimitive && el !is JsonNull && !el.isString) {
        return el.booleanOrNull ?: shapeError("$what 应为布尔值")
    }
    shapeError("$what 应为布尔值")
}

internal fun expectIntValue(el: JsonElement?, what: String): Int {
    if (el is JsonPrimitive && el !is JsonNull && !el.isString) {
        return el.intOrNull ?: shapeError("$what 应为整数")
    }
    shapeError("$what 应为整数")
}

internal fun expectLongValue(el: JsonElement?, what: String): Long {
    if (el is JsonPrimitive && el !is JsonNull && !el.isString) {
        return el.longOrNull ?: shapeError("$what 应为整数")
    }
    shapeError("$what 应为整数")
}

internal fun expectStringList(el: JsonElement?, what: String): List<String> =
    expectJsonArray(el, what).mapIndexed { index, item ->
        expectStringValue(item, "$what[$index]")
    }

internal fun expectByteList(el: JsonElement?, what: String): ByteArray =
    expectJsonArray(el, what).mapIndexed { index, item ->
        val value = expectIntValue(item, "$what[$index]")
        if (value !in 0..255) shapeError("$what[$index] 应为字节")
        value.toByte()
    }.toByteArray()

internal fun requiredField(obj: JsonObject, key: String, what: String): JsonElement =
    obj[key] ?: shapeError("$what.$key 缺失")

internal fun objString(obj: JsonObject, key: String, what: String): String =
    expectStringValue(requiredField(obj, key, what), "$what.$key")

internal fun objOptString(obj: JsonObject, key: String, what: String): String? {
    val value = requiredField(obj, key, what)
    if (value is JsonNull) return null
    return expectStringValue(value, "$what.$key")
}

internal fun objBool(obj: JsonObject, key: String, what: String): Boolean =
    expectBooleanValue(requiredField(obj, key, what), "$what.$key")

internal fun objInt(obj: JsonObject, key: String, what: String): Int =
    expectIntValue(requiredField(obj, key, what), "$what.$key")

internal fun objLong(obj: JsonObject, key: String, what: String): Long =
    expectLongValue(requiredField(obj, key, what), "$what.$key")

internal fun objOptInt(obj: JsonObject, key: String, what: String): Int? {
    val value = requiredField(obj, key, what)
    if (value is JsonNull) return null
    return expectIntValue(value, "$what.$key")
}

internal fun objStringList(obj: JsonObject, key: String, what: String): List<String> =
    expectStringList(requiredField(obj, key, what), "$what.$key")

internal fun objObject(obj: JsonObject, key: String, what: String): JsonObject =
    expectJsonObject(requiredField(obj, key, what), "$what.$key")

internal fun objOptObject(obj: JsonObject, key: String, what: String): JsonObject? {
    val value = requiredField(obj, key, what)
    if (value is JsonNull) return null
    return expectJsonObject(value, "$what.$key")
}

/**
 * Maps one native Success payload. Any shape exception (or mapping exception on
 * malformed data) fails the Result so the caller can continue into its legacy
 * implementation.
 */
internal inline fun <T> HostBusinessResult.Success.strictMap(
    what: String,
    mapper: (JsonElement) -> T,
): Result<T> = try {
    Result.success(mapper(data))
} catch (error: RuntimeException) {
    val wrapped = if (error is HostBusinessShapeException) error
    else HostBusinessShapeException("$what 映射失败：${error.message ?: error.javaClass.simpleName}")
    HostBusinessNative.noteShapeFallback(wrapped.message ?: what)
    Result.failure(wrapped)
}
