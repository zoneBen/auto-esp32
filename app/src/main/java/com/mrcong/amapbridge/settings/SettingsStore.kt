package com.mrcong.amapbridge.settings

import android.content.Context
import android.provider.Settings
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mrcong.amapbridge.transport.TransportKind
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "amapbridge_settings")

object DeviceIdentity {
    /** Android ID 前 8 位小写十六进制，用作默认 MQTT deviceId / 主题前缀。 */
    fun androidIdShort(context: Context): String {
        val id = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()
        return id?.lowercase()?.take(8)?.takeIf { it.length == 8 } ?: "00000000"
    }
}

class SettingsStore private constructor(context: Context) {
    private val store = context.applicationContext.settingsDataStore

    val settings: Flow<AppSettings> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it.toAppSettings() }

    suspend fun save(settings: AppSettings) {
        store.edit { it.writeAppSettings(settings) }
    }

    companion object {
        @Volatile
        private var instance: SettingsStore? = null

        fun get(context: Context): SettingsStore =
            instance ?: synchronized(this) {
                instance ?: SettingsStore(context.applicationContext).also { instance = it }
            }
    }
}

private object K {
    val TRANSPORT_KIND = stringPreferencesKey("transport_kind")
    val UDP_HOST = stringPreferencesKey("udp_host")
    val UDP_PORT = intPreferencesKey("udp_port")
    val UDP_BROADCAST = booleanPreferencesKey("udp_broadcast")
    val BLE_DEVICE_ADDRESS = stringPreferencesKey("ble_device_address")
    val BLE_DEVICE_NAME = stringPreferencesKey("ble_device_name")
    val SPP_DEVICE_ADDRESS = stringPreferencesKey("spp_device_address")
    val SPP_DEVICE_NAME = stringPreferencesKey("spp_device_name")
    val MQTT_HOST = stringPreferencesKey("mqtt_host")
    val MQTT_PORT = intPreferencesKey("mqtt_port")
    val MQTT_TLS = booleanPreferencesKey("mqtt_tls")
    val MQTT_USER = stringPreferencesKey("mqtt_user")
    val MQTT_PASSWORD = stringPreferencesKey("mqtt_password")
    val MQTT_TOPIC_PREFIX = stringPreferencesKey("mqtt_topic_prefix")
    val MQTT_DEVICE_ID = stringPreferencesKey("mqtt_device_id")
    val MQTT_QOS = intPreferencesKey("mqtt_qos")
    val MQTT_RETAIN = booleanPreferencesKey("mqtt_retain")
    val HEARTBEAT_MS = intPreferencesKey("heartbeat_ms")
    val COALESCE_MS = intPreferencesKey("coalesce_ms")
    val INCLUDE_LOCATION = booleanPreferencesKey("include_location")
    val FILE_LOGGING = booleanPreferencesKey("file_logging")
    val AUTO_START_ON_BOOT = booleanPreferencesKey("auto_start_on_boot")
    val REQUEST_ON_START = booleanPreferencesKey("request_on_start")
    val RAW_PASSTHROUGH = booleanPreferencesKey("raw_passthrough")
    val UDP_LOOPBACK = booleanPreferencesKey("udp_loopback")
    val BLE_LOOPBACK = booleanPreferencesKey("ble_loopback")
    val SPP_LOOPBACK = booleanPreferencesKey("spp_loopback")
}

private fun Preferences.toAppSettings(): AppSettings {
    val d = AppSettings()
    return AppSettings(
        transportKind = this[K.TRANSPORT_KIND]?.let { n -> TransportKind.entries.firstOrNull { it.name == n } } ?: d.transportKind,
        udpHost = this[K.UDP_HOST] ?: d.udpHost,
        udpPort = this[K.UDP_PORT] ?: d.udpPort,
        udpBroadcast = this[K.UDP_BROADCAST] ?: d.udpBroadcast,
        bleDeviceAddress = this[K.BLE_DEVICE_ADDRESS] ?: d.bleDeviceAddress,
        bleDeviceName = this[K.BLE_DEVICE_NAME] ?: d.bleDeviceName,
        sppDeviceAddress = this[K.SPP_DEVICE_ADDRESS] ?: d.sppDeviceAddress,
        sppDeviceName = this[K.SPP_DEVICE_NAME] ?: d.sppDeviceName,
        mqttHost = this[K.MQTT_HOST] ?: d.mqttHost,
        mqttPort = this[K.MQTT_PORT] ?: d.mqttPort,
        mqttTls = this[K.MQTT_TLS] ?: d.mqttTls,
        mqttUser = this[K.MQTT_USER] ?: d.mqttUser,
        mqttPassword = this[K.MQTT_PASSWORD] ?: d.mqttPassword,
        mqttTopicPrefix = this[K.MQTT_TOPIC_PREFIX] ?: d.mqttTopicPrefix,
        mqttDeviceId = this[K.MQTT_DEVICE_ID] ?: d.mqttDeviceId,
        mqttQos = this[K.MQTT_QOS] ?: d.mqttQos,
        mqttRetain = this[K.MQTT_RETAIN] ?: d.mqttRetain,
        heartbeatMs = this[K.HEARTBEAT_MS] ?: d.heartbeatMs,
        coalesceMs = this[K.COALESCE_MS] ?: d.coalesceMs,
        includeLocation = this[K.INCLUDE_LOCATION] ?: d.includeLocation,
        fileLogging = this[K.FILE_LOGGING] ?: d.fileLogging,
        autoStartOnBoot = this[K.AUTO_START_ON_BOOT] ?: d.autoStartOnBoot,
        requestOnStart = this[K.REQUEST_ON_START] ?: d.requestOnStart,
        rawPassthrough = this[K.RAW_PASSTHROUGH] ?: d.rawPassthrough,
        udpLoopback = this[K.UDP_LOOPBACK] ?: d.udpLoopback,
        bleLoopback = this[K.BLE_LOOPBACK] ?: d.bleLoopback,
        sppLoopback = this[K.SPP_LOOPBACK] ?: d.sppLoopback,
    )
}

private fun MutablePreferences.writeAppSettings(s: AppSettings) {
    this[K.TRANSPORT_KIND] = s.transportKind.name
    this[K.UDP_HOST] = s.udpHost
    this[K.UDP_PORT] = s.udpPort
    this[K.UDP_BROADCAST] = s.udpBroadcast
    this[K.BLE_DEVICE_ADDRESS] = s.bleDeviceAddress
    this[K.BLE_DEVICE_NAME] = s.bleDeviceName
    this[K.SPP_DEVICE_ADDRESS] = s.sppDeviceAddress
    this[K.SPP_DEVICE_NAME] = s.sppDeviceName
    this[K.MQTT_HOST] = s.mqttHost
    this[K.MQTT_PORT] = s.mqttPort
    this[K.MQTT_TLS] = s.mqttTls
    this[K.MQTT_USER] = s.mqttUser
    this[K.MQTT_PASSWORD] = s.mqttPassword
    this[K.MQTT_TOPIC_PREFIX] = s.mqttTopicPrefix
    this[K.MQTT_DEVICE_ID] = s.mqttDeviceId
    this[K.MQTT_QOS] = s.mqttQos
    this[K.MQTT_RETAIN] = s.mqttRetain
    this[K.HEARTBEAT_MS] = s.heartbeatMs
    this[K.COALESCE_MS] = s.coalesceMs
    this[K.INCLUDE_LOCATION] = s.includeLocation
    this[K.FILE_LOGGING] = s.fileLogging
    this[K.AUTO_START_ON_BOOT] = s.autoStartOnBoot
    this[K.REQUEST_ON_START] = s.requestOnStart
    this[K.RAW_PASSTHROUGH] = s.rawPassthrough
    this[K.UDP_LOOPBACK] = s.udpLoopback
    this[K.BLE_LOOPBACK] = s.bleLoopback
    this[K.SPP_LOOPBACK] = s.sppLoopback
}
