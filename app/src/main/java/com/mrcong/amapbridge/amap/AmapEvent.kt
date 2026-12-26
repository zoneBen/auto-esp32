package com.mrcong.amapbridge.amap

data class TypedExtra(val key: String, val value: String, val type: String)

data class AmapEvent(
    val ts: Long,
    val action: String,
    val keyType: Int,
    val extras: Map<String, Any?>,
) {
    val typed: ExtraMap by lazy(LazyThreadSafetyMode.NONE) { ExtraMap(extras) }

    fun typedExtras(): List<TypedExtra> = extras.keys.sorted().map { k ->
        val v = extras[k]
        TypedExtra(k, valueToString(v), typeName(v))
    }

    companion object {
        fun typeName(v: Any?): String = when (v) {
            null -> "null"
            is Int -> "int"
            is Long -> "long"
            is Short -> "short"
            is Byte -> "byte"
            is Float -> "float"
            is Double -> "double"
            is Boolean -> "boolean"
            is String -> "String"
            is CharSequence -> "CharSequence"
            is IntArray -> "int[]"
            is LongArray -> "long[]"
            is FloatArray -> "float[]"
            is DoubleArray -> "double[]"
            is BooleanArray -> "boolean[]"
            is ByteArray -> "byte[]"
            is Array<*> -> "Array"
            is Collection<*> -> "Collection"
            else -> v.javaClass.simpleName
        }

        fun valueToString(v: Any?): String = when (v) {
            null -> "null"
            is IntArray -> v.contentToString()
            is LongArray -> v.contentToString()
            is FloatArray -> v.contentToString()
            is DoubleArray -> v.contentToString()
            is BooleanArray -> v.contentToString()
            is ByteArray -> v.contentToString()
            is Array<*> -> v.contentToString()
            else -> v.toString()
        }
    }
}

/** 对高德广播 extras 的类型安全读取（纯 Kotlin，可在 JVM 单测中直接构造）。 */
class ExtraMap(private val map: Map<String, Any?>) {
    fun has(key: String): Boolean = map.containsKey(key) && map[key] != null
    fun raw(key: String): Any? = map[key]

    fun string(key: String): String? = when (val v = map[key]) {
        null -> null
        is String -> v.takeIf { it.isNotEmpty() }
        else -> v.toString().takeIf { it.isNotEmpty() }
    }

    fun int(key: String): Int? = when (val v = map[key]) {
        is Int -> v
        is Long -> v.toInt()
        is Short -> v.toInt()
        is Byte -> v.toInt()
        is Float -> v.toInt()
        is Double -> v.toInt()
        is Boolean -> if (v) 1 else 0
        is String -> v.trim().toIntOrNull() ?: v.trim().toDoubleOrNull()?.toInt()
        else -> null
    }

    fun long(key: String): Long? = when (val v = map[key]) {
        is Number -> v.toLong()
        is String -> v.trim().toLongOrNull()
        else -> null
    }

    fun double(key: String): Double? = when (val v = map[key]) {
        is Number -> v.toDouble()
        is String -> v.trim().toDoubleOrNull()
        else -> null
    }

    fun bool(key: String): Boolean? = when (val v = map[key]) {
        is Boolean -> v
        is Number -> v.toInt() != 0
        is String -> v.equals("true", ignoreCase = true) || v == "1"
        else -> null
    }

    fun keys(): Set<String> = map.keys
}
