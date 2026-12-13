package com.walksim.app.core.stats

import com.walksim.app.core.tracking.TrackMath
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlin.math.max

data class DayStats(
    val day: Int,
    val distanceM: Double,
    val steps: Int?,
    val activeMs: Long,
    val newCells: Int,
    val points: Int,
    val tag: String? = null,
) {
    val date: LocalDate get() = LocalDate.ofEpochDay(day.toLong())
    val km: Double get() = distanceM / 1000.0
    val stepsOrEstimate: Int get() = steps ?: TrackMath.estimatedSteps(distanceM)
    fun newAreaM2(cellAreaM2: Double): Double = newCells * cellAreaM2
    fun isActive(): Boolean = points > 0 || distanceM > 0.0 || activeMs > 0L
}

enum class Period { WEEK, MONTH, YEAR }

data class PeriodBest(val km: Double, val start: LocalDate)

data class GeneralStats(
    val totalKm: Double,
    val kmPerWeek: Double,
    val kmPerMonth: Double,
    val kmPerYear: Double,
    val activeMs: Long,
    val firstDay: Int?,
    val bestWeek: PeriodBest?,
    val bestMonth: PeriodBest?,
    val bestYear: PeriodBest?,
    val bestDay: DayStats?,
    val mostNewTerrain: DayStats?,
    val mostSteps: DayStats?,
) {
    fun best(p: Period) = when (p) {
        Period.WEEK -> bestWeek
        Period.MONTH -> bestMonth
        Period.YEAR -> bestYear
    }
}

data class RangeTotals(
    val distanceM: Double,
    val steps: Int,
    val stepsEstimated: Boolean,
    val activeMs: Long,
    val newCells: Int,
    val activeDays: Int,
) {
    val km: Double get() = distanceM / 1000.0
}

data class ScopeStats(
    val totals: RangeTotals,
    val dayCount: Int,
    val avgDistanceMPerDay: Double,
    val avgActiveMsPerDay: Double,
    val avgStepsPerDay: Double,
    val avgNewCellsPerDay: Double,
    val mostDistanceDay: DayStats?,
    val mostActiveDay: DayStats?,
    val mostStepsDay: DayStats?,
    val mostNewTerrainDay: DayStats?,
)

object StatsMath {
    private const val DAYS_PER_MONTH = 30.436875
    private const val DAYS_PER_YEAR = 365.2425

    fun general(days: List<DayStats>, today: Int, firstDayOfWeek: DayOfWeek): GeneralStats {
        val active = days.filter { it.isActive() }
        val totalKm = active.sumOf { it.km }
        val first = active.minOfOrNull { it.day }
        val spanDays = if (first == null) 1.0 else (today - first + 1).coerceAtLeast(1).toDouble()
        return GeneralStats(
            totalKm = totalKm,
            kmPerWeek = totalKm / maxOf(1.0, spanDays / 7.0),
            kmPerMonth = totalKm / maxOf(1.0, spanDays / DAYS_PER_MONTH),
            kmPerYear = totalKm / maxOf(1.0, spanDays / DAYS_PER_YEAR),
            activeMs = active.sumOf { it.activeMs },
            firstDay = first,
            bestWeek = best(active) { it.date.with(TemporalAdjusters.previousOrSame(firstDayOfWeek)) },
            bestMonth = best(active) { it.date.withDayOfMonth(1) },
            bestYear = best(active) { it.date.withDayOfYear(1) },
            bestDay = active.filter { it.distanceM > 0 }.maxByOrNull { it.distanceM },
            mostNewTerrain = active.filter { it.newCells > 0 }.maxByOrNull { it.newCells },
            mostSteps = active.filter { it.stepsOrEstimate > 0 }.maxByOrNull { it.stepsOrEstimate },
        )
    }

    private fun best(days: List<DayStats>, periodStart: (DayStats) -> LocalDate): PeriodBest? =
        days.groupBy(periodStart)
            .map { (start, list) -> PeriodBest(list.sumOf { it.km }, start) }
            .filter { it.km > 0 }
            .maxWithOrNull(compareBy<PeriodBest> { it.km }.thenByDescending { it.start })

    fun range(days: Collection<DayStats>, from: Int, to: Int): RangeTotals {
        val inRange = days.filter { it.day in from..to }
        val active = inRange.filter { it.isActive() }
        return RangeTotals(
            distanceM = inRange.sumOf { it.distanceM },
            steps = inRange.sumOf { it.stepsOrEstimate },
            stepsEstimated = inRange.any { it.steps == null && it.distanceM > 0 },
            activeMs = inRange.sumOf { it.activeMs },
            newCells = inRange.sumOf { it.newCells },
            activeDays = active.size,
        )
    }

    fun scope(days: Collection<DayStats>, from: Int, to: Int, activeDaysOnly: Boolean = false): ScopeStats {
        val start = minOf(from, to)
        val end = maxOf(from, to)
        val totals = range(days, start, end)
        val dayCount = if (activeDaysOnly) max(1, totals.activeDays) else max(1, end - start + 1)
        val inRange = days.filter { it.day in start..end }
        return ScopeStats(
            totals = totals,
            dayCount = dayCount,
            avgDistanceMPerDay = totals.distanceM / dayCount,
            avgActiveMsPerDay = totals.activeMs.toDouble() / dayCount,
            avgStepsPerDay = totals.steps.toDouble() / dayCount,
            avgNewCellsPerDay = totals.newCells.toDouble() / dayCount,
            mostDistanceDay = inRange.filter { it.distanceM > 0 }.maxWithOrNull(compareBy<DayStats> { it.distanceM }.thenBy { it.day }),
            mostActiveDay = inRange.filter { it.activeMs > 0 }.maxWithOrNull(compareBy<DayStats> { it.activeMs }.thenBy { it.day }),
            mostStepsDay = inRange.filter { it.stepsOrEstimate > 0 }.maxWithOrNull(compareBy<DayStats> { it.stepsOrEstimate }.thenBy { it.day }),
            mostNewTerrainDay = inRange.filter { it.newCells > 0 }.maxWithOrNull(compareBy<DayStats> { it.newCells }.thenBy { it.day }),
        )
    }

    fun rollingWindow(today: Int, days: Int): IntRange {
        val d = max(1, days)
        return (today - d + 1)..today
    }

    fun allSpan(days: Collection<DayStats>, today: Int): IntRange {
        val first = days.filter { it.isActive() }.minOfOrNull { it.day } ?: today
        return first..today
    }

    fun avgKmPerChunk(days: Collection<DayStats>, from: Int, to: Int, chunkDays: Int, activeOnly: Boolean = false): Double {
        val start = minOf(from, to)
        val end = maxOf(from, to)
        val size = max(1, chunkDays)
        val byDay = days.associateBy { it.day }
        var sumKm = 0.0
        var chunks = 0
        var cursor = start
        while (cursor <= end) {
            val chunkEnd = minOf(end, cursor + size - 1)
            val (chunkKm, active) = sumRange(byDay, cursor, chunkEnd)
            if (!activeOnly || active) {
                sumKm += chunkKm
                chunks++
            }
            cursor = chunkEnd + 1
        }
        return if (chunks == 0) 0.0 else sumKm / chunks
    }

    fun avgKmPerCalendarMonth(days: Collection<DayStats>, from: Int, to: Int, activeOnly: Boolean = false): Double {
        val start = LocalDate.ofEpochDay(minOf(from, to).toLong())
        val end = LocalDate.ofEpochDay(maxOf(from, to).toLong())
        val byDay = days.associateBy { it.day }
        var sumKm = 0.0
        var months = 0
        var cursor = start.withDayOfMonth(1)
        val lastMonth = end.withDayOfMonth(1)
        while (!cursor.isAfter(lastMonth)) {
            val monthEnd = cursor.plusMonths(1).minusDays(1)
            val rangeStart = maxOf(cursor.toEpochDay().toInt(), from)
            val rangeEnd = minOf(monthEnd.toEpochDay().toInt(), to)
            val (monthKm, active) = sumRange(byDay, rangeStart, rangeEnd)
            if (!activeOnly || active) {
                sumKm += monthKm
                months++
            }
            cursor = cursor.plusMonths(1)
        }
        return if (months == 0) 0.0 else sumKm / months
    }

    fun avgKmPerCalendarYear(days: Collection<DayStats>, from: Int, to: Int, activeOnly: Boolean = false): Double {
        val start = LocalDate.ofEpochDay(minOf(from, to).toLong())
        val end = LocalDate.ofEpochDay(maxOf(from, to).toLong())
        val byDay = days.associateBy { it.day }
        var sumKm = 0.0
        var years = 0
        var cursor = start.withDayOfYear(1)
        val lastYear = end.withDayOfYear(1)
        while (!cursor.isAfter(lastYear)) {
            val yearEnd = cursor.plusYears(1).minusDays(1)
            val rangeStart = maxOf(cursor.toEpochDay().toInt(), from)
            val rangeEnd = minOf(yearEnd.toEpochDay().toInt(), to)
            val (yearKm, active) = sumRange(byDay, rangeStart, rangeEnd)
            if (!activeOnly || active) {
                sumKm += yearKm
                years++
            }
            cursor = cursor.plusYears(1)
        }
        return if (years == 0) 0.0 else sumKm / years
    }

    private fun sumRange(byDay: Map<Int, DayStats>, from: Int, to: Int): Pair<Double, Boolean> {
        var km = 0.0
        var active = false
        for (d in from..to) {
            val day = byDay[d] ?: continue
            km += day.km
            if (day.isActive()) active = true
        }
        return km to active
    }
}
