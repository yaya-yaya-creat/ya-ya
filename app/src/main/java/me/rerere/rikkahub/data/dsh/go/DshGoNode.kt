package me.rerere.rikkahub.data.dsh.go

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * 视图节点访问器。
 *
 * dsh-go 的视图树是纯 JSON，字段大量可选、类型宽松（数字可能是字符串、
 * 文本可能是 {zh,en} 双语对象）。用这些扩展把判空和类型兼容收在一处，
 * 渲染代码才不会被 ?. 和 runCatching 淹掉。
 */
internal fun JsonObject?.str(key: String): String {
    val el = this?.get(key) ?: return ""
    return when (el) {
        is JsonPrimitive -> el.contentOrNull.orEmpty()
        is JsonObject -> {
            // 双语对象：优先中文，退回英文，再退回第一个值
            el["zh"]?.let { return (it as? JsonPrimitive)?.contentOrNull.orEmpty() }
            el["en"]?.let { return (it as? JsonPrimitive)?.contentOrNull.orEmpty() }
            (el.values.firstOrNull() as? JsonPrimitive)?.contentOrNull.orEmpty()
        }
        else -> ""
    }
}

internal fun JsonObject?.int(key: String, def: Int = 0): Int {
    val el = this?.get(key) ?: return def
    return when (el) {
        is JsonPrimitive -> el.intOrNull ?: el.contentOrNull?.toDoubleOrNull()?.toInt() ?: def
        else -> def
    }
}

internal fun JsonObject?.float(key: String, def: Float = 0f): Float {
    val el = this?.get(key) ?: return def
    return when (el) {
        is JsonPrimitive -> el.contentOrNull?.toDoubleOrNull()?.toFloat() ?: def
        else -> def
    }
}

internal fun JsonObject?.bool(key: String, def: Boolean = false): Boolean {
    val el = this?.get(key) ?: return def
    return when (el) {
        is JsonPrimitive -> el.contentOrNull == "true" || el.contentOrNull == "1"
        else -> def
    }
}

internal fun JsonObject?.arr(key: String): List<JsonObject> {
    val el = this?.get(key) as? JsonArray ?: return emptyList()
    return el.mapNotNull { it as? JsonObject }
}

internal fun JsonObject?.obj(key: String): JsonObject? = this?.get(key) as? JsonObject

/** 子节点：children / items / content 都可能承载 */
internal fun JsonObject?.children(): List<JsonObject> {
    arr("children").let { if (it.isNotEmpty()) return it }
    arr("content").let { if (it.isNotEmpty()) return it }
    val single = obj("child")
    if (single != null) return listOf(single)
    return emptyList()
}

/** tone → 语义色 */
internal enum class DshTone { GOOD, WARN, BAD, INFO, MUTED, NONE }

internal fun JsonObject?.tone(): DshTone = when (this?.str("tone")?.lowercase()) {
    "good" -> DshTone.GOOD
    "warn" -> DshTone.WARN
    "bad" -> DshTone.BAD
    "info" -> DshTone.INFO
    "muted" -> DshTone.MUTED
    else -> DshTone.NONE
}
