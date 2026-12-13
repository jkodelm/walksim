package com.walksim.app.core.explore

import kotlin.math.abs
import kotlin.math.hypot
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Envelope
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.GeometryFactory
import org.locationtech.jts.geom.LineString
import org.locationtech.jts.geom.Polygon
import org.locationtech.jts.operation.buffer.BufferOp
import org.locationtech.jts.operation.buffer.BufferParameters
import org.locationtech.jts.operation.union.CascadedPolygonUnion

object ExploredShapes {
    const val TILE_CELLS = 32
    const val MARGIN_CELLS = 3

    val LOD_TOLERANCE_M = doubleArrayOf(0.5, 2.5, 10.0)

    fun lodForZoom(zoom: Double): Int = when {
        zoom >= 16.0 -> 0
        zoom >= 14.0 -> 1
        else -> 2
    }

    private val factory = GeometryFactory()
    private val params = BufferParameters(4, BufferParameters.CAP_ROUND, BufferParameters.JOIN_ROUND, 5.0)

    fun tileOf(cell: Long): Long = CellKey.of(Math.floorDiv(CellKey.ix(cell), TILE_CELLS), Math.floorDiv(CellKey.iy(cell), TILE_CELLS))

    fun tileEnvelope(grid: Grid, tile: Long): Envelope {
        val s = TILE_CELLS * grid.cellSizeM
        val x0 = CellKey.ix(tile) * s
        val y0 = CellKey.iy(tile) * s
        return Envelope(x0, x0 + s, y0, y0 + s)
    }

    fun sample(tile: Long, isExplored: (Long) -> Boolean): BooleanArray? {
        val n = TILE_CELLS + 2 * MARGIN_CELLS
        val ox = CellKey.ix(tile) * TILE_CELLS - MARGIN_CELLS
        val oy = CellKey.iy(tile) * TILE_CELLS - MARGIN_CELLS
        val out = BooleanArray(n * n)
        var any = false
        for (j in 0 until n) for (i in 0 until n) {
            if (isExplored(CellKey.of(ox + i, oy + j))) {
                out[j * n + i] = true
                any = true
            }
        }
        return if (any) out else null
    }

    class TileShape(val tile: Long, val lods: List<List<FloatArray>>) {
        val isEmpty: Boolean get() = lods[0].isEmpty()
    }

    fun build(grid: Grid, tile: Long, sample: BooleanArray): TileShape {
        val n = TILE_CELLS + 2 * MARGIN_CELLS
        val c = grid.cellSizeM
        val ox = CellKey.ix(tile) * TILE_CELLS - MARGIN_CELLS
        val oy = CellKey.iy(tile) * TILE_CELLS - MARGIN_CELLS

        val rects = ArrayList<Polygon>()
        val open = HashMap<Long, Int>()
        for (j in 0..n) {
            val runs = HashMap<Long, Int>()
            if (j < n) {
                var i = 0
                while (i < n) {
                    if (!sample[j * n + i]) { i++; continue }
                    val start = i
                    while (i < n && sample[j * n + i]) i++
                    val key = CellKey.of(start, i - 1)
                    runs[key] = open.remove(key) ?: j
                }
            }
            for ((key, from) in open) rects += rect(grid, ox + CellKey.ix(key), oy + from, ox + CellKey.iy(key), oy + j - 1)
            open.clear()
            open.putAll(runs)
        }
        if (rects.isEmpty()) return TileShape(tile, LOD_TOLERANCE_M.map { emptyList() })

        val union = CascadedPolygonUnion.union(rects) ?: return TileShape(tile, LOD_TOLERANCE_M.map { emptyList() })
        val closeR = 0.45 * c
        val openR = 0.30 * c
        var g: Geometry = BufferOp.bufferOp(union, closeR, params)
        g = BufferOp.bufferOp(g, -closeR, params)
        g = BufferOp.bufferOp(g, -openR, params)
        g = BufferOp.bufferOp(g, openR, params)

        val env = tileEnvelope(grid, tile)
        val box = factory.toGeometry(env)
        val clipped = try {
            g.intersection(box)
        } catch (e: RuntimeException) {
            g.buffer(0.0).intersection(box)
        }
        val rings = ArrayList<DoubleArray>()
        for (i in 0 until clipped.numGeometries) {
            val p = clipped.getGeometryN(i) as? Polygon ?: continue
            if (p.isEmpty) continue
            p.normalize()
            rings += flatten(p.exteriorRing)
            for (h in 0 until p.numInteriorRing) rings += flatten(p.getInteriorRingN(h))
        }
        val eps = 1e-6 * c
        val pinned = { x: Double, y: Double ->
            abs(x - env.minX) < eps || abs(x - env.maxX) < eps || abs(y - env.minY) < eps || abs(y - env.maxY) < eps
        }
        val lods = LOD_TOLERANCE_M.map { tol ->
            rings.mapNotNull { r -> RingSimplifier.simplify(r, tol, pinned)?.let { toFloats(it) } }
        }
        return TileShape(tile, lods)
    }

    private fun rect(grid: Grid, ix0: Int, iy0: Int, ix1: Int, iy1: Int): Polygon {
        val c = grid.cellSizeM
        val x0 = ix0 * c
        val y0 = iy0 * c
        val x1 = (ix1 + 1) * c
        val y1 = (iy1 + 1) * c
        return factory.createPolygon(arrayOf(Coordinate(x0, y0), Coordinate(x1, y0), Coordinate(x1, y1), Coordinate(x0, y1), Coordinate(x0, y0)))
    }

    private fun flatten(ring: LineString): DoubleArray {
        val cs = ring.coordinates
        val a = DoubleArray(cs.size * 2)
        for (i in cs.indices) {
            a[2 * i] = cs[i].x
            a[2 * i + 1] = cs[i].y
        }
        return a
    }

    private fun toFloats(a: DoubleArray) = FloatArray(a.size) { a[it].toFloat() }

    fun area(rings: List<FloatArray>): Double {
        var total = 0.0
        for (r in rings) {
            var s = 0.0
            val n = r.size / 2
            for (i in 0 until n - 1) s += r[2 * i].toDouble() * r[2 * i + 3] - r[2 * i + 2].toDouble() * r[2 * i + 1]
            total += s / 2
        }
        return -total
    }
}

object RingSimplifier {
    fun simplify(ring: DoubleArray, tolerance: Double, pinned: (Double, Double) -> Boolean): DoubleArray? {
        val n = ring.size / 2 - 1
        if (n < 3) return null
        val keep = BooleanArray(n)
        var anchors = 0
        for (i in 0 until n) if (pinned(ring[2 * i], ring[2 * i + 1])) { keep[i] = true; anchors++ }
        if (anchors == 0) {
            keep[0] = true
            var far = 0
            var best = -1.0
            for (i in 1 until n) {
                val d = hypot(ring[2 * i] - ring[0], ring[2 * i + 1] - ring[1])
                if (d > best) { best = d; far = i }
            }
            keep[far] = true
        } else if (anchors == 1) {
            val a = keep.indexOfFirst { it }
            keep[(a + n / 2) % n] = true
        }
        val kept = keep.indices.filter { keep[it] }
        for (k in kept.indices) {
            val from = kept[k]
            val to = kept[(k + 1) % kept.size]
            dp(ring, n, from, to, tolerance, keep)
        }
        val count = keep.count { it }
        if (count < 3) return null
        val out = DoubleArray((count + 1) * 2)
        var j = 0
        for (i in 0 until n) if (keep[i]) {
            out[2 * j] = ring[2 * i]
            out[2 * j + 1] = ring[2 * i + 1]
            j++
        }
        out[2 * count] = out[0]
        out[2 * count + 1] = out[1]
        return out
    }

    private fun dp(r: DoubleArray, n: Int, from: Int, to: Int, tol: Double, keep: BooleanArray) {
        val len = (to - from + n) % n
        if (len <= 1) return
        val ax = r[2 * from]; val ay = r[2 * from + 1]
        val bx = r[2 * to]; val by = r[2 * to + 1]
        var best = -1.0
        var bestIdx = -1
        var k = 1
        while (k < len) {
            val i = (from + k) % n
            val d = segDist(r[2 * i], r[2 * i + 1], ax, ay, bx, by)
            if (d > best) { best = d; bestIdx = i }
            k++
        }
        if (best > tol && bestIdx >= 0) {
            keep[bestIdx] = true
            dp(r, n, from, bestIdx, tol, keep)
            dp(r, n, bestIdx, to, tol, keep)
        }
    }

    private fun segDist(px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double): Double {
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0.0) 0.0 else (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0.0, 1.0)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }
}
