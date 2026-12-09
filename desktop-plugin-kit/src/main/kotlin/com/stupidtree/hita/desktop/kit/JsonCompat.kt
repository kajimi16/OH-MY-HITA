package com.stupidtree.hita.desktop.kit

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * 容错型 Gson JSON 读取扩展，统一处理 BOM、空白、字符串数字与缺失字段。
 */
object JsonCompat {

    fun parseElement(raw: String): JsonElement? {
        val cleaned = raw.removePrefix("\uFEFF").trim()
        if (cleaned.isEmpty()) return null
        return runCatching { JsonParser.parseString(cleaned) }.getOrNull()
    }

    fun parseObject(raw: String): JsonObject? =
        parseElement(raw)?.takeIf { it.isJsonObject }?.asJsonObject

    fun parseArray(raw: String): JsonArray? =
        parseElement(raw)?.takeIf { it.isJsonArray }?.asJsonArray
}

fun JsonObject.optString(key: String): String? {
    val elem = get(key) ?: return null
    if (elem.isJsonNull || !elem.isJsonPrimitive) return null
    return runCatching { elem.asString }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
}

fun JsonObject.optStringFirst(vararg keys: String): String? {
    for (key in keys) {
        optString(key)?.let { return it }
    }
    return null
}

fun JsonObject.optInt(key: String, default: Int = 0): Int =
    optIntOrNull(key) ?: default

fun JsonObject.optIntOrNull(key: String): Int? {
    val elem = get(key) ?: return null
    if (elem.isJsonNull || !elem.isJsonPrimitive) return null
    val prim = elem.asJsonPrimitive
    if (prim.isNumber) return runCatching { prim.asInt }.getOrNull()
    if (prim.isString) return prim.asString.trim().toIntOrNull()
    return null
}

fun JsonObject.optLong(key: String, default: Long = 0L): Long =
    optLongOrNull(key) ?: default

fun JsonObject.optLongOrNull(key: String): Long? {
    val elem = get(key) ?: return null
    if (elem.isJsonNull || !elem.isJsonPrimitive) return null
    val prim = elem.asJsonPrimitive
    if (prim.isNumber) return runCatching { prim.asLong }.getOrNull()
    if (prim.isString) return prim.asString.trim().toLongOrNull()
    return null
}

fun JsonObject.optBoolean(key: String, default: Boolean = false): Boolean {
    val elem = get(key) ?: return default
    if (elem.isJsonNull || !elem.isJsonPrimitive) return default
    val prim = elem.asJsonPrimitive
    if (prim.isBoolean) return prim.asBoolean
    if (prim.isNumber) return runCatching { prim.asInt != 0 }.getOrDefault(default)
    val raw = runCatching { prim.asString.trim() }.getOrNull() ?: return default
    return when {
        raw.equals("true", ignoreCase = true) || raw == "1" -> true
        raw.equals("false", ignoreCase = true) || raw == "0" -> false
        else -> default
    }
}

fun JsonObject.optArray(key: String): JsonArray? {
    val elem = get(key) ?: return null
    return if (elem.isJsonArray) elem.asJsonArray else null
}

fun JsonObject.optObject(key: String): JsonObject? {
    val elem = get(key) ?: return null
    return if (elem.isJsonObject) elem.asJsonObject else null
}
