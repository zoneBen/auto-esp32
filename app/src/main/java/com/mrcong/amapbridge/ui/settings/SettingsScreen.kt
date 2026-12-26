package com.mrcong.amapbridge.ui.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mrcong.amapbridge.log.EventLogStore
import com.mrcong.amapbridge.settings.AppSettings
import com.mrcong.amapbridge.settings.DeviceIdentity
import com.mrcong.amapbridge.settings.SettingsStore
import com.mrcong.amapbridge.transport.TransportKind
import com.mrcong.amapbridge.transport.mqtt.MqttTopics
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val store = remember { SettingsStore.get(context) }
    val persisted by store.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    var draft by remember { mutableStateOf<AppSettings?>(null) }
    val scope = rememberCoroutineScope()
    val cur = draft ?: persisted
    val dirty = draft != null && draft != persisted
    val androidIdShort = remember { DeviceIdentity.androidIdShort(context) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("设置", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Button(
                onClick = {
                    scope.launch {
                        store.save(cur)
                        draft = null
                    }
                },
                enabled = dirty,
            ) { Text(if (dirty) "保存" else "已保存") }
        }
        Text(
            "修改后点右上角“保存”，服务会按新配置自动重连/重发。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SettingsCard("传输方式") {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TransportKind.entries.forEach { kind ->
                    FilterChip(
                        selected = cur.transportKind == kind,
                        onClick = { draft = cur.copy(transportKind = kind) },
                        label = { Text(kind.label) },
                    )
                }
            }
            when (cur.transportKind) {
                TransportKind.UDP -> UdpSection(cur) { draft = it }
                TransportKind.BLE -> BleSection(cur)
                TransportKind.SPP -> SppSection(cur)
                TransportKind.MQTT -> MqttSection(cur, androidIdShort) { draft = it }
            }
        }

        SettingsCard("推送节拍与隐私") {
            NumberField("心跳间隔（ms，200–10000）", cur.heartbeatMs) { draft = cur.copy(heartbeatMs = it.coerceIn(200, 10_000)) }
            NumberField("变化聚合（ms，0–5000）", cur.coalesceMs) { draft = cur.copy(coalesceMs = it.coerceIn(0, 5_000)) }
            SwitchRow("发布经纬度（car.lat/lon）", cur.includeLocation) { draft = cur.copy(includeLocation = it) }
        }

        SettingsCard("日志") {
            SwitchRow(
                "写入日志文件（JSONL，2 MB × 3 个）",
                cur.fileLogging,
                subtitle = "路径：${EventLogStore.logDirectoryPath}",
            ) { draft = cur.copy(fileLogging = it) }
        }

        SettingsCard("启动") {
            SwitchRow("启动桥接时请求高德补发引导信息 / 昼夜状态", cur.requestOnStart) {
                draft = cur.copy(requestOnStart = it)
            }
        }

        SettingsCard("开发者选项") {
            SwitchRow(
                "UDP 本机回环自测",
                cur.udpLoopback,
                subtitle = "本机监听 127.0.0.1:<UDP 端口>；把 UDP 目标地址填 127.0.0.1 即可验证整条链路，日志页会显示“UDP 回环收到 N B”。",
            ) { draft = cur.copy(udpLoopback = it) }
        }

        SettingsCard("关于") {
            Text("AmapBridge 0.1.0（M2）", style = MaterialTheme.typography.bodyMedium)
            Text(
                "监听 AUTONAVI_STANDARD_BROADCAST_SEND，把高德导航状态聚合成快照 JSON，经 UDP / BLE / SPP / MQTT 发给 ESP32。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UdpSection(cur: AppSettings, update: (AppSettings) -> Unit) {
    OutlinedTextField(
        value = cur.udpHost,
        onValueChange = { update(cur.copy(udpHost = it)) },
        label = { Text("目标地址（ESP32 IP 或 127.0.0.1）") },
        singleLine = true,
        enabled = !cur.udpBroadcast,
        modifier = Modifier.fillMaxWidth(),
    )
    NumberField("端口（默认 4210）", cur.udpPort) { update(cur.copy(udpPort = it.coerceIn(1, 65535))) }
    SwitchRow("受限广播 255.255.255.255", cur.udpBroadcast) { update(cur.copy(udpBroadcast = it)) }
}

@Composable
private fun BleSection(cur: AppSettings) {
    InfoRowText("已选设备", if (cur.bleDeviceAddress.isEmpty()) "未选择" else "${cur.bleDeviceName} (${cur.bleDeviceAddress})")
    Text(
        "BLE 传输与设备扫描将在 M3 接入（NUS 服务 UUID 6E400001-…）。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SppSection(cur: AppSettings) {
    InfoRowText("已选设备", if (cur.sppDeviceAddress.isEmpty()) "未选择" else "${cur.sppDeviceName} (${cur.sppDeviceAddress})")
    Text(
        "经典蓝牙 SPP 设备列表与连接将在 M4 接入。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MqttSection(cur: AppSettings, androidIdShort: String, update: (AppSettings) -> Unit) {
    OutlinedTextField(
        value = cur.mqttHost,
        onValueChange = { update(cur.copy(mqttHost = it)) },
        label = { Text("Broker 地址") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    NumberField("端口（默认 1883，TLS 8883）", cur.mqttPort) { update(cur.copy(mqttPort = it.coerceIn(1, 65535))) }
    SwitchRow("TLS（ssl://）", cur.mqttTls) { update(cur.copy(mqttTls = it)) }
    OutlinedTextField(
        value = cur.mqttUser,
        onValueChange = { update(cur.copy(mqttUser = it)) },
        label = { Text("用户名（可选）") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = cur.mqttPassword,
        onValueChange = { update(cur.copy(mqttPassword = it)) },
        label = { Text("密码（可选）") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = cur.mqttTopicPrefix,
        onValueChange = { update(cur.copy(mqttTopicPrefix = it)) },
        label = { Text("主题前缀（留空 = amapbridge/<deviceId>）") },
        singleLine = true,
        supportingText = {
            Text("实际前缀：${MqttTopics.resolvePrefix(cur.mqttTopicPrefix, cur.mqttDeviceId, androidIdShort)}")
        },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = cur.mqttDeviceId,
        onValueChange = { update(cur.copy(mqttDeviceId = it)) },
        label = { Text("deviceId（留空 = Android ID 前 8 位：$androidIdShort）") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("QoS", style = MaterialTheme.typography.bodyMedium)
        listOf(0, 1).forEach { q ->
            FilterChip(
                selected = cur.mqttQos == q,
                onClick = { update(cur.copy(mqttQos = q)) },
                label = { Text(q.toString()) },
            )
        }
    }
    SwitchRow("Retain（<prefix>/snapshot 保留最新快照）", cur.mqttRetain) { update(cur.copy(mqttRetain = it)) }
    val prefix = MqttTopics.resolvePrefix(cur.mqttTopicPrefix, cur.mqttDeviceId, androidIdShort)
    Text(
        "主题：${MqttTopics.snapshotTopic(prefix)} · ${MqttTopics.testTopic(prefix)} · ${MqttTopics.statusTopic(prefix)}",
        style = MaterialTheme.typography.bodySmall,
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(16.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    subtitle: String? = null,
    onChange: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun NumberField(label: String, value: Int, onChange: (Int) -> Unit) {
    OutlinedTextField(
        value = value.toString(),
        onValueChange = { raw ->
            val digits = raw.filter { it.isDigit() }.take(6)
            onChange(digits.toIntOrNull() ?: 0)
        },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun InfoRowText(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
    }
}
