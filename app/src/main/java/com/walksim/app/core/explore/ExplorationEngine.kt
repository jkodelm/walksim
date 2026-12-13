package com.walksim.app.core.explore

class ExplorationEngine(val grid: Grid, val bufferM: Double, radiusM: Int) {
    val walked = HashSet<Long>()
    val filled = HashSet<Long>()

    private val fillPending = LinkedHashSet<Long>()
    private var fillPendingTouches = false

    var radiusM: Int = radiusM
        private set
    private var totalInCircle = CircleProgress.cellsInCircle(grid, radiusM)
    var exploredInCircle = 0L
        private set

    val coverage: Double get() = CircleProgress.ratio(exploredInCircle, totalInCircle)

    fun isExplored(cell: Long): Boolean = cell in walked || cell in filled

    fun addSegment(ax: Double, ay: Double, bx: Double, by: Double): List<Long> {
        val fresh = ArrayList<Long>()
        WalkRasterizer.cellsForSegment(grid, bufferM, ax, ay, bx, by) { cell -> if (walked.add(cell)) fresh += cell }
        if (fresh.isEmpty()) return fresh
        val freshSet = if (fresh.size > 16) fresh.toHashSet() else null
        for (cell in fresh) {
            if (!filled.remove(cell) && CircleProgress.isInside(grid, cell, radiusM)) exploredInCircle++
            if (!fillPendingTouches && touchesOlder(cell) { freshSet?.contains(it) ?: (it in fresh) }) fillPendingTouches = true
        }
        fillPending.addAll(fresh)
        return fresh
    }

    private inline fun touchesOlder(cell: Long, isFresh: (Long) -> Boolean): Boolean {
        val x = CellKey.ix(cell)
        val y = CellKey.iy(cell)
        for (dx in -1..1) for (dy in -1..1) {
            if (dx == 0 && dy == 0) continue
            val n = CellKey.of(x + dx, y + dy)
            if (n in walked && !isFresh(n)) return true
        }
        return false
    }

    val fillDirty: Boolean get() = fillPending.isNotEmpty()

    fun updateFill(): List<Long> {
        if (fillPending.isEmpty()) return emptyList()
        val touches = fillPendingTouches
        val seeds = ArrayList(fillPending)
        fillPending.clear()
        fillPendingTouches = false
        if (!touches) return emptyList()
        val added = ArrayList<Long>()
        for (cell in FillComputer.filledAround(walked, seeds)) {
            if (filled.add(cell)) {
                added += cell
                if (CircleProgress.isInside(grid, cell, radiusM)) exploredInCircle++
            }
        }
        return added
    }

    fun load(walkedCells: Collection<Long>) {
        walked.clear()
        walked.addAll(walkedCells)
        fillPending.clear()
        fillPendingTouches = false
        filled.clear()
        filled.addAll(FillComputer.filledCells(walked))
        recount()
    }

    fun setRadius(radius: Int) {
        if (radius == radiusM) return
        radiusM = radius
        totalInCircle = CircleProgress.cellsInCircle(grid, radius)
        recount()
    }

    fun coverageFor(radius: Int): Double {
        val explored = CircleProgress.countInside(grid, walked, radius) + CircleProgress.countInside(grid, filled, radius)
        return CircleProgress.ratio(explored, CircleProgress.cellsInCircle(grid, radius))
    }

    private fun recount() {
        exploredInCircle = CircleProgress.countInside(grid, walked, radiusM) + CircleProgress.countInside(grid, filled, radiusM)
    }
}
