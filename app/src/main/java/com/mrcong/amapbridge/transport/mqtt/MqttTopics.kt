package com.mrcong.amapbridge.transport.mqtt

import com.mrcong.amapbridge.protocol.ProtocolV1
import org.json.JSONObject

/** MQTT 主题、clientId 与状态载荷的构造/规范化（纯 Kotlin，便于单测）。 */
object MqttTopics {
    private val NON_DEVICE = Regex("[^a-z0-9_-]")
    private val NON_CLIENT_CHARS = Regex("[^a-z0-9_-]")
    private val NON_SUFFIX = Regex("[^a-z0-9]")

    /** deviceId：默认 Android ID 前 8 位；自定义值仅保留 [a-z0-9_-]，最长 32。 */
    fun normalizeDeviceId(raw: String, androidIdShort: String): String {
        val cleaned = raw.trim().lowercase().replace(NON_DEVICE, "").take(32)
        if (cleaned.isNotEmpty()) return cleaned
        val fallback = androidIdShort.lowercase().replace(NON_DEVICE, "").take(8)
        return fallback.ifEmpty { "00000000" }
    }

    /** 主题前缀：去除通配符与多余斜杠；为空则默认 `amapbridge/<deviceId>`。 */
    fun normalizePrefix(rawPrefix: String, deviceId: String): String {
        var p = rawPrefix.trim()
            .replace("#", "")
            .replace("+", "")
            .replace(Regex("\\s+"), "-")
        p = p.trim('/').replace(Regex("/+"), "/")
        if (p.isEmpty()) return "amapbridge/$deviceId"
        return p.take(128).trimEnd('/').ifEmpty { "amapbridge/$deviceId" }
    }

    fun resolvePrefix(topicPrefix: String, deviceIdRaw: String, androidIdShort: String): String {
        val deviceId = normalizeDeviceId(deviceIdRaw, androidIdShort)
        return normalizePrefix(topicPrefix, deviceId)
    }

    fun snapshotTopic(prefix: String): String = "$prefix/snapshot"
    fun testTopic(prefix: String): String = "$prefix/test"
    fun statusTopic(prefix: String): String = "$prefix/status"
    fun rawTopic(prefix: String): String = "$prefix/raw"
    fun ackTopic(prefix: String): String = "$prefix/ack"

    /** clientId 仅用 ASCII：`amapbridge-<prefix 最后一段>-<suffix>`，总长 ≤ 64。 */
    fun clientId(prefix: String, suffix: String): String {
        val tail = prefix.substringAfterLast('/').lowercase().replace(NON_CLIENT_CHARS, "").take(20).ifEmpty { "device" }
        val s = suffix.lowercase().replace(NON_SUFFIX, "").take(8).ifEmpty { "0000" }
        return "amapbridge-$tail-$s".take(64)
    }

    fun randomSuffix(): String = (1000..9999).random().toString()

    fun statusOnlinePayload(ts: Long): ByteArray = JSONObject()
        .put("v", ProtocolV1.VERSION)
        .put("type", ProtocolV1.TYPE_STATUS)
        .put("online", true)
        .put("ts", ts)
        .toString()
        .toByteArray(Charsets.UTF_8)

    /** 遗嘱（LWT）载荷：`{"v":1,"type":"status","online":false}`。 */
    val STATUS_OFFLINE_PAYLOAD: ByteArray =
        """{"v":${ProtocolV1.VERSION},"type":"status","online":false}""".toByteArray(Charsets.UTF_8)
}
