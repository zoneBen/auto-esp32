package com.mrcong.amapbridge.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mrcong.amapbridge.log.EventLogStore
import com.mrcong.amapbridge.settings.AppSettings
import com.mrcong.amapbridge.settings.DeviceIdentity
import com.mrcong.amapbridge.settings.SettingsStore
import com.mrcong.amapbridge.transport.TransportKind
import com.mrcong.amapbridge.transport.ble.BleScanner
import com.mrcong.amapbridge.transport.mqtt.MqttTopics
import com.mrcong.amapbridge.ui.StatusPill
import com.mrcong.amapbridge.ui.isIgnoringBatteryOptimizations
import kotlinx.coroutines.launch

private fun blePermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= 31) {
        arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_ADVERTISE,
        )
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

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

    var batteryIgnoring by remember { mutableStateOf(isIgnoringBatteryOptimizations(context)) }
    LifecycleResumeEffect(Unit) {
        batteryIgnoring = isIgnoringBatteryOptimizations(context)
        onPauseOrDispose { }
    }

    val devPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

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
                TransportKind.BLE -> BleSection(cur) { draft = it }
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

        SettingsCard("后台保活（重要）") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("忽略电池优化", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (batteryIgnoring) "已忽略电池优化：锁屏/后台时允许持续推送"
                        else "未忽略：锁屏/切后台可能被系统冻结或限制，导致推送中断",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (batteryIgnoring) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    )
                }
                StatusPill(if (batteryIgnoring) "已允许" else "未允许", batteryIgnoring)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { requestIgnoreBatteryOptimization(context) },
                    enabled = !batteryIgnoring,
                    modifier = Modifier.weight(1f),
                ) { Text(if (batteryIgnoring) "已忽略电池优化" else "申请忽略电池优化") }
                OutlinedButton(
                    onClick = { openAppDetails(context, context.packageName) },
                    modifier = Modifier.weight(1f),
                ) { Text("应用详情/自启动") }
            }
            OutlinedButton(
                onClick = { openAppDetails(context, "com.autonavi.amapauto") },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("高德车机版后台设置（防锁屏被冻结）") }
            Text(
                "桥接运行时会持有 PARTIAL_WAKE_LOCK 与 Wi-Fi 高性能锁，阻止锁屏后 CPU/Wi-Fi 休眠；" +
                    "OPPO/ColorOS 还需在 设置 → 电池 → 应用耗电管理 中允许 AmapBridge 完全后台行为/自启动（并在最近任务加锁）。" +
                    "锁屏后若系统冻结高德车机版，高德会停止发送广播——请同样对高德车机版允许后台运行/忽略电池优化。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingsCard("开发者选项") {
            SwitchRow(
                "UDP 本机回环自测",
                cur.udpLoopback,
                subtitle = "本机监听 127.0.0.1:<UDP 端口>；把 UDP 目标地址填 127.0.0.1 即可验证整条链路，日志页会显示“UDP 回环收到 N B”。",
            ) { draft = cur.copy(udpLoopback = it) }
            SwitchRow(
                "BLE 本机回环自测（本机 GATT 外设）",
                cur.bleLoopback,
                subtitle = "开启后本机同时广播 NUS 外设；在 BLE 传输里扫描并选择本机设备即可验证 BLE 链路，日志页显示“BLE 回环收到完整消息”。",
            ) { on ->
                draft = cur.copy(bleLoopback = on)
                if (on) {
                    val missing = blePermissions().filter {
                        ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
                    }
                    if (missing.isNotEmpty()) devPermLauncher.launch(missing.toTypedArray())
                }
            }
        }

        SettingsCard("关于") {
            Text("AmapBridge 0.1.0（M3）", style = MaterialTheme.typography.bodyMedium)
            Text(
                "监听 AUTONAVI_STANDARD_BROADCAST_SEND，把高德导航状态聚合成快照 JSON，经 UDP / BLE / SPP / MQTT 发给 ESP32。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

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
private fun BleSection(cur: AppSettings, update: (AppSettings) -> Unit) {
    val context = LocalContext.current
    val scanner = remember { BleScanner(context) }
    val results by scanner.results.collectAsStateWithLifecycle()
    val scanning by scanner.scanning.collectAsStateWithLifecycle()
    var scanMessage by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { onDispose { scanner.stop() } }

    val perms = remember { blePermissions() }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.isNotEmpty() && granted.values.all { it }) {
            val ok = scanner.start()
            scanMessage = if (!ok) scanner.lastError else null
        } else {
            scanMessage = "需要蓝牙权限才能扫描（BLUETOOTH_SCAN / CONNECT）"
        }
    }

    InfoRowText("已选设备", if (cur.bleDeviceAddress.isEmpty()) "未选择" else "${cur.bleDeviceName} (${cur.bleDeviceAddress})")
    OutlinedTextField(
        value = cur.bleDeviceAddress,
        onValueChange = { addr ->
            update(cur.copy(bleDeviceAddress = addr.trim().uppercase(), bleDeviceName = cur.bleDeviceName.ifBlank { "手动" }))
        },
        label = { Text("BLE 设备地址（MAC，也可扫描后自动填入）") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = {
            scanMessage = null
            val missing = perms.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
            if (missing.isNotEmpty()) {
                launcher.launch(missing.toTypedArray())
            } else {
                val ok = scanner.start()
                scanMessage = if (!ok) scanner.lastError else null
            }
        }) { Text(if (scanning) "扫描中…" else "扫描附近 BLE 设备") }
        if (scanning) {
            OutlinedButton(onClick = { scanner.stop() }) { Text("停止") }
        }
    }
    scanMessage?.let {
        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
    if (results.isNotEmpty()) {
        results.forEach { item ->
            Row(
                Modifier.fillMaxWidth().clickable {
                    update(cur.copy(bleDeviceAddress = item.address, bleDeviceName = item.name))
                    scanner.stop()
                }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.bodyMedium)
                    Text(item.address, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("${item.rssi} dBm", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    } else if (scanning) {
        Text("正在搜索 ESP32 / AmapBridge / NUS 广播…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Text(
        "过滤条件：广播含 NUS 服务 UUID（6E400001-…）或名称以 ESP32 / AmapBridge 开头。没有 ESP32 时可在下方开发者选项开启“BLE 本机回环自测”，再回来扫描本机广播。",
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

private fun requestIgnoreBatteryOptimization(context: Context) {
    val ok = runCatching {
        context.startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
    }.isSuccess
    if (!ok) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}

private fun openAppDetails(context: Context, pkg: String) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$pkg")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
    }
}
