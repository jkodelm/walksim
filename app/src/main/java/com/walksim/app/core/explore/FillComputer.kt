package com.walksim.app.core.explore

object FillComputer {
    const val MAX_BBOX_CELLS = 25_000_000L

    fun filledCells(walked: Set<Long>): HashSet<Long> {
        val filled = HashSet<Long>()
        val seen = HashSet<Long>(walked.size * 2)
        for (start in walked) {
            if (start in seen) continue
            fillComponent(component(start, walked, seen), walked, filled)
        }
        return filled
    }

    fun filledAround(walked: Set<Long>, seeds: Collection<Long>): HashSet<Long> {
        val filled = HashSet<Long>()
        val seen = HashSet<Long>()
        for (start in seeds) {
            if (start !in walked || start in seen) continue
            fillComponent(component(start, walked, seen), walked, filled)
        }
        return filled
    }

    private class Component(val cells: LongArray, val minX: Int, val maxX: Int, val minY: Int, val maxY: Int)

    private fun component(start: Long, walked: Set<Long>, seen: MutableSet<Long>): Component {
        val cells = ArrayList<Long>()
        val stack = ArrayList<Long>()
        var minX = Int.MAX_VALUE; var maxX = Int.MIN_VALUE
        var minY = Int.MAX_VALUE; var maxY = Int.MIN_VALUE
        seen += start
        stack += start
        while (stack.isNotEmpty()) {
            val c = stack.removeAt(stack.size - 1)
            cells += c
            val x = CellKey.ix(c)
            val y = CellKey.iy(c)
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
            for (dx in -1..1) for (dy in -1..1) {
                if (dx == 0 && dy == 0) continue
                val n = CellKey.of(x + dx, y + dy)
                if (n in walked && seen.add(n)) stack += n
            }
        }
        return Component(cells.toLongArray(), minX, maxX, minY, maxY)
    }

    private fun fillComponent(c: Component, walked: Set<Long>, out: MutableSet<Long>) {
        if (c.maxX - c.minX < 2 || c.maxY - c.minY < 2) return
        val w = c.maxX - c.minX + 3
        val h = c.maxY - c.minY + 3
        if (w.toLong() * h > MAX_BBOX_CELLS) return
        val ox = c.minX - 1
        val oy = c.minY - 1

        val wall = Bits(w * h)
        for (cell in c.cells) wall.set((CellKey.iy(cell) - oy) * w + (CellKey.ix(cell) - ox))
        val outside = Bits(w * h)
        scanlineFill(w, h, wall, outside)

        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            if (!wall[i] && !outside[i]) {
                val key = CellKey.of(x + ox, y + oy)
                if (key !in walked) out += key
            }
        }
    }

    private fun scanlineFill(w: Int, h: Int, wall: Bits, visited: Bits) {
        var stack = IntArray(256)
        var sp = 0
        fun push(i: Int) {
            if (sp == stack.size) stack = stack.copyOf(stack.size * 2)
            stack[sp++] = i
        }
        fun free(i: Int) = !wall[i] && !visited[i]

        push(0)
        while (sp > 0) {
            val seed = stack[--sp]
            if (!free(seed)) continue
            val y = seed / w
            val row = y * w
            var x1 = seed - row
            var x2 = x1
            while (x1 > 0 && free(row + x1 - 1)) x1--
            while (x2 < w - 1 && free(row + x2 + 1)) x2++
            for (x in x1..x2) visited.set(row + x)
            for (ny in intArrayOf(y - 1, y + 1)) {
                if (ny < 0 || ny >= h) continue
                val nrow = ny * w
                var inRun = false
                for (x in x1..x2) {
                    if (free(nrow + x)) {
                        if (!inRun) { push(nrow + x); inRun = true }
                    } else inRun = false
                }
            }
        }
    }

    private class Bits(size: Int) {
        private val words = LongArray((size + 63) ushr 6)
        operator fun get(i: Int): Boolean = (words[i ushr 6] and (1L shl (i and 63))) != 0L
        fun set(i: Int) { words[i ushr 6] = words[i ushr 6] or (1L shl (i and 63)) }
    }
}
