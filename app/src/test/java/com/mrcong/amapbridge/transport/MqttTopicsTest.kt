package com.mrcong.amapbridge.transport

import com.mrcong.amapbridge.protocol.ProtocolV1
import com.mrcong.amapbridge.transport.mqtt.MqttTopics
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MqttTopicsTest {
    @Test
    fun defaultDeviceIdUsesAndroidIdPrefix() {
        assertEquals("abcd1234", MqttTopics.normalizeDeviceId("", "ABCD1234ef"))
        assertEquals("amapbridge/abcd1234", MqttTopics.resolvePrefix("", "", "ABCD1234ef"))
        assertEquals("amapbridge/abcd1234", MqttTopics.resolvePrefix("   ", "", "ABCD1234ef"))
    }

    @Test
    fun deviceIdIsSanitized() {
        assertEquals("mycar1", MqttTopics.normalizeDeviceId("My Car! #1", "abcd1234"))
        assertEquals("car_01-x", MqttTopics.normalizeDeviceId(" car_01-X ", "abcd1234"))
        assertEquals("00000000", MqttTopics.normalizeDeviceId("", ""))
        assertTrue(MqttTopics.normalizeDeviceId("x".repeat(100), "abcd1234").length <= 32)
    }

    @Test
    fun customPrefixIsSanitized() {
        assertEquals("garage/car", MqttTopics.resolvePrefix("  /garage/+/car#/  ", "", "abcd1234"))
        assertEquals("amapbridge/abcd1234", MqttTopics.resolvePrefix("/", "", "abcd1234"))
        assertEquals("home/nav", MqttTopics.resolvePrefix("home//nav", "", "abcd1234"))
        assertEquals("amapbridge/phone01", MqttTopics.normalizePrefix("amapbridge/phone01", "abcd1234"))
    }

    @Test
    fun topicNames() {
        val prefix = "amapbridge/abcd1234"
        assertEquals("amapbridge/abcd1234/snapshot", MqttTopics.snapshotTopic(prefix))
        assertEquals("amapbridge/abcd1234/test", MqttTopics.testTopic(prefix))
        assertEquals("amapbridge/abcd1234/status", MqttTopics.statusTopic(prefix))
        assertEquals("amapbridge/abcd1234/raw", MqttTopics.rawTopic(prefix))
        assertEquals("amapbridge/abcd1234/ack", MqttTopics.ackTopic(prefix))
    }

    @Test
    fun clientIdIsAsciiAndBounded() {
        val id = MqttTopics.clientId("amapbridge/abcd1234", "12AB34")
        assertEquals("amapbridge-abcd1234-12ab34", id)
        val weird = MqttTopics.clientId("中文/车辆 1", "!!")
        assertTrue(weird.matches(Regex("[a-z0-9-]+")))
        assertEquals("amapbridge-1-0000", weird)
        assertTrue(MqttTopics.clientId("amapbridge/" + "a".repeat(80), "123456789").length <= 64)
    }

    @Test
    fun statusPayloads() {
        val online = JSONObject(String(MqttTopics.statusOnlinePayload(1766721600000L), Charsets.UTF_8))
        assertEquals(ProtocolV1.VERSION, online.getInt("v"))
        assertEquals("status", online.getString("type"))
        assertTrue(online.getBoolean("online"))
        assertEquals(1766721600000L, online.getLong("ts"))

        val offline = JSONObject(String(MqttTopics.STATUS_OFFLINE_PAYLOAD, Charsets.UTF_8))
        assertEquals(1, offline.getInt("v"))
        assertEquals("status", offline.getString("type"))
        assertFalse(offline.getBoolean("online"))
        assertFalse(offline.has("ts"))
    }

    @Test
    fun randomSuffixIsFourDigits() {
        val s = MqttTopics.randomSuffix()
        assertEquals(4, s.length)
        assertTrue(s.all { it.isDigit() })
    }
}
