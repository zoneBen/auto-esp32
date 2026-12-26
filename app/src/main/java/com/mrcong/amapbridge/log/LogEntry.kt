package com.mrcong.amapbridge.log

import com.mrcong.amapbridge.amap.TypedExtra

enum class LogLevel { INFO, WARN, ERROR }

sealed interface LogEntry {
    val id: Long
    val ts: Long

    data class Broadcast(
        override val id: Long,
        override val ts: Long,
        val action: String,
        val keyType: Int,
        val extras: List<TypedExtra>,
    ) : LogEntry

    data class Note(
        override val id: Long,
        override val ts: Long,
        val level: LogLevel,
        val message: String,
        val payload: String? = null,
    ) : LogEntry
}
