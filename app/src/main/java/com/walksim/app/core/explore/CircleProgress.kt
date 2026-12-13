package com.walksim.app.core.explore

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt

object CircleProgress {
    const val DEFAULT_RADIUS_M = 1000
    const val MIN_RADIUS_M = 100
    const val MAX_RADIUS_M = 10_000
    const val MAX_RADIUS_MILES_M = 16_093
    const val COMPLETION = 0.98

    fun clampRadius(radiusM: Int, miles: Boolean = false): Int =
        radiusM.coerceIn(MIN_RADIUS_M, if (miles) MAX_RADIUS_MILES_M else MAX_RADIUS_M)

    fun cellsInCircle(grid: Grid, radius: Int): Long {
        val r = radius.toDouble()
        val c = grid.cellSizeM
        var total = 0L
        val iyMin = ceil(-r / c - 0.5).toInt()
        val iyMax = floor(r / c - 0.5).toInt()
        for (iy in iyMin..iyMax) {
            val yc = grid.centerOf(iy)
            val half = sqrt((r * r - yc * yc).coerceAtLeast(0.0))
            val ixMin = ceil(-half / c - 0.5).toInt()
            val ixMax = floor(half / c - 0.5).toInt()
            if (ixMax >= ixMin) total += (ixMax - ixMin + 1)
        }
        return total
    }

    fun isInside(grid: Grid, cell: Long, radius: Int): Boolean {
        val x = grid.centerOf(CellKey.ix(cell))
        val y = grid.centerOf(CellKey.iy(cell))
        return x * x + y * y <= radius.toDouble() * radius
    }

    fun countInside(grid: Grid, cells: Iterable<Long>, radius: Int): Long {
        var n = 0L
        for (cell in cells) if (isInside(grid, cell, radius)) n++
        return n
    }

    fun ratio(explored: Long, total: Long): Double = if (total <= 0L) 0.0 else explored.toDouble() / total
}

object CompletionTracker {
    data class Decision(val announcedRadius: Int?, val alert: Boolean)

    fun evaluate(radius: Int, coverage: Double, announcedRadius: Int?, silent: Boolean): Decision {
        val complete = coverage >= CircleProgress.COMPLETION
        if (!complete) return Decision(if (announcedRadius == radius) null else announcedRadius, alert = false)
        if (announcedRadius == radius) return Decision(announcedRadius, alert = false)
        return Decision(radius, alert = !silent)
    }
}
