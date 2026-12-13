package com.walksim.app.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.walksim.app.core.stats.DayStats
import com.walksim.app.core.tracking.TrackPoint

@Entity(
    tableName = "points",
    indices = [Index(value = ["sessionId", "time"], unique = true), Index("day"), Index("time")],
)
data class PointEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val sessionId: String,
    val day: Int,
    val time: Long,
    val dwellUntil: Long,
    val x: Double,
    val y: Double,
    val accuracy: Float?,
    val connected: Boolean,
) {
    fun toTrackPoint() = TrackPoint(sessionId, time, dwellUntil, x, y, accuracy, connected)

    companion object {
        fun of(p: TrackPoint, day: Int) = PointEntity(
            sessionId = p.sessionId, day = day, time = p.time, dwellUntil = p.dwellUntil,
            x = p.x, y = p.y, accuracy = p.accuracy, connected = p.connected,
        )
    }
}

@Entity(tableName = "steps", primaryKeys = ["sessionId", "day"], indices = [Index("day")])
data class StepsEntity(val sessionId: String, val day: Int, val steps: Int)

@Entity(tableName = "walked_cells", indices = [Index("firstDay")])
data class WalkedCellEntity(
    @PrimaryKey val cell: Long,
    val firstDay: Int,
)

@Entity(tableName = "day_stats")
data class DayStatsEntity(
    @PrimaryKey val day: Int,
    val distanceM: Double,
    val steps: Int?,
    val activeMs: Long,
    val newCells: Int,
    val pointCount: Int,
    val tag: String? = null,
) {
    fun toModel() = DayStats(day, distanceM, steps, activeMs, newCells, pointCount, tag)
}

@Entity(tableName = "derived_meta")
data class DerivedMetaEntity(
    @PrimaryKey val key: String,
    val value: String,
)

@Entity(tableName = "pins", indices = [Index("day")])
data class PinEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val photo: String?,
    val x: Double,
    val y: Double,
    val createdAt: Long,
    val day: Int,
    val isDistance: Boolean = false,
)

@Entity(tableName = "destinations")
data class DestinationEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val photo: String?,
    val x: Double,
    val y: Double,
    val createdAt: Long,
    val reachedAt: Long?,
    val reachedPlace: String?,
    @ColumnInfo(defaultValue = "1") val acknowledged: Boolean = true,
    @ColumnInfo(defaultValue = "none") val transportMode: String = "none",
)

@Entity(tableName = "photos", indices = [Index("day")])
data class PhotoEntity(
    @PrimaryKey val id: String,
    val file: String,
    val takenAt: Long,
    val day: Int,
    val x: Double?,
    val y: Double?,
    val dayKm: Double,
    val locSource: String?,
    val galleryId: Long? = null,
)

data class DaySteps(val day: Int, val steps: Int)

data class DayCount(val day: Int, val count: Int)

data class Totals(val distanceM: Double, val activeMs: Long, val steps: Int = 0, val stepsEstimated: Boolean = false)
