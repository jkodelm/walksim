package com.walksim.app.data

import com.walksim.app.core.tracking.DayTotals
import com.walksim.app.core.tracking.FilterConfig
import com.walksim.app.core.tracking.LocalDays
import com.walksim.app.core.tracking.TrackMath
import com.walksim.app.data.db.AppDatabase
import com.walksim.app.data.db.DayStatsEntity

class DayStatsStore(private val db: AppDatabase) {
    private val dao get() = db.dayStatsDao()

    suspend fun add(totals: Map<Int, DayTotals>, newCells: Map<Int, Int> = emptyMap(), steps: Map<Int, Int> = emptyMap()) {
        for (day in totals.keys + newCells.keys + steps.keys) {
            val t = totals[day]
            val cells = newCells[day] ?: 0
            val s = steps[day]
            if ((t == null || (t.distanceM == 0.0 && t.activeMs == 0L && t.points == 0)) && cells == 0 && s == null) continue
            val row = dao.get(day) ?: DayStatsEntity(day, 0.0, null, 0L, 0, 0, null)
            dao.upsert(
                row.copy(
                    distanceM = row.distanceM + (t?.distanceM ?: 0.0),
                    activeMs = row.activeMs + (t?.activeMs ?: 0L),
                    pointCount = row.pointCount + (t?.points ?: 0),
                    newCells = row.newCells + cells,
                    steps = if (s == null) row.steps else (row.steps ?: 0) + s,
                )
            )
        }
    }

    suspend fun recomputeDay(day: Int, config: FilterConfig, days: LocalDays) {
        val t = db.trackDao()
        val start = days.startOf(day)
        val end = days.startOf(day + 1)
        val window = buildList {
            t.pointBefore(start)?.let { add(it.toTrackPoint()) }
            addAll(t.pointsBetween(start, end).map { it.toTrackPoint() })
            t.pointAfter(end - 1)?.let { add(it.toTrackPoint()) }
        }
        val totals = TrackMath.dayTotals(window, null, config, days)[day]
        val steps = t.stepsOfDay(day)
        val old = dao.get(day)
        val cells = old?.newCells ?: 0
        if ((totals == null || (totals.points == 0 && totals.activeMs == 0L)) && steps == null && cells == 0) {
            dao.delete(day)
            return
        }
        dao.upsert(
            DayStatsEntity(
                day = day,
                distanceM = totals?.distanceM ?: 0.0,
                steps = steps,
                activeMs = totals?.activeMs ?: 0L,
                newCells = cells,
                pointCount = totals?.points ?: 0,
                tag = old?.tag,
            )
        )
    }
}
