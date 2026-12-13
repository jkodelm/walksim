package com.walksim.app.core.tracking

import com.walksim.app.core.geo.Offset
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

sealed interface FilterEvent {
    data class Stored(val point: TrackPoint, val previous: TrackPoint?) : FilterEvent

    data class DwellExtended(val point: TrackPoint, val fromMs: Long) : FilterEvent
}

class TrackFilter(
    private val config: FilterConfig,
    val sessionId: String,
    private val previousSessionLast: TrackPoint?,
    private val lastSessionEndedByUser: Boolean,
    private val days: LocalDays,
) {
    private var lastOrder: Long? = null

    private var sx = 0.0
    private var sy = 0.0
    private var variance = -1.0
    private var lastFixTime = 0L
    private var fixCount = 0

    private var lastSteps: Long? = null
    private var lastStepAt: Long? = null
    private var lastDisplacementAt: Long? = null
    private var moving = false
    private var pendingJump: Fix? = null

    private var anchor: TrackPoint? = null
    private var anchorDwell = 0L
    private var persistedDwell = 0L
    private var lastPersistAt = 0L

    val currentAnchor: TrackPoint? get() = anchor?.copy(dwellUntil = anchorDwell)

    val livePosition: Offset?
        get() {
            val a = anchor
            if (a != null && !moving) return Offset(a.x, a.y)
            return if (variance >= 0) Offset(sx, sy) else null
        }

    val liveAccuracy: Float get() = if (variance >= 0) sqrt(variance).toFloat() else Float.MAX_VALUE

    fun process(fix: Fix): List<FilterEvent> {
        val acc = fix.accuracy ?: return emptyList()
        if (acc.isNaN() || acc > config.maxAccuracyM) return emptyList()
        if (fix.ageMs > config.maxFixAgeMs) return emptyList()
        val last = lastOrder
        if (last != null && fix.order <= last) return emptyList()
        lastOrder = fix.order

        val events = ArrayList<FilterEvent>(2)
        updateSteps(fix)
        moving = isMoving(fix)

        if (variance >= 0 && isJump(fix)) {
            val p = pendingJump
            if (p != null && confirms(p, fix)) {
                pendingJump = null
                resetSmoothing(fix)
                store(fix.time, fix.x, fix.y, acc, connected = false, events)
            } else {
                pendingJump = fix
            }
            return events
        }
        pendingJump = null

        val a = anchor
        if (a != null && fix.time - anchorDwell > config.inSessionGapLimitMs) {
            val gapMs = fix.time - anchorDwell
            val implied = hypot(fix.x - a.x, fix.y - a.y) / max(1.0, gapMs / 1000.0)
            val connected = gapMs <= config.bridgeLimitMs && implied <= config.maxPlausibleSpeedMps &&
                days.dayOf(anchorDwell) == days.dayOf(fix.time)
            resetSmoothing(fix)
            store(fix.time, fix.x, fix.y, acc, connected, events)
            return events
        }

        smooth(fix)
        fixCount++
        if (a == null) {
            if (fixCount >= 2) store(fix.time, sx, sy, liveAccuracy, bridges(fix), events)
            return events
        }
        val d = hypot(sx - a.x, sy - a.y)
        val noSensors = fix.steps == null && !isMovingBySensors(fix)
        val byDisplacement = noSensors && moving && lastDisplacementAt != null
        if ((noSensors && !moving && d >= max(config.displacementMoveM, 2.0 * acc)) || (byDisplacement && d >= max(config.minMoveM, acc.toDouble()))) {
            lastDisplacementAt = fix.time
            moving = true
        }
        if (moving && d >= max(config.minMoveM, sqrt(variance))) {
            store(fix.time, sx, sy, liveAccuracy, connected = true, events)
        } else {
            absorbStatic(fix.time, events)
        }
        return events
    }

    fun finish(): List<FilterEvent> {
        pendingJump = null
        val events = ArrayList<FilterEvent>(1)
        flushDwell(events)
        return events
    }

    private fun updateSteps(fix: Fix) {
        val s = fix.steps ?: return
        val prev = lastSteps
        if (prev != null && s > prev) lastStepAt = fix.time
        lastSteps = s
    }

    private fun isMoving(fix: Fix): Boolean {
        if (isMovingBySensors(fix)) return true
        val movedAt = lastDisplacementAt
        return movedAt != null && fix.time - movedAt <= config.displacementWindowMs
    }

    private fun isMovingBySensors(fix: Fix): Boolean {
        val stepAt = lastStepAt
        if (stepAt != null && fix.time - stepAt <= config.stepWindowMs) return true
        return (fix.speed ?: 0f) >= config.movingSpeedMps
    }

    private fun isJump(fix: Fix): Boolean {
        val dt = max(1.0, (fix.time - lastFixTime) / 1000.0)
        return hypot(fix.x - sx, fix.y - sy) / dt > config.maxPlausibleSpeedMps
    }

    private fun confirms(jump: Fix, n: Fix): Boolean {
        val dt = max(0L, n.time - jump.time) / 1000.0
        val allowed = max(50.0, 2.0 * (n.accuracy ?: 0f)) + 20.0 * dt
        return hypot(n.x - jump.x, n.y - jump.y) <= allowed
    }

    private fun smooth(fix: Fix) {
        if (variance < 0) {
            resetSmoothing(fix)
            return
        }
        val acc = max(1.0, (fix.accuracy ?: 0f).toDouble())
        val dt = max(0L, fix.time - lastFixTime) / 1000.0
        val q = max(config.smoothingSpeedMps, (fix.speed ?: 0f).toDouble())
        variance += dt * q * q
        val k = variance / (variance + acc * acc)
        sx += k * (fix.x - sx)
        sy += k * (fix.y - sy)
        variance *= 1 - k
        lastFixTime = fix.time
    }

    private fun resetSmoothing(fix: Fix) {
        val acc = max(1.0, (fix.accuracy ?: 0f).toDouble())
        sx = fix.x
        sy = fix.y
        variance = acc * acc
        lastFixTime = fix.time
    }

    private fun bridges(fix: Fix): Boolean {
        val l = previousSessionLast ?: return false
        if (lastSessionEndedByUser || config.bridgeLimitMs <= 0) return false
        val gap = fix.time - l.dwellUntil
        if (gap < 0 || gap > config.bridgeLimitMs) return false
        val implied = hypot(fix.x - l.x, fix.y - l.y) / max(1.0, gap / 1000.0)
        if (implied > config.maxPlausibleSpeedMps) return false
        return days.dayOf(l.dwellUntil) == days.dayOf(fix.time)
    }

    private fun absorbStatic(time: Long, events: MutableList<FilterEvent>) {
        anchorDwell = max(anchorDwell, time)
        if (time - lastPersistAt >= config.dwellPersistIntervalMs) {
            flushDwell(events)
            lastPersistAt = time
        }
    }

    private fun flushDwell(events: MutableList<FilterEvent>) {
        val a = anchor ?: return
        if (anchorDwell <= persistedDwell) return
        val updated = a.copy(dwellUntil = anchorDwell)
        events += FilterEvent.DwellExtended(updated, persistedDwell)
        anchor = updated
        persistedDwell = anchorDwell
    }

    private fun store(time: Long, x: Double, y: Double, accuracy: Float, connected: Boolean, events: MutableList<FilterEvent>) {
        flushDwell(events)
        val previous = anchor ?: previousSessionLast
        val p = TrackPoint(sessionId, time, time, x, y, accuracy, connected)
        events += FilterEvent.Stored(p, previous)
        anchor = p
        anchorDwell = time
        persistedDwell = time
        lastPersistAt = time
    }
}
