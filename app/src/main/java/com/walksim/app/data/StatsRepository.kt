package com.walksim.app.data

import androidx.room.withTransaction
import com.walksim.app.core.stats.DayStats
import com.walksim.app.core.stats.GeneralStats
import com.walksim.app.core.stats.StatsMath
import com.walksim.app.core.tracking.PathGeometry
import com.walksim.app.data.db.AppDatabase
import com.walksim.app.data.db.Totals
import com.walksim.app.data.media.MediaStorage
import com.walksim.app.data.prefs.SettingsStore
import java.time.DayOfWeek
import java.time.temporal.WeekFields
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

class StatsRepository(
    private val db: AppDatabase,
    private val media: MediaStorage,
    private val settings: SettingsStore,
    private val dayStats: DayStatsStore,
    private val exploration: ExplorationRepository,
    private val paths: PathsRepository,
    scope: CoroutineScope,
    private val writer: CoroutineDispatcher,
) {
    val days: StateFlow<List<DayStats>> = db.dayStatsDao().all()
        .map { rows -> rows.map { it.toModel() } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val byDay: StateFlow<Map<Int, DayStats>> = days.map { list -> list.associateBy { it.day } }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    val totals: StateFlow<Totals> = db.dayStatsDao().totals().stateIn(scope, SharingStarted.Eagerly, Totals(0.0, 0L))

    val general: StateFlow<GeneralStats> = days.map { StatsMath.general(it, Days.today(), firstDayOfWeek()) }
        .stateIn(scope, SharingStarted.Eagerly, StatsMath.general(emptyList(), Days.today(), DayOfWeek.MONDAY))

    private fun firstDayOfWeek(): DayOfWeek = WeekFields.of(Locale.getDefault()).firstDayOfWeek

    suspend fun geometry(fromDay: Int, toDay: Int): PathGeometry = paths.geometryFor(fromDay, toDay)

    suspend fun setDayTag(day: Int, tag: String?) {
        withContext(writer) {
            db.dayStatsDao().setTag(day, tag)
        }
    }

    suspend fun clearTag(tag: String) {
        withContext(writer) { db.dayStatsDao().clearTag(tag) }
    }

    suspend fun setDayTagRange(from: Int, to: Int, tag: String?) {
        withContext(writer) {
            db.dayStatsDao().setTagRange(from, to, tag)
        }
    }

    suspend fun deleteDay(day: Int, alsoPhotosAndPins: Boolean = false) {
        val photos = if (alsoPhotosAndPins) db.photoDao().photosOfDay(day) else emptyList()
        val pins = if (alsoPhotosAndPins) db.placeDao().pinsOfDay(day) else emptyList()
        withContext(writer) {
            val local = Days.local()
            val t = db.trackDao()
            val start = local.startOf(day)
            val end = local.startOf(day + 1)
            val prevDay = t.previousDayWithPoints(day)
            val nextDay = t.nextDayWithPoints(day)
            db.withTransaction {
                val firstAfter = t.pointAfter(end - 1)
                val lastOfDay = t.pointBefore(end)
                if (firstAfter != null && lastOfDay != null && lastOfDay.time >= start && firstAfter.connected) t.disconnect(firstAfter.rowId)
                t.deletePointsOfDay(day)
                t.deleteStepsOfDay(day)
                t.clipDwell(start, start - 1)
                db.dayStatsDao().delete(day)
                photos.forEach { db.photoDao().delete(it.id) }
                pins.forEach { db.placeDao().deletePin(it.id) }
            }
            val config = settings.current.filterConfig
            prevDay?.let { dayStats.recomputeDay(it, config, local) }
            nextDay?.let { dayStats.recomputeDay(it, config, local) }
        }
        photos.forEach { media.delete(it.file); runCatching { media.deleteFromGallery(it.galleryId) } }
        pins.forEach { media.delete(it.photo) }
        exploration.afterDayDeleted(day)
        paths.invalidate()
    }
}
