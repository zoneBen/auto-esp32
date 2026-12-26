package com.mrcong.amapbridge.log

import android.content.Context
import android.util.Log
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/** 把日志逐行写入应用外部私有目录（Android/data/<pkg>/files/logs），JSONL 格式，2 MB 滚动、最多 3 个文件。 */
class FileLogSink(context: Context) {
    private val dir: File = File(context.getExternalFilesDir(null) ?: context.filesDir, "logs")
    private val channel = Channel<String>(Channel.UNLIMITED)
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val timeFormat = SimpleDateFormat("HHmmss", Locale.US)

    private var writer: BufferedWriter? = null
    private var currentFile: File? = null
    private var currentDay: String = ""

    val directoryPath: String get() = dir.absolutePath

    init {
        dir.mkdirs()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            for (line in channel) {
                try {
                    writeLine(line)
                } catch (t: Throwable) {
                    Log.w(TAG, "file log write failed", t)
                }
            }
        }
    }

    fun enqueue(line: String) {
        channel.trySend(line)
    }

    private fun writeLine(line: String) {
        val today = dateFormat.format(Date())
        if (writer == null || today != currentDay) openFor(today)
        if ((currentFile?.length() ?: 0L) > MAX_FILE_BYTES) {
            rotate()
            openFor(today)
        }
        val w = writer ?: return
        w.write(line)
        w.newLine()
        w.flush()
    }

    private fun openFor(day: String) {
        closeWriter()
        currentDay = day
        val file = File(dir, "bridge-$day.jsonl")
        currentFile = file
        writer = BufferedWriter(OutputStreamWriter(FileOutputStream(file, true), Charsets.UTF_8))
    }

    private fun rotate() {
        val f = currentFile ?: return
        closeWriter()
        val stamp = timeFormat.format(Date())
        val rotated = File(dir, "bridge-${currentDay}-${stamp}.jsonl")
        if (f.exists() && !rotated.exists()) f.renameTo(rotated)
        val files = dir.listFiles { file ->
            file.isFile && file.name.startsWith("bridge-") && file.name.endsWith(".jsonl")
        }?.sortedByDescending { it.lastModified() } ?: emptyList()
        files.drop(MAX_FILES).forEach { runCatching { it.delete() } }
    }

    private fun closeWriter() {
        try {
            writer?.flush()
            writer?.close()
        } catch (_: Throwable) {
        }
        writer = null
    }

    companion object {
        private const val TAG = "AmapBridge"
        const val MAX_FILE_BYTES = 2L * 1024 * 1024
        const val MAX_FILES = 3
    }
}
