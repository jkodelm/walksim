package com.walksim.app.core.places

import kotlin.math.hypot

class DestinationWatcher(private val reachRadiusM: Double = REACH_RADIUS_M) {
    data class Target(val id: String, val x: Double, val y: Double)

    private var targets: List<Target> = emptyList()
    private var minX = 0.0
    private var maxX = 0.0
    private var minY = 0.0
    private var maxY = 0.0

    fun setTargets(list: List<Target>) {
        targets = list
        if (list.isEmpty()) return
        minX = list.minOf { it.x } - reachRadiusM
        maxX = list.maxOf { it.x } + reachRadiusM
        minY = list.minOf { it.y } - reachRadiusM
        maxY = list.maxOf { it.y } + reachRadiusM
    }

    val size: Int get() = targets.size

    fun check(x: Double, y: Double): List<String> {
        if (targets.isEmpty() || x < minX || x > maxX || y < minY || y > maxY) return emptyList()
        val r = reachRadiusM
        val reached = targets.filter { t ->
            val dx = t.x - x
            val dy = t.y - y
            dx in -r..r && dy in -r..r && hypot(dx, dy) <= r
        }
        if (reached.isNotEmpty()) setTargets(targets - reached.toSet())
        return reached.map { it.id }
    }

    companion object {
        const val REACH_RADIUS_M = 30.0
    }
}

object ReachedQueue {
    data class Item(val id: String, val reachedAt: Long?, val acknowledged: Boolean)

    fun <T> pending(items: List<T>, info: (T) -> Item): List<T> =
        items.filter { val i = info(it); i.reachedAt != null && !i.acknowledged }
            .sortedBy { info(it).reachedAt }
}
