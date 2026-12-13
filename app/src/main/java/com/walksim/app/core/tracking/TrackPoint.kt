package com.walksim.app.core.tracking

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class TrackPoint(
    val sessionId: String,
    val time: Long,
    val dwellUntil: Long,
    val x: Double,
    val y: Double,
    val accuracy: Float?,
    val connected: Boolean,
)

data class Fix(
    val time: Long,
    val ageMs: Long,
    val order: Long,
    val x: Double,
    val y: Double,
    val accuracy: Float?,
    val speed: Float? = null,
    val steps: Long? = null,
)

class LocalDays(val zone: ZoneId = ZoneId.systemDefault()) {
    fun dayOf(ms: Long): Int = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toEpochDay().toInt()
    fun startOf(day: Int): Long = LocalDate.ofEpochDay(day.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
}
