package com.walksim.app.data.tracking

import android.location.Location
import android.os.SystemClock
import com.walksim.app.core.geo.LatLon
import com.walksim.app.core.geo.LocalProjection
import com.walksim.app.core.geo.Offset
import com.walksim.app.core.places.DestinationWatcher
import com.walksim.app.core.tracking.DayAccumulator
import com.walksim.app.core.tracking.FilterEvent
import com.walksim.app.core.tracking.Fix
import com.walksim.app.core.tracking.LocalDays
import com.walksim.app.core.tracking.TrackFilter
import com.walksim.app.core.tracking.TrackMath
import com.walksim.app.core.tracking.TrackPoint
import com.walksim.app.data.Alerts
import com.walksim.app.data.DayStatsStore
import com.walksim.app.data.ExplorationRepository
import com.walksim.app.data.PathsRepository
import com.walksim.app.data.db.AppDatabase
import com.walksim.app.data.db.PointEntity
import com.walksim.app.data.db.StepsEntity
import com.walksim.app.data.prefs.SettingsStore
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TrackRecorder(
    private val db: AppDatabase,
    private val settings: SettingsStore,
    private val exploration: ExplorationRepository,
    private val dayStats: DayStatsStore,
    private val paths: PathsRepository,
    private val alerts: Alerts,
    private val scope: CoroutineScope,
    private val writer: CoroutineDispatcher,
) {
    data class LiveFix(val offset: Offset, val accuracy: Float, val time: Long, val goodAt: Long = 0L)

    private val _lastFix = MutableStateFlow<LiveFix?>(null)
    val lastFix: StateFlow<LiveFix?> = _lastFix.asStateFlow()

    private var filter: TrackFilter? = null
    private var days = LocalDays()
    private var lastGoodAt = 0L
    private val watcher = DestinationWatcher()
    private var destinationNames: Map<String, String> = emptyMap()
    private val pendingSteps = HashMap<Int, Int>()
    private var lastStepFlush = 0L

    @Volatile private var projection: LocalProjection? = null
    @Volatile private var counterLast: Float? = null
    @Volatile private var hasDetector = false
    @Volatile private var hasCounter = false
    private val detectorSteps = AtomicLong(0)
    private val counterSteps = AtomicLong(0)

    fun start() {
        scope.launch {
            db.placeDao().destinations().collect { all ->
                val toGo = all.filter { it.reachedAt == null }
                withContext(writer) {
                    destinationNames = toGo.associate { it.id to it.name }
                    refreshDestinationTargets()
                }
            }
        }
    }

    suspend fun startSession(center: LatLon, detector: Boolean, counter: Boolean) = withContext(writer) {
        val s = settings.current
        val last = db.trackDao().lastPoint()?.toTrackPoint()
        val endedByUser = s.lastSessionEndedByUser
        settings.update { it.copy(lastSessionEndedByUser = false) }
        days = LocalDays()
        lastGoodAt = 0L
        hasDetector = detector
        hasCounter = counter
        counterLast = null
        detectorSteps.set(0)
        counterSteps.set(0)
        pendingSteps.clear()
        filter = TrackFilter(s.filterConfig, UUID.randomUUID().toString(), last, endedByUser, days)
        projection = LocalProjection(center)
        refreshDestinationTargets()
    }

    fun setStepSources(detector: Boolean, counter: Boolean) {
        if (detector && !hasDetector) detectorSteps.set(0)
        hasDetector = detector
        hasCounter = counter
    }

    suspend fun endSession() = withContext(writer) {
        _lastFix.value = null
        val f = filter ?: return@withContext
        apply(f, f.finish())
        flushSteps(force = true)
        filter = null
        projection = null
    }

    suspend fun restartForCenter(center: LatLon) {
        val det = hasDetector
        val cnt = hasCounter
        endSession()
        settings.update { it.copy(lastSessionEndedByUser = true) }
        startSession(center, detector = det, counter = cnt)
    }

    suspend fun currentAnchor(): TrackPoint? = withContext(writer) { filter?.currentAnchor }

    fun onLocation(loc: Location) {
        val proj = projection ?: return
        val ageMs = ((SystemClock.elapsedRealtimeNanos() - loc.elapsedRealtimeNanos) / 1_000_000L).coerceAtLeast(0L)
        val time = System.currentTimeMillis() - ageMs
        val offset = proj.toOffset(loc.latitude, loc.longitude)
        val accuracy = if (loc.hasAccuracy()) loc.accuracy else null
        val steps = when {
            hasDetector -> detectorSteps.get()
            hasCounter && counterLast != null -> counterSteps.get()
            else -> null
        }
        val fix = Fix(time, ageMs, loc.elapsedRealtimeNanos, offset.x, offset.y, accuracy, if (loc.hasSpeed()) loc.speed else null, steps)
        scope.launch(writer) {
            val f = filter ?: return@launch
            apply(f, f.process(fix))
            val config = settings.current.filterConfig
            if (accuracy != null && accuracy <= config.maxAccuracyM && ageMs <= config.maxFixAgeMs) {
                lastGoodAt = fix.order / 1_000_000L
            }
            _lastFix.value = f.livePosition?.let { LiveFix(it, f.liveAccuracy, time, lastGoodAt) }
                ?: LiveFix(offset, accuracy ?: Float.MAX_VALUE, time, lastGoodAt)
            flushSteps(force = false)
        }
    }

    fun onStepDetected() {
        detectorSteps.incrementAndGet()
    }

    fun onStepCounter(value: Float) {
        val last = counterLast
        counterLast = value
        if (last == null || value < last) return
        val delta = (value - last).toInt()
        if (delta <= 0) return
        counterSteps.addAndGet(delta.toLong())
        val day = days.dayOf(System.currentTimeMillis())
        scope.launch(writer) { pendingSteps[day] = (pendingSteps[day] ?: 0) + delta }
    }

    private suspend fun apply(f: TrackFilter, events: List<FilterEvent>) {
        val config = settings.current.filterConfig
        for (e in events) when (e) {
            is FilterEvent.Stored -> {
                val p = e.point
                val prev = e.previous
                val day = days.dayOf(p.time)
                if (db.trackDao().insertPoint(PointEntity.of(p, day)) == -1L) continue
                val linked = TrackMath.linked(prev, p, config)
                val acc = DayAccumulator(days)
                acc.addStored(p, prev, linked)
                val newCells = exploration.onStored(p, prev, linked)
                dayStats.add(acc.totals, if (newCells > 0) mapOf(day to newCells) else emptyMap())
                paths.onStored(p, prev)
                checkDestinations(p)
            }
            is FilterEvent.DwellExtended -> {
                val p = e.point
                db.trackDao().updateDwell(p.sessionId, p.time, p.dwellUntil)
                val acc = DayAccumulator(days)
                acc.addDwell(e.fromMs, p.dwellUntil)
                dayStats.add(acc.totals)
            }
        }
    }

    private suspend fun checkDestinations(p: TrackPoint) {
        for (id in watcher.check(p.x, p.y)) {
            val name = destinationNames[id] ?: continue
            db.placeDao().markReached(id, p.time, name)
            alerts.destinationReached(id, name)
        }
    }

    private suspend fun refreshDestinationTargets() {
        val toGo = db.placeDao().allDestinations().filter { it.reachedAt == null }
        watcher.setTargets(toGo.map { d -> DestinationWatcher.Target(d.id, d.x, d.y) })
        destinationNames = toGo.associate { it.id to it.name }
    }

    private suspend fun flushSteps(force: Boolean) {
        val now = System.currentTimeMillis()
        if (pendingSteps.isEmpty() || (!force && now - lastStepFlush < STEP_FLUSH_MS)) return
        lastStepFlush = now
        val session = filter?.sessionId ?: return
        val dao = db.trackDao()
        for ((day, n) in pendingSteps) {
            val old = dao.steps(session, day)?.steps ?: 0
            dao.upsertSteps(StepsEntity(session, day, old + n))
        }
        dayStats.add(emptyMap(), steps = HashMap(pendingSteps))
        pendingSteps.clear()
    }

    private companion object {
        const val STEP_FLUSH_MS = 30_000L
    }
}
