package com.walksim.app.core.backup

import com.walksim.app.core.transport.TransportType
import kotlinx.serialization.Serializable

@Serializable
data class BackupManifest(
    val format: String = BackupCodec.FORMAT,
    val version: Int = BackupCodec.VERSION,
    val createdAt: Long,
    val circleRadiusM: Int,
    val algo: Int = 0,
    val kdf: BKdf? = null,
    val check: String? = null,
)

@Serializable
data class BKdf(val name: String, val iterations: Int, val salt: String)

@Serializable
data class BPoint(
    val s: String,
    val t: Long,
    val d: Int,
    val x: Double,
    val y: Double,
    val w: Long,
    val a: Float? = null,
    val c: Boolean,
)

@Serializable
data class BSteps(val s: String, val d: Int, val n: Int)

@Serializable
data class BPin(
    val id: String,
    val name: String,
    val description: String,
    val photo: String? = null,
    val x: Double = 0.0,
    val y: Double = 0.0,
    val createdAt: Long,
    val day: Int,
    val isDistance: Boolean = false,
)

@Serializable
data class BDestination(
    val id: String,
    val name: String,
    val description: String,
    val photo: String? = null,
    val x: Double = 0.0,
    val y: Double = 0.0,
    val createdAt: Long,
    val reachedAt: Long? = null,
    val reachedPlace: String? = null,
    val ack: Boolean = true,
    val transportMode: String = "none",
)

@Serializable
data class BDayTag(val d: Int, val tag: String)

@Serializable
data class BPhoto(
    val id: String,
    val file: String,
    val takenAt: Long,
    val day: Int,
    val x: Double? = null,
    val y: Double? = null,
    val dayKm: Double = 0.0,
    val src: String? = null,
    val galleryId: Long? = null,
)

data class BackupData(
    val manifest: BackupManifest,
    val points: List<BPoint>,
    val steps: List<BSteps>,
    val pins: List<BPin>,
    val destinations: List<BDestination>,
    val photos: List<BPhoto>,
    val prefs: BSettings? = null,
    val dayTags: List<BDayTag> = emptyList(),
) {
    fun mediaFiles(): Set<String> =
        buildSet {
            photos.forEach { add(it.file) }
            pins.forEach { it.photo?.let(::add) }
            destinations.forEach { it.photo?.let(::add) }
        }

    val sessionIds: Set<String> get() = points.mapTo(HashSet()) { it.s }
}

@Serializable
data class BackupPayload(
    val manifest: BackupManifest,
    val points: List<BPoint> = emptyList(),
    val steps: List<BSteps> = emptyList(),
    val pins: List<BPin> = emptyList(),
    val destinations: List<BDestination> = emptyList(),
    val photos: List<BPhoto> = emptyList(),
    val prefs: BSettings? = null,
    val dayTags: List<BDayTag> = emptyList(),
) {
    fun toData() = BackupData(manifest, points, steps, pins, destinations, photos, prefs, dayTags)

    companion object {
        fun of(d: BackupData) = BackupPayload(d.manifest, d.points, d.steps, d.pins, d.destinations, d.photos, d.prefs, d.dayTags)
    }
}

@Serializable
data class BSettings(
    val bridgeMinutes: Int = 0,
    val pathColor: Int = 0xFF0091EA.toInt(),
    val exploredColor: Int = 0xFFB0FFA5.toInt(),
    val appColor: Int = 0xFF2F6FED.toInt(),
    val backgroundTracking: Boolean = true,
    val keepScreenOn: Boolean = false,
    val vibrateOnCircle: Boolean = true,
    val vibrateOnDestination: Boolean = true,
    val bridgePathsSolid: Boolean = false,
    val photosAsGrid: Boolean = true,
    val photosShowKm: Boolean = true,
    val mapStyle: String = "MAPNIK",
    val theme: String = "SYSTEM",
    val discoveryWidthM: Int? = null,
    val transportTypes: List<TransportType>? = null,
)

data class ExistingIds(
    val sessions: Set<String>,
    val steps: Set<String>,
    val pins: Set<String>,
    val destinations: Set<String>,
    val photos: Set<String>,
) {
    val isEmpty: Boolean get() = sessions.isEmpty() && pins.isEmpty() && destinations.isEmpty() && photos.isEmpty()

    companion object {
        fun stepKey(s: String, d: Int) = "$s|$d"
    }
}

data class ImportSummary(
    val newSessions: Int,
    val duplicateSessions: Int,
    val newPoints: Int,
    val newPins: Int,
    val duplicatePins: Int,
    val newDestinations: Int,
    val duplicateDestinations: Int,
    val newPhotos: Int,
    val duplicatePhotos: Int,
    val backupRadiusM: Int,
    val radiusApplied: Boolean,
)

object BackupMerge {
    fun summarize(backup: BackupData, existing: ExistingIds): ImportSummary {
        val sessions = backup.sessionIds
        val newSessionIds = sessions.filterNot { it in existing.sessions }.toSet()
        return ImportSummary(
            newSessions = newSessionIds.size,
            duplicateSessions = sessions.size - newSessionIds.size,
            newPoints = backup.points.count { it.s in newSessionIds },
            newPins = backup.pins.count { it.id !in existing.pins },
            duplicatePins = backup.pins.count { it.id in existing.pins },
            newDestinations = backup.destinations.count { it.id !in existing.destinations },
            duplicateDestinations = backup.destinations.count { it.id in existing.destinations },
            newPhotos = backup.photos.count { it.id !in existing.photos },
            duplicatePhotos = backup.photos.count { it.id in existing.photos },
            backupRadiusM = backup.manifest.circleRadiusM,
            radiusApplied = existing.isEmpty,
        )
    }

    fun newItems(backup: BackupData, existing: ExistingIds): BackupData {
        val newSessionIds = backup.sessionIds.filterNot { it in existing.sessions }.toSet()
        return backup.copy(
            points = backup.points.filter { it.s in newSessionIds },
            steps = backup.steps.filterNot { ExistingIds.stepKey(it.s, it.d) in existing.steps },
            pins = backup.pins.filterNot { it.id in existing.pins },
            destinations = backup.destinations.filterNot { it.id in existing.destinations },
            photos = backup.photos.filterNot { it.id in existing.photos },
        )
    }
}
