package com.mrcong.amapbridge.log

import android.content.Context
import com.mrcong.amapbridge.amap.AmapActions
import com.mrcong.amapbridge.amap.AmapEvent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/** 日志仓库：内存环形缓冲（5000 条）+ 可选 JSONL 文件落盘。 */
object EventLogStore {
    const val MAX_ENTRIES = 5000

    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    private val _keyTypeCounts = MutableStateFlow<Map<Int, Long>>(emptyMap())
    val keyTypeCounts: StateFlow<Map<Int, Long>> = _keyTypeCounts.asStateFlow()

    private val lock = Any()
    private var nextId = 1L

    @Volatile
    private var fileSink: FileLogSink? = null

    @Volatile
    var fileLoggingEnabled: Boolean = true

    fun init(context: Context) {
        if (fileSink == null) {
            synchronized(lock) {
                if (fileSink == null) fileSink = FileLogSink(context.applicationContext)
            }
        }
    }

    val logDirectoryPath: String get() = fileSink?.directoryPath ?: ""

    fun appendBroadcast(event: AmapEvent, fileLogging: Boolean = fileLoggingEnabled) {
        val typed = event.typedExtras()
        val entry: LogEntry.Broadcast
        synchronized(lock) {
            entry = LogEntry.Broadcast(
                id = nextId++,
                ts = event.ts,
                action = event.action,
                keyType = event.keyType,
                extras = typed,
            )
            pushLocked(entry)
            if (event.keyType != 0) {
                val counts = _keyTypeCounts.value.toMutableMap()
                counts[event.keyType] = (counts[event.keyType] ?: 0L) + 1L
                _keyTypeCounts.value = counts
            }
        }
        if (fileLogging) {
            val json = JSONObject().apply {
                put("ts", event.ts)
                put("kind", "broadcast")
                put("action", event.action)
                put("keyType", event.keyType)
                put("extras", JSONObject().apply {
                    for (e in typed) {
                        put(e.key, JSONObject().apply {
                            put("v", e.value)
                            put("t", e.type)
                        })
                    }
                })
            }
            fileSink?.enqueue(json.toString())
        }
    }

    fun appendNote(level: LogLevel, message: String, payload: String? = null, fileLogging: Boolean = fileLoggingEnabled) {
        val now = System.currentTimeMillis()
        val entry: LogEntry.Note
        synchronized(lock) {
            entry = LogEntry.Note(id = nextId++, ts = now, level = level, message = message, payload = payload)
            pushLocked(entry)
        }
        if (fileLogging) {
            val json = JSONObject().apply {
                put("ts", now)
                put("kind", "note")
                put("level", level.name)
                put("message", message)
                if (payload != null) put("payload", payload)
            }
            fileSink?.enqueue(json.toString())
        }
    }

    private fun pushLocked(entry: LogEntry) {
        val list = _entries.value + entry
        _entries.value = if (list.size > MAX_ENTRIES) list.takeLast(MAX_ENTRIES) else list
    }

    fun clear() {
        synchronized(lock) {
            _entries.value = emptyList()
            _keyTypeCounts.value = emptyMap()
        }
    }

    /** 最近 limit 条日志导出为可读文本（用于分享）。 */
    fun exportText(limit: Int = 200): String {
        val list = _entries.value.takeLast(limit)
        return list.joinToString("\n") { formatEntry(it) }
    }

    fun formatEntry(e: LogEntry): String = when (e) {
        is LogEntry.Broadcast -> {
            val t = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(e.ts))
            "$t [${e.keyType} ${AmapActions.keyTypeLabel(e.keyType)}] " +
                e.extras.joinToString(", ") { "${it.key}=${it.value}" }
        }
        is LogEntry.Note -> {
            val t = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(e.ts))
            "$t [${e.level}] ${e.message}" + (e.payload?.let { " | $it" } ?: "")
        }
    }
}
