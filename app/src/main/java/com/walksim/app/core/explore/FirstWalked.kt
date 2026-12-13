package com.walksim.app.core.explore

import com.walksim.app.core.tracking.FilterConfig
import com.walksim.app.core.tracking.LocalDays
import com.walksim.app.core.tracking.TrackMath
import com.walksim.app.core.tracking.TrackPoint

object FirstWalked {
    fun accumulate(
        engine: ExplorationEngine,
        points: Iterable<TrackPoint>,
        before: TrackPoint?,
        config: FilterConfig,
        days: LocalDays,
        out: MutableMap<Long, Int>,
    ): TrackPoint? {
        var prev = before
        for (p in points) {
            val fresh = if (TrackMath.linked(prev, p, config)) engine.addSegment(prev!!.x, prev.y, p.x, p.y) else engine.addSegment(p.x, p.y, p.x, p.y)
            if (fresh.isNotEmpty()) {
                val d = days.dayOf(p.time)
                for (c in fresh) out[c] = d
            }
            prev = p
        }
        return prev
    }

    fun countsPerDay(firstDays: Map<Long, Int>): Map<Int, Int> =
        firstDays.values.groupingBy { it }.eachCount()
}
