package com.mrcong.amapbridge.ui.logs

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mrcong.amapbridge.amap.AmapActions
import com.mrcong.amapbridge.log.EventLogStore
import com.mrcong.amapbridge.log.LogEntry
import com.mrcong.amapbridge.log.LogLevel
import com.mrcong.amapbridge.ui.fmtTimeMillis

private sealed interface LogFilter {
    val label: String
    data object All : LogFilter { override val label = "全部" }
    data class KeyType(val keyType: Int) : LogFilter {
        override val label = "$keyType ${AmapActions.keyTypeLabel(keyType)}"
    }
    data object Other : LogFilter { override val label = "其它" }
    data object Notes : LogFilter { override val label = "事件" }
}

private val FILTERS = listOf(
    LogFilter.All,
    LogFilter.KeyType(10001),
    LogFilter.KeyType(60073),
    LogFilter.KeyType(13012),
    LogFilter.KeyType(12110),
    LogFilter.KeyType(10019),
    LogFilter.Other,
    LogFilter.Notes,
)

private val STANDARD_TYPES = setOf(10001, 60073, 13012, 12110, 10019)
private val SUMMARY_KEYS = listOf(
    "NEW_ICON", "ICON", "NEXT_ROAD_NAME", "SEG_REMAIN_DIS_AUTO", "CUR_SPEED", "LIMITED_SPEED",
    "trafficLightStatus", "redLightCountDownSeconds", "EXTRA_STATE", "ROAD_NAME", "EXTRA_DRIVE_WAY",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogScreen() {
    val ctx = LocalContext.current
    val entries by EventLogStore.entries.collectAsStateWithLifecycle()
    var filterIndex by rememberSaveable { mutableStateOf(0) }
    var paused by rememberSaveable { mutableStateOf(false) }
    var frozen by remember { mutableStateOf<List<LogEntry>?>(null) }
    var expandedId by rememberSaveable { mutableStateOf(-1L) }

    val selected = FILTERS[filterIndex.coerceIn(0, FILTERS.lastIndex)]
    val view = (if (paused) frozen ?: entries else entries).asReversed().filter { match(selected, it) }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("广播日志", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("${entries.size} 条", style = MaterialTheme.typography.labelMedium)
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    paused = !paused
                    frozen = if (!paused) entries else null
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) { Text(if (paused) "继续" else "暂停") }
            OutlinedButton(
                onClick = {
                    EventLogStore.clear()
                    expandedId = -1L
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) { Text("清空") }
            OutlinedButton(
                onClick = { shareLog(ctx, EventLogStore.exportText(200)) },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) { Text("分享") }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FILTERS.forEachIndexed { index, f ->
                FilterChip(
                    selected = filterIndex == index,
                    onClick = { filterIndex = index },
                    label = { Text(f.label, fontSize = 12.sp) },
                )
            }
        }
        if (view.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "暂无日志" + if (paused) "（已暂停）" else "，开始桥接后在高德发起导航即可看到广播",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(view, key = { it.id }) { entry ->
                    LogRow(
                        entry = entry,
                        expanded = expandedId == entry.id,
                        onToggle = { expandedId = if (expandedId == entry.id) -1L else entry.id },
                    )
                }
            }
        }
    }
}

private fun match(f: LogFilter, e: LogEntry): Boolean = when (f) {
    LogFilter.All -> true
    is LogFilter.KeyType -> e is LogEntry.Broadcast && e.keyType == f.keyType
    LogFilter.Other -> e is LogEntry.Broadcast && e.keyType !in STANDARD_TYPES
    LogFilter.Notes -> e is LogEntry.Note
}

@Composable
private fun LogRow(entry: LogEntry, expanded: Boolean, onToggle: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onToggle)) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            when (entry) {
                is LogEntry.Broadcast -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(fmtTimeMillis(entry.ts), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.small) {
                            Text(
                                "${entry.keyType} ${AmapActions.keyTypeLabel(entry.keyType)}",
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        Text("${entry.extras.size} 字段", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val summary = entry.extras
                        .filter { it.key in SUMMARY_KEYS }
                        .take(4)
                        .joinToString(" · ") { "${it.key}=${it.value.take(28)}" }
                    if (summary.isNotEmpty()) {
                        Text(summary, fontSize = 12.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
                    }
                    if (expanded) {
                        HorizontalDivider()
                        entry.extras.forEach { e ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                                Text(e.key, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(0.42f))
                                Text(e.value, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.weight(0.42f))
                                Text(e.type, fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.16f))
                            }
                        }
                    } else if (entry.extras.isNotEmpty()) {
                        Text("点击展开全部 ${entry.extras.size} 个字段", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                is LogEntry.Note -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(fmtTimeMillis(entry.ts), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                        Text(
                            entry.level.name,
                            fontSize = 11.sp,
                            color = if (entry.level == LogLevel.ERROR) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                        )
                        Text(entry.message, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    }
                    if (expanded && entry.payload != null) {
                        Text(entry.payload, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

private fun shareLog(ctx: android.content.Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    runCatching {
        ctx.startActivity(Intent.createChooser(send, "分享日志").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
