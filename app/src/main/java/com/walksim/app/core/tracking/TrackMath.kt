package com.walksim.app.core.tracking

import java.util.TreeMap
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

object TrackMath {
    const val STRIDE_M = 0.75

    fun estimatedSteps(distanceM: Double): Int = (distanceM / STRIDE_M).toInt()

    fun distance(a: TrackPoint, b: TrackPoint): Double = hypot(b.x - a.x, b.y - a.y)

    fun isBridge(prev: TrackPoint, p: TrackPoint, config: FilterConfig): Boolean =
        p.sessionId != prev.sessionId || p.time - prev.dwellUntil > config.inSessionAlwaysConnectGapMs

    fun linked(prev: TrackPoint?, p: TrackPoint, config: FilterConfig): Boolean {
        if (prev == null || !p.connected) return false
        if (!isBridge(prev, p, config)) return true
        return config.bridgeLimitMs > 0 && p.time - prev.dwellUntil <= config.bridgeLimitMs
    }

    fun dayTotals(points: Iterable<TrackPoint>, before: TrackPoint?, config: FilterConfig, days: LocalDays): Map<Int, DayTotals> {
        val acc = DayAccumulator(days)
        var prev = before
        for (p in points) {
            acc.addStored(p, prev, linked(prev, p, config))
            prev = p
        }
        return acc.totals
    }

    fun runs(points: List<TrackPoint>, before: TrackPoint?, config: FilterConfig): List<Run> {
        val out = ArrayList<Run>()
        var current: MutableList<TrackPoint>? = null
        var bridges: MutableList<Boolean>? = null
        var prev = before
        for (p in points) {
            val link = linked(prev, p, config)
            if (link && current != null) {
                current += p
                bridges!! += isBridge(prev!!, p, config)
            } else if (link) {
                current = arrayListOf(prev!!, p)
                bridges = arrayListOf(isBridge(prev, p, config))
            } else {
                if (current != null) out += Run(current, bridges!!)
                current = arrayListOf(p)
                bridges = arrayListOf()
            }
            prev = p
        }
        if (current != null) out += Run(current, bridges!!)
        return out
    }

    class Run(val points: List<TrackPoint>, val bridge: List<Boolean>)
}

class DayTotals(var distanceM: Double = 0.0, var activeMs: Long = 0L, var points: Int = 0) {
    override fun equals(other: Any?): Boolean =
        other is DayTotals && other.activeMs == activeMs && other.points == points && kotlin.math.abs(other.distanceM - distanceM) < 1e-6

    override fun hashCode(): Int = activeMs.hashCode() * 31 + points

    override fun toString(): String = "DayTotals(distanceM=$distanceM, activeMs=$activeMs, points=$points)"
}

class DayAccumulator(private val days: LocalDays) {
    val totals = TreeMap<Int, DayTotals>()

    private fun of(day: Int) = totals.getOrPut(day) { DayTotals() }

    fun addInterval(from: Long, to: Long) {
        if (to <= from) return
        var start = from
        var day = days.dayOf(start)
        while (start < to) {
            val next = days.startOf(day + 1)
            val end = min(to, next)
            if (end > start) of(day).activeMs += end - start
            start = max(start, next)
            day++
        }
    }

    fun addStored(p: TrackPoint, prev: TrackPoint?, linked: Boolean) {
        val day = days.dayOf(p.time)
        of(day).points += 1
        if (linked && prev != null) {
            of(day).distanceM += TrackMath.distance(prev, p)
            addInterval(prev.dwellUntil, p.time)
        }
        addInterval(p.time, p.dwellUntil)
    }

    fun addDwell(from: Long, to: Long) = addInterval(from, to)
}
