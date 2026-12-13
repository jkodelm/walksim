package com.walksim.app

import android.app.Application
import android.util.Log
import com.walksim.app.core.geo.LatLon
import com.walksim.app.core.geo.Offset
import com.walksim.app.core.security.CenterController
import com.walksim.app.data.Alerts
import com.walksim.app.data.BackupRepository
import com.walksim.app.data.DayStatsStore
import com.walksim.app.data.ExplorationRepository
import com.walksim.app.data.PathsRepository
import com.walksim.app.data.PhotoRepository
import com.walksim.app.data.PlacesRepository
import com.walksim.app.data.StatsRepository
import com.walksim.app.data.UiMessage
import com.walksim.app.data.db.AppDatabase
import com.walksim.app.data.media.MediaStorage
import com.walksim.app.data.prefs.SettingsStore
import com.walksim.app.data.security.Vaults
import com.walksim.app.data.tiles.Tiles
import com.walksim.app.data.tracking.TrackRecorder
import com.walksim.app.data.tracking.TrackingController
import com.walksim.app.ui.map.MapCamera
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@OptIn(ExperimentalCoroutinesApi::class)
class AppContainer(val app: Application, val appVisible: StateFlow<Boolean>) {
    val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e ->
            Log.e("WalkSim", "Background task failed", e)
            post(UiMessage.Info(R.string.operation_failed))
        },
    )

    val writer = Dispatchers.IO.limitedParallelism(1)

    val db = AppDatabase.create(app)
    val settings = SettingsStore.create(app)
    val media = MediaStorage(app)

    private val centers = CenterController(Vaults.create(app))
    val center: StateFlow<LatLon?> = centers.center

    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 16)
    val messages: SharedFlow<UiMessage> = _messages

    val mapFocus = MutableStateFlow<Offset?>(null)

    val mapRecenterTrigger = Channel<Unit>(Channel.CONFLATED)

    val openMapTab = Channel<Unit>(Channel.CONFLATED)

    fun requestOpenMapTab() {
        openMapTab.trySend(Unit)
    }

    var mapCamera: MapCamera? = null

    val tileCacheVersion = MutableStateFlow(0)

    val alerts = Alerts(app, settings, _messages, appVisible)
    private val dayStats = DayStatsStore(db)
    val exploration = ExplorationRepository(db, settings, dayStats, alerts, scope, writer)
    val paths = PathsRepository(db, settings, scope, writer)
    val stats = StatsRepository(db, media, settings, dayStats, exploration, paths, scope, writer)
    val recorder = TrackRecorder(db, settings, exploration, dayStats, paths, alerts, scope, writer)
    val tracking = TrackingController(app, settings, center)
    val places = PlacesRepository(db, media)
    val photos = PhotoRepository(app, db, media, settings) { stats.byDay.value }
    val backup = BackupRepository(app, db, media, settings, centers, exploration, paths, writer)

    init {
        alerts.createChannels()
        scope.launch { runCatching { backup.recoverInterruptedRekey() } }
        exploration.start()
        paths.start()
        recorder.start()
    }

    suspend fun tileCacheBytes(): Long = withContext(Dispatchers.IO) { Tiles.cacheSizeBytes(app) }

    suspend fun clearMapData() {
        withContext(Dispatchers.IO) { Tiles.wipeCache(app) }
        tileCacheVersion.value++
    }

    fun post(message: UiMessage) {
        _messages.tryEmit(message)
    }

    private val busyLabels = MutableStateFlow<List<Int>>(emptyList())

    val busy: StateFlow<Int?> = busyLabels.map { it.lastOrNull() }.stateIn(scope, SharingStarted.Eagerly, null)

    fun runBusy(labelRes: Int, doneRes: Int, failedRes: (Throwable) -> Int = { R.string.operation_failed }, block: suspend () -> Unit) {
        scope.launch {
            val failure = runCatching { withBusy(labelRes) { block() } }.exceptionOrNull()
            if (failure is CancellationException) throw failure
            if (failure != null) Log.e("WalkSim", "Operation failed", failure)
            post(UiMessage.Info(if (failure == null) doneRes else failedRes(failure)))
        }
    }

    suspend fun <T> withBusy(labelRes: Int, block: suspend () -> T): T {
        busyLabels.update { it + labelRes }
        try {
            return block()
        } finally {
            busyLabels.update { list -> list.toMutableList().also { it.remove(labelRes) } }
        }
    }

    fun changeCenter(new: LatLon) {
        runBusy(R.string.busy_changing_center, R.string.center_changed, { R.string.center_change_failed }) {
            val resume = !settings.current.trackingPaused
            tracking.stopForLogout()
            recorder.endSession()
            try {
                backup.rekey(new)
            } finally {
                mapCamera = null
                if (resume) {
                    withTimeoutOrNull(3_000) { tracking.running.first { !it } }
                    tracking.startIfAllowed(app)
                }
            }
        }
    }

    fun setCenter(c: LatLon) {
        mapCamera = null
        try {
            centers.set(c)
        } catch (e: Exception) {
            Log.e("WalkSim", "Cannot save the center point", e)
            post(UiMessage.Info(R.string.center_save_failed))
        }
    }

    fun moveCenterToParis() {
        mapCamera = null
        try {
            centers.moveToParis()
            post(UiMessage.Info(R.string.moved_to_paris))
        } catch (e: Exception) {
            Log.e("WalkSim", "Cannot save the center point", e)
            post(UiMessage.Info(R.string.center_save_failed))
        }
    }

    suspend fun logout() {
        tracking.stopForLogout()
        centers.clear()
        delay(1_000)
        withContext(Dispatchers.IO) { Tiles.wipeCache(app) }
        tileCacheVersion.value++
    }

    suspend fun eraseAll() {
        tracking.stopForLogout()
        recorder.endSession()
        backup.eraseAll()
        logout()
    }
}
