package com.walksim.app.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.walksim.app.core.backup.BDestination
import com.walksim.app.core.backup.BPhoto
import com.walksim.app.core.backup.BPin
import com.walksim.app.core.backup.BPoint
import com.walksim.app.core.backup.BSettings
import com.walksim.app.core.backup.BSteps
import com.walksim.app.core.backup.BDayTag
import com.walksim.app.core.backup.BackupCodec
import com.walksim.app.core.backup.BackupData
import com.walksim.app.core.backup.BackupManifest
import com.walksim.app.core.backup.BackupMerge
import com.walksim.app.core.backup.ExistingIds
import com.walksim.app.core.backup.ImportSummary
import com.walksim.app.core.explore.CircleProgress
import com.walksim.app.core.export.Exporters
import com.walksim.app.core.geo.LatLon
import com.walksim.app.core.geo.LocalProjection
import com.walksim.app.core.geo.Offset
import com.walksim.app.core.photos.PhotoLocator
import com.walksim.app.core.places.ReachedQueue
import com.walksim.app.core.security.CenterController
import com.walksim.app.core.security.PastCenter
import com.walksim.app.core.stats.DayStats
import com.walksim.app.core.stats.GeneralStats
import com.walksim.app.core.tracking.FilterConfig
import com.walksim.app.core.tracking.TrackPoint
import com.walksim.app.data.db.AppDatabase
import com.walksim.app.data.db.DestinationEntity
import com.walksim.app.data.db.PhotoEntity
import com.walksim.app.data.db.PinEntity
import com.walksim.app.data.db.PointEntity
import com.walksim.app.data.db.StepsEntity
import com.walksim.app.data.media.MediaStorage
import com.walksim.app.data.prefs.AppSettings
import com.walksim.app.data.prefs.MapStyle
import com.walksim.app.data.prefs.SettingsStore
import com.walksim.app.data.prefs.ThemeMode
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.UUID
import javax.crypto.spec.SecretKeySpec
import kotlin.math.cos
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class PlacesRepository(private val db: AppDatabase, private val media: MediaStorage) {
    val pins: Flow<List<PinEntity>> = db.placeDao().pins()
    val destinations: Flow<List<DestinationEntity>> = db.placeDao().destinations()

    val unacknowledged: Flow<List<DestinationEntity>> = destinations.map { list ->
        ReachedQueue.pending(list) { ReachedQueue.Item(it.id, it.reachedAt, it.acknowledged) }
    }

    suspend fun acknowledge(id: String) = db.placeDao().acknowledge(id)

    suspend fun savePin(pin: PinEntity, previousPhoto: String?) {
        db.placeDao().upsertPin(pin)
        if (previousPhoto != null && previousPhoto != pin.photo) media.delete(previousPhoto)
    }

    suspend fun saveDestination(d: DestinationEntity, previousPhoto: String?) {
        db.placeDao().upsertDestination(d)
        if (previousPhoto != null && previousPhoto != d.photo) media.delete(previousPhoto)
    }

    suspend fun deletePin(pin: PinEntity) {
        db.placeDao().deletePin(pin.id)
        media.delete(pin.photo)
    }

    suspend fun deleteDestination(d: DestinationEntity) {
        db.placeDao().deleteDestination(d.id)
        media.delete(d.photo)
    }

    suspend fun importPicture(uri: Uri, projection: LocalProjection?): Pair<String, Offset?>? = withContext(Dispatchers.IO) {
        val imported = media.importPicture(uri) ?: return@withContext null
        val offset = imported.latLon?.let { (lat, lon) -> projection?.toOffset(lat, lon) }
        imported.name to offset
    }

    fun newId(): String = UUID.randomUUID().toString()
}

class PhotoRepository(
    private val context: android.content.Context,
    private val db: AppDatabase,
    private val media: MediaStorage,
    private val settings: SettingsStore,
    private val stats: () -> Map<Int, DayStats>,
) {
    private val resolver get() = context.contentResolver
    val photos: Flow<List<PhotoEntity>> = db.photoDao().photos()

    suspend fun keepCapture(captured: File, projection: LocalProjection?, anchor: TrackPoint?, fallbackOffset: Offset? = null): PhotoEntity = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val day = Days.of(now)
        val exif = media.exifLatLon(captured)?.let { (lat, lon) -> projection?.toOffset(lat, lon) }
        var before = db.trackDao().pointAtOrBefore(now)?.toTrackPoint()
        if (anchor != null && anchor.time <= now && (before == null || anchor.time >= before.time)) before = anchor
        val after = db.trackDao().pointAfter(now)?.toTrackPoint()
        var location = PhotoLocator.resolve(exif, now, before, after)
        if (location == null && fallbackOffset != null) {
            location = com.walksim.app.core.photos.PhotoLocation(fallbackOffset.x, fallbackOffset.y, com.walksim.app.core.photos.LocationSource.TRACK)
        }
        if (location == null && projection != null) {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager
            val last = runCatching {
                @Suppress("MissingPermission")
                lm?.getLastKnownLocation(android.location.LocationManager.GPS_PROVIDER)
                    ?: lm?.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER)
                    ?: lm?.getLastKnownLocation(android.location.LocationManager.PASSIVE_PROVIDER)
            }.getOrNull()
            if (last != null) {
                val o = projection.toOffset(last.latitude, last.longitude)
                location = com.walksim.app.core.photos.PhotoLocation(o.x, o.y, com.walksim.app.core.photos.LocationSource.TRACK)
            }
        }
        val name = media.keepCapture(captured)
        val s = settings.current
        if (s.savePhotosFolderEnabled) {
            s.savePhotosFolderUri?.let { media.saveToFolder(media.file(name), it, now, null) }
        }
        val photo = PhotoEntity(
            id = UUID.randomUUID().toString(), file = name, takenAt = now, day = day,
            x = location?.x, y = location?.y, dayKm = stats()[day]?.km ?: 0.0, locSource = location?.source?.code,
        )
        db.photoDao().insert(photo)
        photo
    }

    suspend fun delete(photo: PhotoEntity) {
        runCatching { db.photoDao().delete(photo.id) }
        runCatching { media.delete(photo.file) }
        runCatching { media.deleteFromGallery(photo.galleryId) }
    }

    suspend fun updateDate(photo: PhotoEntity, newDate: java.time.LocalDate) = withContext(Dispatchers.IO) {
        val zone = java.time.ZoneId.systemDefault()
        val oldTime = java.time.Instant.ofEpochMilli(photo.takenAt).atZone(zone).toLocalTime()
        val newTakenAt = java.time.ZonedDateTime.of(newDate, oldTime, zone).toInstant().toEpochMilli()
        val newDay = newDate.toEpochDay().toInt()
        val dayKm = stats()[newDay]?.km ?: 0.0
        db.photoDao().updateDate(photo.id, newTakenAt, newDay, dayKm)
    }

    suspend fun setLocation(photo: PhotoEntity, offset: Offset?) = withContext(Dispatchers.IO) {
        db.photoDao().updateLocation(photo.id, offset?.x, offset?.y, offset?.let { com.walksim.app.core.photos.LocationSource.MANUAL.code })
    }

    suspend fun updateDateTime(photo: PhotoEntity, newTakenAt: Long) = withContext(Dispatchers.IO) {
        val newDay = Days.of(newTakenAt)
        val dayKm = stats()[newDay]?.km ?: 0.0
        db.photoDao().updateDate(photo.id, newTakenAt, newDay, dayKm)
    }

    enum class DownloadCoordinates { ORIGINAL, CLEAR }

    fun hasSaveFolder(): Boolean = settings.current.savePhotosFolderEnabled && !settings.current.savePhotosFolderUri.isNullOrBlank()

    fun downloadLatLon(photo: PhotoEntity, mode: DownloadCoordinates, projection: LocalProjection?): Pair<Double, Double>? =
        if (mode == DownloadCoordinates.ORIGINAL) photo.x?.let { x -> photo.y?.let { y -> projection?.toLatLon(x, y)?.let { it.lat to it.lon } } } else null

    suspend fun downloadToFolder(photo: PhotoEntity, mode: DownloadCoordinates, projection: LocalProjection?): Uri? = withContext(Dispatchers.IO) {
        val uri = settings.current.savePhotosFolderUri ?: return@withContext null
        media.saveToFolder(media.file(photo.file), uri, photo.takenAt, downloadLatLon(photo, mode, projection))
    }

    fun writePhotosZip(out: java.io.OutputStream, photos: List<PhotoEntity>, mode: DownloadCoordinates, projection: LocalProjection?) {
        media.writePhotosZip(photos, out) { photo -> downloadLatLon(photo, mode, projection) }
    }

    fun writePhoto(out: java.io.OutputStream, photo: PhotoEntity, mode: DownloadCoordinates, projection: LocalProjection?) {
        media.writeDownload(media.file(photo.file), out, downloadLatLon(photo, mode, projection))
    }

    suspend fun importExternal(uri: Uri, projection: LocalProjection?, anchor: TrackPoint?): PhotoEntity? = withContext(Dispatchers.IO) {
        val mime = context.contentResolver.getType(uri) ?: ""
        if (mime.isNotBlank() && !mime.startsWith("image/")) return@withContext null
        val imported = media.importPicture(uri) ?: return@withContext null
        val takenAt = media.exifDate(uri) ?: System.currentTimeMillis()
        val day = Days.of(takenAt)
        val offset = imported.latLon?.let { (lat, lon) -> projection?.toOffset(lat, lon) }
            ?: run {
                val before = db.trackDao().pointAtOrBefore(takenAt)?.toTrackPoint()
                val after = db.trackDao().pointAfter(takenAt)?.toTrackPoint()
                PhotoLocator.resolve(null, takenAt, before, after)?.let { Offset(it.x, it.y) }
            }

        val photo = PhotoEntity(
            id = UUID.randomUUID().toString(), file = imported.name, takenAt = takenAt, day = day,
            x = offset?.x, y = offset?.y, dayKm = stats()[day]?.km ?: 0.0,
            locSource = if (imported.latLon != null) "exif" else if (offset != null) "track" else null,
        )
        db.photoDao().insert(photo)
        photo
    }
}

class BackupRepository(
    private val context: Context,
    private val db: AppDatabase,
    private val media: MediaStorage,
    private val settings: SettingsStore,
    private val centers: CenterController,
    private val exploration: ExplorationRepository,
    private val paths: PathsRepository,
    private val writer: CoroutineDispatcher,
) {
    private val resolver get() = context.contentResolver

    private fun requireCenter(): LatLon = centers.center.value ?: throw IOException("Center point is not set")

    private suspend fun allPoints(): List<TrackPoint> {
        val out = ArrayList<TrackPoint>()
        var t = Long.MIN_VALUE
        var r = Long.MIN_VALUE
        while (true) {
            val page = db.trackDao().page(t, r, 5_000)
            if (page.isEmpty()) break
            page.mapTo(out) { it.toTrackPoint() }
            t = page.last().time
            r = page.last().rowId
        }
        return out
    }
private suspend fun snapshot(): BackupData {
        val days = Days.local()
        return BackupData(
            manifest = BackupManifest(createdAt = System.currentTimeMillis(), circleRadiusM = settings.current.circleRadiusM),
            points = allPoints().map { BPoint(it.sessionId, it.time, days.dayOf(it.time), it.x, it.y, it.dwellUntil, it.accuracy, it.connected) },
            steps = db.trackDao().allSteps().map { BSteps(it.sessionId, it.day, it.steps) },
            pins = db.placeDao().allPins().map {
                BPin(it.id, it.name, it.description, it.photo, it.x, it.y, it.createdAt, it.day, it.isDistance)
            },
            destinations = db.placeDao().allDestinations().map {
                BDestination(it.id, it.name, it.description, it.photo, it.x, it.y, it.createdAt, it.reachedAt, it.reachedPlace, it.acknowledged, it.transportMode)
            },
            photos = db.photoDao().allPhotos().map { BPhoto(it.id, it.file, it.takenAt, it.day, it.x, it.y, it.dayKm, it.locSource, it.galleryId) },
            prefs = BSettings(
                bridgeMinutes = settings.current.bridgeMinutes,
                pathColor = settings.current.pathColor,
                exploredColor = settings.current.exploredColor,
                appColor = settings.current.appColor,
                backgroundTracking = settings.current.backgroundTracking,
                keepScreenOn = settings.current.keepScreenOn,
                vibrateOnCircle = settings.current.vibrateOnCircle,
                vibrateOnDestination = settings.current.vibrateOnDestination,
                bridgePathsSolid = settings.current.bridgePathsSolid,
                photosAsGrid = settings.current.photosAsGrid,
                mapStyle = settings.current.mapStyle.name,
                theme = settings.current.theme.name,
                discoveryWidthM = settings.current.discoveryWidthM,
                transportTypes = settings.current.transportTypes,
            ),
            dayTags = db.dayStatsDao().allNow().mapNotNull { r -> r.tag?.let { BDayTag(r.day, it) } },
        )
    }

    suspend fun exportBackup(out: OutputStream) {
        val center = requireCenter()
        val data = snapshot()
        BackupCodec.write(out, data, center, openMedia = { name -> media.openForBackup(name) })
    }

    fun exportStatsJson(out: OutputStream, general: GeneralStats, radiusM: Int, coverage: Double, days: List<DayStats>, cellAreaM2: Double) {
        out.bufferedWriter().use { Exporters.statsJson(general, radiusM, coverage, days, cellAreaM2, it) }
    }

    suspend fun exportPathsJson(out: OutputStream) {
        val points = allPoints()
        out.bufferedWriter().use { Exporters.pathsJson(points, Days.local(), it) }
    }

    private val safetyFile get() = File(File(context.filesDir, "safety"), "rekey.zip")

    suspend fun rekey(newCenter: LatLon) {
        val old = requireCenter()
        val data = withContext(Dispatchers.IO) { snapshot() }
        val safety = safetyFile
        withContext(Dispatchers.IO) {
            safety.parentFile?.mkdirs()
            safety.outputStream().use { BackupCodec.write(it, data, old, openMedia = { null }) }
        }
        val shift = LocalProjection(newCenter).toOffset(old)
        val scale = cos(Math.toRadians(newCenter.lat)) / cos(Math.toRadians(old.lat))
        try {
            withContext(writer) { db.withTransaction { shiftAll(scale, shift.x, shift.y) } }
            try {
                centers.rekey(newCenter, scale, shift.x, shift.y)
            } catch (e: Throwable) {
                withContext(writer) { restore(data) }
                throw e
            }
        } finally {
            withContext(Dispatchers.IO) { safety.delete() }
        }
        exploration.rebuild(silent = true)
        paths.invalidate()
    }

    suspend fun recoverInterruptedRekey() {
        val safety = safetyFile
        if (!withContext(Dispatchers.IO) { safety.exists() }) return
        val keys = centers.keys()
        val decoded = withContext(Dispatchers.IO) {
            runCatching { safety.inputStream().use { BackupCodec.readData(it, keys.map(PastCenter::key)) } }.getOrNull()
        }
        if (decoded != null && decoded.keyIndex == 0) {
            withContext(writer) { restore(decoded.data) }
            exploration.rebuild(silent = true)
            paths.invalidate()
        }
        withContext(Dispatchers.IO) { safety.delete() }
    }

    private suspend fun restore(data: BackupData) = db.withTransaction {
        db.trackDao().deleteAllPoints()
        db.placeDao().deleteAllPins()
        db.placeDao().deleteAllDestinations()
        db.photoDao().deleteAllRows()
        insert(data)
    }

    private suspend fun shiftAll(scale: Double, dx: Double, dy: Double) {
        db.trackDao().shiftPoints(scale, dx, dy)
        db.placeDao().shiftPins(scale, dx, dy)
        db.placeDao().shiftDestinations(scale, dx, dy)
        db.photoDao().shiftPhotos(scale, dx, dy)
    }

    class PendingImport(val uri: Uri, val data: BackupData, val summary: ImportSummary, internal val mediaKey: SecretKeySpec)

    suspend fun readImport(uri: Uri): PendingImport = withContext(Dispatchers.IO) {
        val keys = centers.keys()
        if (keys.isEmpty()) throw IOException("Center point is not set")
        val decoded = resolver.openInputStream(uri)?.use { BackupCodec.readData(it, keys.map(PastCenter::key)) }
            ?: throw IOException("Cannot read $uri")
        val data = decoded.data.movedBy(keys[decoded.keyIndex])
        PendingImport(uri, data, BackupMerge.summarize(data, existingIds()), decoded.mediaKey)
    }

    private fun BackupData.movedBy(t: PastCenter): BackupData {
        if (t.scale == 1.0 && t.dx == 0.0 && t.dy == 0.0) return this
        fun x(v: Double) = v * t.scale + t.dx
        fun y(v: Double) = v + t.dy
        return copy(
            points = points.map { it.copy(x = x(it.x), y = y(it.y)) },
            pins = pins.map { it.copy(x = x(it.x), y = y(it.y)) },
            destinations = destinations.map { it.copy(x = x(it.x), y = y(it.y)) },
            photos = photos.map { p -> if (p.x != null && p.y != null) p.copy(x = x(p.x), y = y(p.y)) else p },
        )
    }

    private suspend fun existingIds() = ExistingIds(
        sessions = db.trackDao().sessionIds().toSet(),
        steps = db.trackDao().allSteps().map { ExistingIds.stepKey(it.sessionId, it.day) }.toSet(),
        pins = db.placeDao().allPins().map { it.id }.toSet(),
        destinations = db.placeDao().allDestinations().map { it.id }.toSet(),
        photos = db.photoDao().allPhotos().map { it.id }.toSet(),
    )

    private suspend fun insert(fresh: BackupData) {
        val days = Days.local()
        fresh.points.chunked(5_000).forEach { chunk ->
            db.trackDao().insertPoints(chunk.map {
                PointEntity(sessionId = it.s, day = days.dayOf(it.t), time = it.t, dwellUntil = maxOf(it.t, it.w),
                    x = it.x, y = it.y, accuracy = it.a, connected = it.c)
            })
        }
        db.trackDao().insertSteps(fresh.steps.map { StepsEntity(it.s, it.d, it.n) })
        db.placeDao().insertPins(fresh.pins.map { p ->
            PinEntity(p.id, p.name, p.description, p.photo, p.x, p.y, p.createdAt, days.dayOf(p.createdAt), p.isDistance)
        })
        db.placeDao().insertDestinations(fresh.destinations.map { d ->
            DestinationEntity(d.id, d.name, d.description, d.photo, d.x, d.y, d.createdAt, d.reachedAt, d.reachedPlace, d.ack, d.transportMode)
        })
        db.photoDao().insertAll(fresh.photos.map { p ->
            PhotoEntity(p.id, p.file, p.takenAt, days.dayOf(p.takenAt), p.x, p.y, p.dayKm, p.src, null)
        })
    }

    suspend fun applyImport(pending: PendingImport) {
        withContext(Dispatchers.IO) {
            val wanted = pending.data.mediaFiles().filterNot { media.exists(it) }.toSet()
            if (wanted.isNotEmpty()) {
                resolver.openInputStream(pending.uri)?.use { input ->
                    BackupCodec.extractMedia(input, wanted, pending.mediaKey) { name, stream -> media.saveIncoming(name, stream) }
                }
            }
        }
        withContext(writer) {
            val existing = existingIds()
            val fresh = BackupMerge.newItems(pending.data, existing)
            db.withTransaction { insert(fresh) }
            pending.data.prefs?.transportTypes?.let { incoming ->
                settings.update { current ->
                    val known = current.transportTypes.mapTo(HashSet()) { it.id }
                    current.copy(transportTypes = current.transportTypes + incoming.filter { !it.builtin && it.id !in known })
                }
            }
            if (pending.summary.radiusApplied) {
                settings.update { it.copy(circleRadiusM = CircleProgress.clampRadius(pending.data.manifest.circleRadiusM, it.useMiles)) }
                pending.data.prefs?.let { p ->
                    settings.update { current ->
                        current.copy(
                            bridgeMinutes = p.bridgeMinutes.coerceIn(0, FilterConfig.MAX_BRIDGE_MINUTES),
                            pathColor = p.pathColor,
                            exploredColor = p.exploredColor,
                            appColor = p.appColor,
                            backgroundTracking = p.backgroundTracking,
                            keepScreenOn = p.keepScreenOn,
                            vibrateOnCircle = p.vibrateOnCircle,
                            vibrateOnDestination = p.vibrateOnDestination,
                            bridgePathsSolid = p.bridgePathsSolid,
                            photosAsGrid = p.photosAsGrid,
                            mapStyle = runCatching { MapStyle.valueOf(p.mapStyle) }.getOrNull() ?: current.mapStyle,
                            theme = runCatching { ThemeMode.valueOf(p.theme) }.getOrNull() ?: current.theme,
                            discoveryWidthM = p.discoveryWidthM
                                ?.coerceIn(AppSettings.MIN_DISCOVERY_WIDTH_M, AppSettings.MAX_DISCOVERY_WIDTH_M)
                                ?: current.discoveryWidthM,
                        )
                    }
                }
            }
        }
        exploration.rebuild(silent = false)
        if (pending.data.dayTags.isNotEmpty()) {
            withContext(writer) {
                val tagged = db.dayStatsDao().allNow().filter { it.tag != null }.mapTo(HashSet()) { it.day }
                db.withTransaction {
                    pending.data.dayTags.filter { it.d !in tagged }.forEach { db.dayStatsDao().setTag(it.d, it.tag) }
                }
            }
        }
        paths.invalidate()
    }

    suspend fun eraseAll() {
        val galleryIds = db.photoDao().allPhotos().mapNotNull { it.galleryId }
        withContext(Dispatchers.IO) { galleryIds.forEach { id -> runCatching { media.deleteFromGallery(id) } } }
        withContext(writer) { db.clearAllTables() }
        withContext(Dispatchers.IO) { media.deleteAll() }
        settings.resetData()
        exploration.clearAll()
        paths.invalidate()
    }
}
