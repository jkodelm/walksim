package com.walksim.app.data

import android.util.LruCache
import com.walksim.app.core.tracking.PathBuilder
import com.walksim.app.core.tracking.PathGeometry
import com.walksim.app.core.tracking.TrackPoint
import com.walksim.app.data.db.AppDatabase
import com.walksim.app.data.prefs.PathRange
import com.walksim.app.data.prefs.SettingsStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PathsRepository(
    private val db: AppDatabase,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val writer: CoroutineDispatcher,
) {
    class MapPaths(val baseVersion: Long, val base: PathGeometry, val live: PathGeometry, val version: Long)

    private val _paths = MutableStateFlow(MapPaths(0, PathGeometry.EMPTY, PathGeometry.EMPTY, 0))
    val paths: StateFlow<MapPaths> = _paths.asStateFlow()

    private val _dataVersion = MutableStateFlow(0L)
    val dataVersion: StateFlow<Long> = _dataVersion.asStateFlow()

    private var range = PathRange.ALL
    private var loadedForDay = 0
    private var from = Long.MIN_VALUE
    private var live: PathBuilder? = null
    private var counter = 0L

    private val cache = LruCache<String, PathGeometry>(24)

    fun start() {
        scope.launch {
            settings.settings.map { it.layers.paths }.distinctUntilChanged().collect { r ->
                withContext(writer) {
                    range = r
                    reload()
                }
            }
        }
    }

    private suspend fun reload() {
        val days = Days.local()
        val today = Days.today()
        loadedForDay = today
        val config = settings.current.filterConfig
        if (range == PathRange.OFF) {
            from = Long.MAX_VALUE
            live = null
            publish(PathGeometry.EMPTY, null)
            return
        }
        from = range.days?.let { days.startOf(today - it + 1) } ?: Long.MIN_VALUE
        val builder = PathBuilder(config)
        builder.setPrevious(if (from == Long.MIN_VALUE) null else db.trackDao().pointBefore(from)?.toTrackPoint())
        var last: TrackPoint? = null
        streamPoints(from, Long.MAX_VALUE) { p -> builder.add(p); last = p }
        val base = builder.build()
        live = PathBuilder(config).also { it.setPrevious(last) }
        publish(base, live)
    }

    private fun publish(base: PathGeometry?, liveBuilder: PathBuilder?) {
        counter++
        val old = _paths.value
        _paths.value = MapPaths(
            baseVersion = if (base != null) counter else old.baseVersion,
            base = base ?: old.base,
            live = liveBuilder?.peek() ?: PathGeometry.EMPTY,
            version = counter,
        )
    }

    private suspend fun streamPoints(from: Long, to: Long, onPoint: (TrackPoint) -> Unit) {
        var cursorTime = from - 1
        var cursorRow = Long.MAX_VALUE
        if (from == Long.MIN_VALUE) { cursorTime = Long.MIN_VALUE; cursorRow = Long.MIN_VALUE }
        while (true) {
            val page = db.trackDao().page(cursorTime, cursorRow, 2_000)
            if (page.isEmpty()) break
            for (pe in page) {
                if (pe.time >= to) return
                onPoint(pe.toTrackPoint())
            }
            cursorTime = page.last().time
            cursorRow = page.last().rowId
        }
    }

    suspend fun onStored(p: TrackPoint, prev: TrackPoint?) {
        _dataVersion.value++
        if (range == PathRange.OFF) return
        if (Days.today() != loadedForDay || p.time < from) {
            reload()
            return
        }
        val b = live ?: return
        b.setPrevious(prev)
        b.add(p)
        if (b.pointCount > LIVE_FOLD_POINTS) reload() else publish(null, b)
    }

    suspend fun invalidate() = withContext(writer) {
        _dataVersion.value++
        reload()
    }

    suspend fun geometryFor(fromDay: Int, toDay: Int): PathGeometry {
        val key = "$fromDay-$toDay-${_dataVersion.value}-${settings.current.bridgeMinutes}"
        cache.get(key)?.let { return it }
        val result = withContext(writer) {
            val days = Days.local()
            val start = days.startOf(fromDay)
            val end = days.startOf(toDay + 1)
            val builder = PathBuilder(settings.current.filterConfig)
            builder.setPrevious(db.trackDao().pointBefore(start)?.toTrackPoint())
            streamPoints(start, end) { builder.add(it) }
            builder.build()
        }
        cache.put(key, result)
        return result
    }

    private companion object {
        const val LIVE_FOLD_POINTS = 1_500
    }
}
