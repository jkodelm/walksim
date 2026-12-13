package com.walksim.app.core.explore

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object WalkRasterizer {
    fun cellsForPolyline(grid: Grid, radius: Double, xs: DoubleArray, ys: DoubleArray, emit: (Long) -> Unit) {
        require(xs.size == ys.size)
        when (xs.size) {
            0 -> return
            1 -> cellsForSegment(grid, radius, xs[0], ys[0], xs[0], ys[0], emit)
            else -> for (i in 1 until xs.size) cellsForSegment(grid, radius, xs[i - 1], ys[i - 1], xs[i], ys[i], emit)
        }
    }

    fun cellsForPolyline(grid: Grid, radius: Double, xs: DoubleArray, ys: DoubleArray): Set<Long> {
        val out = HashSet<Long>()
        cellsForPolyline(grid, radius, xs, ys) { out += it }
        return out
    }

    fun cellsForSegment(grid: Grid, radius: Double, ax: Double, ay: Double, bx: Double, by: Double, emit: (Long) -> Unit) {
        val c = grid.cellSizeM
        val iyMin = ceil((min(ay, by) - radius) / c - 0.5).toInt()
        val iyMax = floor((max(ay, by) + radius) / c - 0.5).toInt()
        for (iy in iyMin..iyMax) {
            val yc = grid.centerOf(iy)
            val range = capsuleRow(ax, ay, bx, by, radius, yc) ?: continue
            val ixMin = ceil(range.first / c - 0.5).toInt()
            val ixMax = floor(range.second / c - 0.5).toInt()
            for (ix in ixMin..ixMax) emit(CellKey.of(ix, iy))
        }
    }

    internal fun capsuleRow(ax: Double, ay: Double, bx: Double, by: Double, r: Double, yc: Double): Pair<Double, Double>? {
        var lo = Double.POSITIVE_INFINITY
        var hi = Double.NEGATIVE_INFINITY

        fun disk(cx: Double, cy: Double) {
            val dy = yc - cy
            if (dy * dy <= r * r) {
                val h = sqrt(r * r - dy * dy)
                lo = min(lo, cx - h)
                hi = max(hi, cx + h)
            }
        }
        disk(ax, ay)
        disk(bx, by)

        val len = hypot(bx - ax, by - ay)
        if (len > 1e-9) {
            val nx = -(by - ay) / len * r
            val ny = (bx - ax) / len * r
            val px = doubleArrayOf(ax + nx, bx + nx, bx - nx, ax - nx)
            val py = doubleArrayOf(ay + ny, by + ny, by - ny, ay - ny)
            for (i in 0 until 4) {
                val j = (i + 1) % 4
                val y0 = py[i]
                val y1 = py[j]
                if ((y0 - yc) * (y1 - yc) > 0) continue
                if (y0 == y1) {
                    if (y0 == yc) {
                        lo = min(lo, min(px[i], px[j]))
                        hi = max(hi, max(px[i], px[j]))
                    }
                    continue
                }
                val x = px[i] + (yc - y0) * (px[j] - px[i]) / (y1 - y0)
                lo = min(lo, x)
                hi = max(hi, x)
            }
        }
        return if (lo <= hi) lo to hi else null
    }
}
