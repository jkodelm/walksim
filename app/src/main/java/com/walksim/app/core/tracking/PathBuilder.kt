package com.walksim.app.core.tracking

import kotlin.math.hypot

class PathGeometry(val solid: List<FloatArray>, val bridges: List<FloatArray>) {
    val isEmpty: Boolean get() = solid.isEmpty() && bridges.isEmpty()

    fun bounds(): FloatArray? {
        if (isEmpty) return null
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for (a in solid + bridges) {
            var i = 0
            while (i < a.size) {
                minX = minOf(minX, a[i]); maxX = maxOf(maxX, a[i])
                minY = minOf(minY, a[i + 1]); maxY = maxOf(maxY, a[i + 1])
                i += 2
            }
        }
        return floatArrayOf(minX, minY, maxX, maxY)
    }

    companion object {
        val EMPTY = PathGeometry(emptyList(), emptyList())
    }
}

class PathBuilder(private val config: FilterConfig, private val simplifyM: Double = 1.5) {
    private var prev: TrackPoint? = null
    private var current = FloatArray(64)
    private var size = 0
    private val solid = ArrayList<FloatArray>()
    private val bridges = ArrayList<FloatArray>()

    fun setPrevious(p: TrackPoint?) {
        prev = p
    }

    fun add(p: TrackPoint) {
        val pr = prev
        val linked = TrackMath.linked(pr, p, config)
        if (linked && !TrackMath.isBridge(pr!!, p, config)) {
            if (size == 0) append(pr)
            append(p)
        } else {
            finish()
            if (linked) bridges += floatArrayOf(pr!!.x.toFloat(), pr.y.toFloat(), p.x.toFloat(), p.y.toFloat())
            append(p)
        }
        prev = p
    }

    fun peek(): PathGeometry {
        val open = if (size > 0) listOf(simplify(current.copyOf(size * 2))) else emptyList()
        return PathGeometry(solid + open, ArrayList(bridges))
    }

    fun build(): PathGeometry {
        finish()
        return PathGeometry(ArrayList(solid), ArrayList(bridges))
    }

    val pointCount: Int get() = size

    private fun append(p: TrackPoint) {
        if (size * 2 + 2 > current.size) current = current.copyOf(current.size * 2)
        current[size * 2] = p.x.toFloat()
        current[size * 2 + 1] = p.y.toFloat()
        size++
    }

    private fun finish() {
        if (size > 0) solid += simplify(current.copyOf(size * 2))
        size = 0
    }

    private fun simplify(a: FloatArray): FloatArray {
        val n = a.size / 2
        if (n <= 2 || simplifyM <= 0) return a
        val keep = BooleanArray(n)
        keep[0] = true
        keep[n - 1] = true
        val stack = ArrayDeque<Int>()
        stack.addLast(0); stack.addLast(n - 1)
        while (stack.isNotEmpty()) {
            val to = stack.removeLast()
            val from = stack.removeLast()
            var best = -1.0
            var idx = -1
            for (i in from + 1 until to) {
                val d = segDist(a, i, from, to)
                if (d > best) { best = d; idx = i }
            }
            if (idx >= 0 && best > simplifyM) {
                keep[idx] = true
                stack.addLast(from); stack.addLast(idx)
                stack.addLast(idx); stack.addLast(to)
            }
        }
        val out = FloatArray(keep.count { it } * 2)
        var j = 0
        for (i in 0 until n) if (keep[i]) {
            out[j++] = a[2 * i]
            out[j++] = a[2 * i + 1]
        }
        return out
    }

    private fun segDist(a: FloatArray, i: Int, from: Int, to: Int): Double {
        val px = a[2 * i].toDouble(); val py = a[2 * i + 1].toDouble()
        val ax = a[2 * from].toDouble(); val ay = a[2 * from + 1].toDouble()
        val bx = a[2 * to].toDouble(); val by = a[2 * to + 1].toDouble()
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0.0) 0.0 else (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0.0, 1.0)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }
}
