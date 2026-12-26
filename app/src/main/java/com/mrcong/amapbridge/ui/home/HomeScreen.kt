package com.mrcong.amapbridge.ui.home

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mrcong.amapbridge.service.BridgeService
import com.mrcong.amapbridge.service.BridgeState
import com.mrcong.amapbridge.settings.AppSettings
import com.mrcong.amapbridge.settings.SettingsStore
import com.mrcong.amapbridge.snapshot.ManeuverIcons
import com.mrcong.amapbridge.snapshot.NavSnapshot
import com.mrcong.amapbridge.snapshot.NavState
import com.mrcong.amapbridge.transport.TransportState
import com.mrcong.amapbridge.ui.InfoRow
import com.mrcong.amapbridge.ui.StatusPill
import com.mrcong.amapbridge.ui.fmtDateTime
import com.mrcong.amapbridge.ui.fmtTime
import com.mrcong.amapbridge.ui.isIgnoringBatteryOptimizations

@Composable
fun HomeScreen(onOpenLogs: () -> Unit, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val running by BridgeState.running.collectAsStateWithLifecycle()
    val source by BridgeState.source.collectAsStateWithLifecycle()
    val counters by BridgeState.counters.collectAsStateWithLifecycle()
    val snapshot by BridgeState.latestSnapshot.collectAsStateWithLifecycle()
    val transportState by BridgeState.transportState.collectAsStateWithLifecycle()
    val transportDetail by BridgeState.transportDetail.collectAsStateWithLifecycle()
    val lastPayload by BridgeState.lastPayload.collectAsStateWithLifecycle()
    val lastPayloadAt by BridgeState.lastPayloadAt.collectAsStateWithLifecycle()
    val lastError by BridgeState.lastError.collectAsStateWithLifecycle()
    val settings by SettingsStore.get(context).settings.collectAsStateWithLifecycle(initialValue = AppSettings())

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        BridgeService.start(context)
    }

    var batteryIgnoring by remember { mutableStateOf(isIgnoringBatteryOptimizations(context)) }
    LifecycleResumeEffect(Unit) {
        batteryIgnoring = isIgnoringBatteryOptimizations(context)
        onPauseOrDispose { }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("AmapBridge", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "高德导航广播 → ESP32 桥接（${settings.transportKind.label}）",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // ---- 桥接开关 ----
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("桥接服务", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    StatusPill(if (running) "运行中" else "已停止", running)
                }
                Button(
                    onClick = {
                        if (running) {
                            BridgeService.stop(context)
                        } else {
                            val needNotif = Build.VERSION.SDK_INT >= 33 &&
                                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                            if (needNotif) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            else BridgeService.start(context)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (running) "停止桥接" else "开始桥接")
                }
                InfoRow("高德广播源", if (source.lastBroadcastAt > 0) "${fmtDateTime(source.lastBroadcastAt)} · KEY_TYPE ${source.lastKeyType} · 累计 ${source.total}" else "尚未收到")
                if (running && !batteryIgnoring) {
                    Text(
                        "后台保活未设置：锁屏/切后台可能被系统冻结导致推送中断，请到“设置 → 后台保活”申请忽略电池优化（ColorOS 还需允许后台运行/自启动）。",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        // ---- 导航摘要 ----
        NavSummaryCard(snapshot)

        // ---- 传输 ----
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("传输", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    StatusPill(transportStateText(transportState), transportState is TransportState.Connected)
                }
                InfoRow("当前方式", settings.transportKind.label)
                InfoRow("状态 / 目标", transportDetail.ifBlank { "—" })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { BridgeService.sendTest(context) },
                        enabled = running,
                        modifier = Modifier.weight(1f),
                    ) { Text("发送测试帧") }
                    OutlinedButton(onClick = onOpenSettings, modifier = Modifier.weight(1f)) { Text("配置传输") }
                }
                InfoRow("计数", "广播 ${counters.broadcasts} · 快照 ${counters.snapshotsSent} · 测试 ${counters.testFramesSent} · 失败 ${counters.sendFailures}")
                if (lastPayload.isNotEmpty()) {
                    Text(
                        "最近 Payload · ${fmtTime(lastPayloadAt)} · ${lastPayload.toByteArray(Charsets.UTF_8).size} B",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
                        Text(
                            lastPayload.take(600),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            modifier = Modifier.fillMaxWidth().padding(8.dp),
                        )
                    }
                }
                if (lastError != null) {
                    Text("最近错误：$lastError", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                OutlinedButton(onClick = onOpenLogs, modifier = Modifier.fillMaxWidth()) { Text("查看广播日志") }
            }
        }
    }
}

@Composable
private fun NavSummaryCard(snapshot: NavSnapshot) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("导航状态", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                StatusPill(stateLabel(snapshot.state), snapshot.state != NavState.IDLE)
            }
            val g = snapshot.guidance
            if (snapshot.state == NavState.IDLE || g == null) {
                Text(
                    when {
                        snapshot.stale && snapshot.dataAgeMs >= NavSnapshot.DATA_AGE_UNKNOWN -> "等待高德导航数据"
                        snapshot.stale -> "空闲：${snapshot.dataAgeMs / 1000} 秒未收到引导广播"
                        else -> "空闲：高德当前未在导航/巡航"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        ManeuverIcons.glyph(g.icon),
                        fontSize = 44.sp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            listOfNotNull(
                                g.segDisText ?: g.segDis?.let { "$it 米" },
                                ManeuverIcons.label(g.icon),
                            ).joinToString(" · ").ifEmpty { "—" },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(g.nextRoad ?: "—", style = MaterialTheme.typography.bodyLarge)
                    }
                }
                InfoRow("当前道路", snapshot.car?.road ?: "—")
                InfoRow(
                    "剩余",
                    listOfNotNull(
                        g.routeDisText ?: g.routeDis?.let { "$it 米" },
                        g.routeTimeText ?: g.routeTime?.let { "${it / 60} 分钟" },
                    ).joinToString(" · ").ifEmpty { "—" },
                )
                InfoRow("预计到达", g.etaText ?: "—")
                InfoRow(
                    "车速 / 限速",
                    "${snapshot.car?.speed ?: "—"} / ${snapshot.car?.limit ?: "—"} km/h",
                )
                snapshot.trafficLight?.let { tl ->
                    InfoRow(
                        "红绿灯",
                        listOfNotNull(
                            colorLabel(tl.color),
                            tl.countdown?.let { "倒计时 $it s" },
                            tl.dir?.let { dirLabel(it) },
                        ).joinToString(" · "),
                    )
                }
                snapshot.lanes?.let { l ->
                    InfoRow("车道", "${l.items.size} 条" + if (l.enabled == false) "（无效）" else "")
                }
                snapshot.serviceArea?.let { sa ->
                    InfoRow("服务区", listOfNotNull(sa.name, sa.distText ?: sa.dist?.let { "$it 米" }).joinToString(" · "))
                }
                snapshot.intervalSpeed?.let { iv ->
                    InfoRow(
                        "区间测速",
                        listOfNotNull(
                            iv.avgSpeed?.let { "均速 $it" },
                            iv.limit?.let { "限速 $it" },
                            iv.startDistText?.let { "距起点 $it" },
                        ).joinToString(" · ").ifEmpty { "—" },
                    )
                }
                if (snapshot.stale) {
                    Text(
                        "数据已过期（${snapshot.dataAgeMs / 1000}s 无引导广播）",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

private fun stateLabel(state: NavState): String = when (state) {
    NavState.IDLE -> "空闲"
    NavState.CRUISING -> "巡航中"
    NavState.NAVIGATING -> "导航中"
}

private fun transportStateText(state: TransportState): String = when (state) {
    is TransportState.Connected -> "已连接"
    is TransportState.Connecting -> "连接中"
    is TransportState.Failed -> "失败"
    TransportState.Disconnected -> "未连接"
}

private fun colorLabel(color: String?): String = when (color) {
    "green" -> "绿灯"
    "yellow" -> "黄灯"
    "red" -> "红灯"
    else -> "信号灯"
}

private fun dirLabel(dir: Int): String = when (dir) {
    1 -> "左转"
    2 -> "右转"
    3 -> "掉头"
    4 -> "直行"
    else -> "方向$dir"
}
