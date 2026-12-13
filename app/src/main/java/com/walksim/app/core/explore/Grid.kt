package com.walksim.app.core.explore

import kotlin.math.floor

class Grid(val cellSizeM: Double) {
    val cellAreaM2: Double get() = cellSizeM * cellSizeM

    fun indexOf(v: Double): Int = floor(v / cellSizeM).toInt()
    fun centerOf(i: Int): Double = (i + 0.5) * cellSizeM

    override fun equals(other: Any?) = other is Grid && other.cellSizeM == cellSizeM
    override fun hashCode() = cellSizeM.hashCode()

    companion object {
        const val MIN_CELL_M = 10.0
        const val MAX_CELL_M = 50.0

        fun forDiscoveryWidth(widthM: Int): Grid = Grid(widthM.toDouble().coerceIn(MIN_CELL_M, MAX_CELL_M))
    }
}

object CellKey {
    fun of(ix: Int, iy: Int): Long = (ix.toLong() shl 32) or (iy.toLong() and 0xFFFF_FFFFL)
    fun ix(key: Long): Int = (key shr 32).toInt()
    fun iy(key: Long): Int = key.toInt()
}
