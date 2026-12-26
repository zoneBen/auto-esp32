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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mrcong.amapbridge.service.BridgeService
import com.mrcong.amapbridge.service.BridgeState
import com.mrcong.amapbridge.ui.InfoRow
import com.mrcong.amapbridge.ui.StatusPill
import com.mrcong.amapbridge.ui.fmtDateTime

@Composable
fun HomeScreen(onOpenLogs: () -> Unit, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val running by BridgeState.running.collectAsStateWithLifecycle()
    val source by BridgeState.source.collectAsStateWithLifecycle()
    val counters by BridgeState.counters.collectAsStateWithLifecycle()

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // 通知权限非必需，授予与否都启动桥接
        BridgeService.start(context)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("AmapBridge", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "高德导航广播 → ESP32 桥接（M1：原始广播日志）",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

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
                Text(
                    "开启后前台服务常驻监听 AUTONAVI_STANDARD_BROADCAST_SEND",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("高德广播源", style = MaterialTheme.typography.titleMedium)
                InfoRow("最近广播", if (source.lastBroadcastAt > 0) "${fmtDateTime(source.lastBroadcastAt)}（KEY_TYPE ${source.lastKeyType}）" else "尚未收到")
                InfoRow("累计广播", "${source.total} 条")
                InfoRow("日志记录", "${counters.broadcasts} 条")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onOpenLogs, modifier = Modifier.weight(1f)) { Text("广播日志") }
                    OutlinedButton(onClick = onOpenSettings, modifier = Modifier.weight(1f)) { Text("设置") }
                }
            }
        }
    }
}
