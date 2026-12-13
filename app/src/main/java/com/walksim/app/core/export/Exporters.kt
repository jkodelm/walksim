package com.walksim.app.core.export

import com.walksim.app.core.stats.DayStats
import com.walksim.app.core.stats.GeneralStats
import com.walksim.app.core.tracking.LocalDays
import com.walksim.app.core.tracking.TrackPoint
import java.io.Writer
import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object Exporters {
    private val json = Json { prettyPrint = true; encodeDefaults = true }

    @Serializable
    private data class StatsDoc(val general: GeneralOut, val days: List<DayStatsOut>)

    @Serializable
    private data class GeneralOut(
        val totalKm: Double, val kmPerWeek: Double, val kmPerMonth: Double, val kmPerYear: Double,
        val activeTimeS: Long, val circleRadiusM: Int, val zoneDiscovered: Double,
        val bestWeekKm: Double?, val bestMonthKm: Double?, val bestYearKm: Double?, val bestDayKm: Double?,
    )

    @Serializable
    private data class DayStatsOut(
        val date: String, val km: Double, val steps: Int, val stepsEstimated: Boolean,
        val activeTimeS: Long, val newAreaM2: Double, val points: Int,
    )

    fun statsJson(general: GeneralStats, radiusM: Int, coverage: Double, days: List<DayStats>, cellAreaM2: Double, out: Writer) {
        val g = GeneralOut(
            general.totalKm, general.kmPerWeek, general.kmPerMonth, general.kmPerYear, general.activeMs / 1000,
            radiusM, coverage, general.bestWeek?.km, general.bestMonth?.km, general.bestYear?.km, general.bestDay?.km,
        )
        val doc = StatsDoc(g, days.sortedBy { it.day }.map {
            DayStatsOut(it.date.toString(), it.km, it.stepsOrEstimate, it.steps == null, it.activeMs / 1000, it.newAreaM2(cellAreaM2), it.points)
        })
        out.write(json.encodeToString(doc))
        out.flush()
    }

    @Serializable
    private data class PathsDoc(
        val coordinates: String = "relative-metres",
        val pointFormat: String = "[epochMillis, x, y, dwellUntilMillis, connected(0|1)]",
        val sessions: List<SessionOut>,
    )

    @Serializable
    private data class SessionOut(val id: String, val date: String, val points: List<List<Double>>)

    fun pathsJson(points: List<TrackPoint>, days: LocalDays, out: Writer) {
        val sessions = points.groupBy { it.sessionId }.values.sortedBy { it.first().time }
        val doc = PathsDoc(sessions = sessions.map { pts ->
            SessionOut(
                id = pts.first().sessionId,
                date = LocalDate.ofEpochDay(days.dayOf(pts.first().time).toLong()).toString(),
                points = pts.map { listOf(it.time.toDouble(), round2(it.x), round2(it.y), it.dwellUntil.toDouble(), if (it.connected) 1.0 else 0.0) },
            )
        })
        out.write(json.encodeToString(doc))
        out.flush()
    }

    private fun round2(v: Double) = Math.round(v * 100.0) / 100.0
}
