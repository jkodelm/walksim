package com.walksim.app.data

import androidx.room.withTransaction
import com.walksim.app.core.explore.CellKey
import com.walksim.app.core.explore.CompletionTracker
import com.walksim.app.core.explore.ExplorationEngine
import com.walksim.app.core.explore.ExploredShapes
import com.walksim.app.core.explore.FirstWalked
import com.walksim.app.core.explore.Grid
import com.walksim.app.core.tracking.DayAccumulator
import com.walksim.app.core.tracking.TrackMath
import com.walksim.app.core.tracking.TrackPoint
import com.walksim.app.data.db.AppDatabase
import com.walksim.app.data.db.DayStatsEntity
import com.walksim.app.data.db.DerivedMetaEntity
import com.walksim.app.data.db.WalkedCellEntity
import com.walksim.app.data.prefs.SettingsStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ExplorationRepository(
    private val db: AppDatabase,
    private val settings: SettingsStore,
    private val dayStats: DayStatsStore,
    private val alerts: Alerts,
    private val scope: CoroutineScope,
    private val writer: CoroutineDispatcher,
) {
    data class Params(val widthM: Int, val bridgeMinutes: Int) {
        val grid: Grid get() = Grid.forDiscoveryWidth(widthM)

        fun toMeta(): Map<String, String> = mapOf(
            "version" to CACHE_VERSION.toString(),
            "cellSize" to grid.cellSizeM.toString(),
            "discoveryWidth" to widthM.toString(),
            "bridgeMinutes" to bridgeMinutes.toString(),
        )
    }

    data class State(
        val ready: Boolean = false,
        val radiusM: Int = 0,
        val coverage: Double = 0.0,
        val cellAreaM2: Double = 625.0,
        val rebuildProgress: Float? = null,
    )

    class Shapes(val version: Long, val grid: Grid, val tiles: Map<Long, ExploredShapes.TileShape>)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val _shapes = MutableStateFlow(Shapes(0, Grid.forDiscoveryWidth(settings.current.discoveryWidthM), emptyMap()))
    val shapes: StateFlow<Shapes> = _shapes.asStateFlow()

    private var engine: ExplorationEngine? = null
    private var params = currentParams()
    private var generation = 0L
    private val dirtyTiles = HashSet<Long>()
    private var fullBuildInFlight = false
    private val shapeSignal = Channel<Unit>(Channel.CONFLATED)
    private var lastShapeUpdate = 0L

    private fun currentParams() = Params(settings.current.discoveryWidthM, settings.current.bridgeMinutes)

    fun start() {
        scope.launch(writer) { open() }
        scope.launch {
            for (signal in shapeSignal) {
                val wait = lastShapeUpdate + TRACKING_SHAPE_INTERVAL_MS - System.currentTimeMillis()
                if (wait > 0) delay(wait)
                refreshShapes()
            }
        }
        scope.launch {
            settings.settings.map { currentParams() }.distinctUntilChanged().drop(1).collect { rebuild(silent = true) }
        }
        scope.launch {
            settings.settings.map { it.circleRadiusM }.distinctUntilChanged().drop(1).collect { r ->
                withContext(writer) {
                    engine?.setRadius(r)
                    publishState()
                    evaluateCompletion(silent = true)
                }
            }
        }
    }

    private suspend fun open() {
        val meta = db.metaDao().all().associate { it.key to it.value }
        val p = currentParams()
        val hasPoints = db.trackDao().pointCount() > 0
        when {
            meta == p.toMeta() -> {
                val e = ExplorationEngine(p.grid, p.widthM.toDouble(), settings.current.circleRadiusM)
                e.load(db.cellDao().allCells())
                engine = e
                params = p
                publishState()
                rebuildAllShapes()
                evaluateCompletion(silent = true)
            }
            hasPoints || meta.isNotEmpty() -> rebuildLocked(silent = true)
            else -> {
                db.metaDao().putAll(p.toMeta().map { DerivedMetaEntity(it.key, it.value) })
                engine = ExplorationEngine(p.grid, p.widthM.toDouble(), settings.current.circleRadiusM)
                params = p
                publishState()
            }
        }
    }

    suspend fun onStored(p: TrackPoint, prev: TrackPoint?, linked: Boolean): Int {
        val e = engine ?: return 0
        val fresh = if (linked && prev != null) e.addSegment(prev.x, prev.y, p.x, p.y) else e.addSegment(p.x, p.y, p.x, p.y)
        if (fresh.isEmpty()) return 0
        val day = Days.local().dayOf(p.time)
        db.cellDao().insert(fresh.map { WalkedCellEntity(it, day) })
        markDirty(fresh)
        publishState()
        evaluateCompletion(silent = false)
        shapeSignal.trySend(Unit)
        return fresh.size
    }

    private fun markDirty(cells: Collection<Long>) {
        val m = ExploredShapes.MARGIN_CELLS
        for (c in cells) {
            val x = CellKey.ix(c)
            val y = CellKey.iy(c)
            for (dx in intArrayOf(-m, m)) for (dy in intArrayOf(-m, m)) dirtyTiles += ExploredShapes.tileOf(CellKey.of(x + dx, y + dy))
        }
    }

    private fun publishState() {
        val e = engine
        _state.update {
            it.copy(
                ready = e != null,
                radiusM = e?.radiusM ?: settings.current.circleRadiusM,
                coverage = e?.coverage ?: 0.0,
                cellAreaM2 = (e?.grid ?: params.grid).cellAreaM2,
            )
        }
    }

    private fun evaluateCompletion(silent: Boolean) {
        val e = engine ?: return
        val s = settings.current
        val d = CompletionTracker.evaluate(e.radiusM, e.coverage, s.circleAnnouncedRadius, silent)
        if (d.announcedRadius != s.circleAnnouncedRadius) settings.update { it.copy(circleAnnouncedRadius = d.announcedRadius) }
        if (d.alert) alerts.circleCompleted(e.radiusM)
    }

    private suspend fun refreshShapes() {
        val job = withContext(writer) {
            val e = engine ?: return@withContext null
            val filled = e.updateFill()
            if (filled.isNotEmpty()) {
                markDirty(filled)
                publishState()
                evaluateCompletion(silent = false)
            }
            if (fullBuildInFlight) return@withContext null
            val tiles = dirtyTiles.toList()
            dirtyTiles.clear()
            Triple(generation, e.grid, tiles.map { it to ExploredShapes.sample(it, e::isExplored) })
        } ?: return
        lastShapeUpdate = System.currentTimeMillis()
        val (gen, grid, samples) = job
        if (samples.isEmpty()) return
        val built = withContext(Dispatchers.Default) {
            samples.map { (tile, sample) -> tile to sample?.let { ExploredShapes.build(grid, tile, it) } }
        }
        withContext(writer) {
            if (gen != generation) return@withContext
            val old = _shapes.value
            val map = HashMap(old.tiles)
            for ((tile, shape) in built) if (shape == null || shape.isEmpty) map.remove(tile) else map[tile] = shape
            _shapes.value = Shapes(old.version + 1, grid, map)
        }
    }

    private fun rebuildAllShapes() {
        val e = engine ?: return
        e.updateFill()
        dirtyTiles.clear()
        markDirty(e.walked)
        markDirty(e.filled)
        generation++
        fullBuildInFlight = true
        val tiles = dirtyTiles.toList()
        dirtyTiles.clear()
        val gen = generation
        val grid = e.grid
        val samples = tiles.map { it to ExploredShapes.sample(it, e::isExplored) }
        scope.launch(Dispatchers.Default) {
            val built = samples.mapNotNull { (tile, s) -> s?.let { ExploredShapes.build(grid, tile, it) }?.takeIf { !it.isEmpty } }
            withContext(writer) {
                if (gen != generation) return@withContext
                _shapes.value = Shapes(_shapes.value.version + 1, grid, built.associateBy { it.tile })
                lastShapeUpdate = System.currentTimeMillis()
                fullBuildInFlight = false
                if (dirtyTiles.isNotEmpty() || e.fillDirty) shapeSignal.trySend(Unit)
            }
        }
    }

    suspend fun rebuild(silent: Boolean) = withContext(writer) { rebuildLocked(silent) }

    private suspend fun rebuildLocked(silent: Boolean) {
        generation++
        _state.update { it.copy(rebuildProgress = 0f) }
        try {
            val p = currentParams()
            val config = settings.current.filterConfig
            val days = Days.local()
            val e = ExplorationEngine(p.grid, p.widthM.toDouble(), settings.current.circleRadiusM)
            val acc = DayAccumulator(days)
            val firstDay = HashMap<Long, Int>()
            val total = db.trackDao().pointCount().coerceAtLeast(1)
            var done = 0
            var prev: TrackPoint? = null
            var cursorTime = Long.MIN_VALUE
            var cursorRow = Long.MIN_VALUE
            while (true) {
                val page = db.trackDao().page(cursorTime, cursorRow, PAGE)
                if (page.isEmpty()) break
                val pts = page.map { it.toTrackPoint() }
                var accPrev = prev
                for (pt in pts) {
                    acc.addStored(pt, accPrev, TrackMath.linked(accPrev, pt, config))
                    accPrev = pt
                }
                prev = FirstWalked.accumulate(e, pts, prev, config, days, firstDay)
                cursorTime = page.last().time
                cursorRow = page.last().rowId
                done += page.size
                _state.update { it.copy(rebuildProgress = 0.9f * done / total) }
            }
            e.updateFill()
            val newCells = FirstWalked.countsPerDay(firstDay)
            val steps = db.trackDao().stepsPerDay().associate { it.day to it.steps }
            val tags = db.dayStatsDao().allNow().filter { it.tag != null }.associate { it.day to it.tag }
            val rows = (acc.totals.keys + steps.keys + newCells.keys).toSortedSet().map { d ->
                val t = acc.totals[d]
                DayStatsEntity(d, t?.distanceM ?: 0.0, steps[d], t?.activeMs ?: 0L, newCells[d] ?: 0, t?.points ?: 0, tags[d])
            }
            db.withTransaction {
                db.cellDao().clear()
                firstDay.entries.chunked(5_000).forEach { chunk -> db.cellDao().insert(chunk.map { WalkedCellEntity(it.key, it.value) }) }
                db.dayStatsDao().clear()
                rows.chunked(1_000).forEach { db.dayStatsDao().upsertAll(it) }
                db.metaDao().clear()
                db.metaDao().putAll(p.toMeta().map { DerivedMetaEntity(it.key, it.value) })
            }
            engine = e
            params = p
            publishState()
            rebuildAllShapes()
            evaluateCompletion(silent)
        } finally {
            _state.update { it.copy(rebuildProgress = null) }
        }
    }

    suspend fun afterDayDeleted(day: Int) = withContext(writer) {
        val e0 = engine ?: return@withContext rebuildLocked(silent = true)
        val days = Days.local()
        val config = settings.current.filterConfig
        db.cellDao().deleteFrom(day)
        val e = ExplorationEngine(e0.grid, e0.bufferM, e0.radiusM)
        for (c in db.cellDao().cellsBefore(day)) e.walked += c
        val start = days.startOf(day + 1)
        var prev = db.trackDao().pointBefore(start)?.toTrackPoint()
        val firstDay = HashMap<Long, Int>()
        var cursorTime = start - 1
        var cursorRow = Long.MAX_VALUE
        while (true) {
            val page = db.trackDao().page(cursorTime, cursorRow, PAGE)
            if (page.isEmpty()) break
            prev = FirstWalked.accumulate(e, page.map { it.toTrackPoint() }, prev, config, days, firstDay)
            cursorTime = page.last().time
            cursorRow = page.last().rowId
        }
        db.withTransaction {
            firstDay.entries.chunked(5_000).forEach { chunk -> db.cellDao().insert(chunk.map { WalkedCellEntity(it.key, it.value) }) }
            db.dayStatsDao().resetNewCellsFrom(day)
            for (c in db.cellDao().countsFrom(day)) db.dayStatsDao().setNewCells(c.day, c.count)
        }
        e.load(HashSet(e.walked))
        engine = e
        publishState()
        rebuildAllShapes()
        evaluateCompletion(silent = true)
    }

    suspend fun clearAll() = withContext(writer) {
        db.cellDao().clear()
        val p = currentParams()
        db.metaDao().clear()
        db.metaDao().putAll(p.toMeta().map { DerivedMetaEntity(it.key, it.value) })
        engine = ExplorationEngine(p.grid, p.widthM.toDouble(), settings.current.circleRadiusM)
        params = p
        generation++
        fullBuildInFlight = false
        dirtyTiles.clear()
        _shapes.value = Shapes(_shapes.value.version + 1, p.grid, emptyMap())
        publishState()
        evaluateCompletion(silent = true)
    }

    suspend fun coverageFor(radiusM: Int): Double = withContext(writer) { engine?.coverageFor(radiusM) ?: 0.0 }

    companion object {
        const val CACHE_VERSION = 1
        const val TRACKING_SHAPE_INTERVAL_MS = 10_000L
        private const val PAGE = 2_000
    }
}
