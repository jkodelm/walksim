package com.walksim.app.core.photos

import com.walksim.app.core.geo.Offset
import com.walksim.app.core.tracking.TrackPoint
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot

enum class LocationSource(val code: String) {
    EXIF("exif"),
    TRACK("track"),
    MANUAL("manual");

    companion object {
        fun of(code: String?): LocationSource? = entries.firstOrNull { it.code == code }
    }
}

data class PhotoLocation(val x: Double, val y: Double, val source: LocationSource)

object PhotoLocator {
    const val MAX_TRACK_GAP_MS = 10 * 60_000L

    fun timeDistance(p: TrackPoint, t: Long): Long = when {
        t < p.time -> p.time - t
        t > p.dwellUntil -> t - p.dwellUntil
        else -> 0L
    }

    fun resolve(exif: Offset?, captureTime: Long, before: TrackPoint?, after: TrackPoint?): PhotoLocation? {
        if (exif != null) return PhotoLocation(exif.x, exif.y, LocationSource.EXIF)
        val best = listOfNotNull(before, after).minByOrNull { timeDistance(it, captureTime) } ?: return null
        if (timeDistance(best, captureTime) > MAX_TRACK_GAP_MS) return null
        return PhotoLocation(best.x, best.y, LocationSource.TRACK)
    }
}

object MarkerClustering {
    data class Item(val id: String, val px: Double, val py: Double)

    class Cluster(val ids: List<String>, val px: Double, val py: Double) {
        val size: Int get() = ids.size
    }

    fun cluster(items: List<Item>, thresholdPx: Double): List<Cluster> {
        if (items.isEmpty()) return emptyList()
        class Acc(val seedX: Double, val seedY: Double) {
            val ids = ArrayList<String>()
            var sx = 0.0
            var sy = 0.0
        }
        val buckets = HashMap<Long, MutableList<Acc>>()
        val all = ArrayList<Acc>()
        fun bucket(v: Double) = floor(v / thresholdPx).toInt()
        fun key(bx: Int, by: Int) = (bx.toLong() shl 32) or (by.toLong() and 0xFFFF_FFFFL)
        for (item in items) {
            val bx = bucket(item.px)
            val by = bucket(item.py)
            var target: Acc? = null
            var bestD = Double.MAX_VALUE
            for (dx in -1..1) for (dy in -1..1) {
                for (acc in buckets[key(bx + dx, by + dy)].orEmpty()) {
                    if (abs(acc.seedX - item.px) > thresholdPx || abs(acc.seedY - item.py) > thresholdPx) continue
                    val d = hypot(acc.seedX - item.px, acc.seedY - item.py)
                    if (d < thresholdPx && d < bestD) { bestD = d; target = acc }
                }
            }
            val acc = target ?: Acc(item.px, item.py).also {
                all += it
                buckets.getOrPut(key(bx, by)) { ArrayList() } += it
            }
            acc.ids += item.id
            acc.sx += item.px
            acc.sy += item.py
        }
        return all.map { Cluster(it.ids, it.sx / it.ids.size, it.sy / it.ids.size) }
    }
}
