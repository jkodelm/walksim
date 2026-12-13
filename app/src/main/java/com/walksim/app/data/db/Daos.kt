package com.walksim.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPoint(point: PointEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPoints(points: List<PointEntity>)

    @Query("UPDATE points SET dwellUntil = :dwellUntil WHERE sessionId = :sessionId AND time = :time")
    suspend fun updateDwell(sessionId: String, time: Long, dwellUntil: Long)

    @Query("SELECT * FROM points ORDER BY time DESC, rowId DESC LIMIT 1")
    suspend fun lastPoint(): PointEntity?

    @Query("SELECT * FROM points WHERE time < :t ORDER BY time DESC, rowId DESC LIMIT 1")
    suspend fun pointBefore(t: Long): PointEntity?

    @Query("SELECT * FROM points WHERE time > :t ORDER BY time ASC, rowId ASC LIMIT 1")
    suspend fun pointAfter(t: Long): PointEntity?

    @Query("SELECT * FROM points WHERE time <= :t ORDER BY time DESC, rowId DESC LIMIT 1")
    suspend fun pointAtOrBefore(t: Long): PointEntity?

    @Query("SELECT * FROM points WHERE time >= :from AND time < :to ORDER BY time, rowId")
    suspend fun pointsBetween(from: Long, to: Long): List<PointEntity>

    @Query("SELECT * FROM points WHERE time > :time OR (time = :time AND rowId > :rowId) ORDER BY time, rowId LIMIT :limit")
    suspend fun page(time: Long, rowId: Long, limit: Int): List<PointEntity>

    @Query("SELECT COUNT(*) FROM points")
    suspend fun pointCount(): Int

    @Query("SELECT DISTINCT sessionId FROM points")
    suspend fun sessionIds(): List<String>

    @Query("SELECT DISTINCT day FROM points WHERE day < :day ORDER BY day DESC LIMIT 1")
    suspend fun previousDayWithPoints(day: Int): Int?

    @Query("SELECT DISTINCT day FROM points WHERE day > :day ORDER BY day ASC LIMIT 1")
    suspend fun nextDayWithPoints(day: Int): Int?

    @Query("DELETE FROM points WHERE day = :day")
    suspend fun deletePointsOfDay(day: Int)

    @Query("UPDATE points SET dwellUntil = MAX(time, :clip) WHERE time < :dayStart AND dwellUntil > :clip")
    suspend fun clipDwell(dayStart: Long, clip: Long)

    @Query("UPDATE points SET connected = 0 WHERE rowId = :rowId")
    suspend fun disconnect(rowId: Long)

    @Query("DELETE FROM points")
    suspend fun deleteAllPoints()

    @Query("UPDATE points SET x = x * :scale + :dx, y = y + :dy")
    suspend fun shiftPoints(scale: Double, dx: Double, dy: Double)

    @Query("SELECT * FROM steps WHERE sessionId = :sessionId AND day = :day")
    suspend fun steps(sessionId: String, day: Int): StepsEntity?

    @Upsert
    suspend fun upsertSteps(steps: StepsEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSteps(steps: List<StepsEntity>)

    @Query("SELECT day, SUM(steps) AS steps FROM steps GROUP BY day")
    suspend fun stepsPerDay(): List<DaySteps>

    @Query("SELECT SUM(steps) FROM steps WHERE day = :day")
    suspend fun stepsOfDay(day: Int): Int?

    @Query("SELECT * FROM steps")
    suspend fun allSteps(): List<StepsEntity>

    @Query("DELETE FROM steps WHERE day = :day")
    suspend fun deleteStepsOfDay(day: Int)

    @Query("DELETE FROM steps")
    suspend fun deleteAllSteps()
}

@Dao
interface CellDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(cells: List<WalkedCellEntity>)

    @Query("SELECT cell FROM walked_cells")
    suspend fun allCells(): List<Long>

    @Query("SELECT cell FROM walked_cells WHERE firstDay < :day")
    suspend fun cellsBefore(day: Int): List<Long>

    @Query("DELETE FROM walked_cells WHERE firstDay >= :day")
    suspend fun deleteFrom(day: Int)

    @Query("SELECT firstDay AS day, COUNT(*) AS count FROM walked_cells WHERE firstDay >= :day GROUP BY firstDay")
    suspend fun countsFrom(day: Int): List<DayCount>

    @Query("DELETE FROM walked_cells")
    suspend fun clear()
}

@Dao
interface DayStatsDao {
    @Query("SELECT * FROM day_stats ORDER BY day")
    fun all(): Flow<List<DayStatsEntity>>

    @Query("SELECT * FROM day_stats ORDER BY day")
    suspend fun allNow(): List<DayStatsEntity>

    @Query("SELECT COALESCE(SUM(distanceM), 0) AS distanceM, COALESCE(SUM(activeMs), 0) AS activeMs, COALESCE(SUM(COALESCE(steps, 0)), 0) AS steps, CASE WHEN SUM(CASE WHEN steps IS NULL THEN 1 ELSE 0 END) > 0 AND SUM(distanceM) > 0 THEN 1 ELSE 0 END AS stepsEstimated FROM day_stats")
    fun totals(): Flow<Totals>

    @Query("SELECT * FROM day_stats WHERE day = :day")
    suspend fun get(day: Int): DayStatsEntity?

    @Upsert
    suspend fun upsert(row: DayStatsEntity)

    @Upsert
    suspend fun upsertAll(rows: List<DayStatsEntity>)

    @Query("UPDATE day_stats SET newCells = 0 WHERE day >= :day")
    suspend fun resetNewCellsFrom(day: Int)

    @Query("UPDATE day_stats SET newCells = :count WHERE day = :day")
    suspend fun setNewCells(day: Int, count: Int)

    @Query("UPDATE day_stats SET tag = :tag WHERE day = :day")
    suspend fun setTag(day: Int, tag: String?)

    @Query("UPDATE day_stats SET tag = :tag WHERE day >= :from AND day <= :to")
    suspend fun setTagRange(from: Int, to: Int, tag: String?)

    @Query("UPDATE day_stats SET tag = NULL WHERE tag = :tag")
    suspend fun clearTag(tag: String)

    @Query("DELETE FROM day_stats WHERE day = :day")
    suspend fun delete(day: Int)

    @Query("DELETE FROM day_stats")
    suspend fun clear()
}

@Dao
interface MetaDao {
    @Query("SELECT * FROM derived_meta")
    suspend fun all(): List<DerivedMetaEntity>

    @Upsert
    suspend fun putAll(rows: List<DerivedMetaEntity>)

    @Query("DELETE FROM derived_meta")
    suspend fun clear()
}

@Dao
interface PlaceDao {
    @Query("SELECT * FROM pins ORDER BY createdAt DESC")
    fun pins(): Flow<List<PinEntity>>

    @Query("SELECT * FROM pins")
    suspend fun allPins(): List<PinEntity>

    @Upsert
    suspend fun upsertPin(pin: PinEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPins(pins: List<PinEntity>)

    @Query("DELETE FROM pins")
    suspend fun deleteAllPins()

    @Query("DELETE FROM destinations")
    suspend fun deleteAllDestinations()

    @Query("DELETE FROM pins WHERE id = :id")
    suspend fun deletePin(id: String)

    @Query("SELECT * FROM pins WHERE day = :day")
    suspend fun pinsOfDay(day: Int): List<PinEntity>

    @Query("SELECT * FROM destinations ORDER BY createdAt DESC")
    fun destinations(): Flow<List<DestinationEntity>>

    @Query("SELECT * FROM destinations")
    suspend fun allDestinations(): List<DestinationEntity>

    @Query("SELECT * FROM destinations WHERE id = :id")
    suspend fun destination(id: String): DestinationEntity?

    @Upsert
    suspend fun upsertDestination(d: DestinationEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDestinations(ds: List<DestinationEntity>)

    @Query("UPDATE destinations SET reachedAt = :at, reachedPlace = :place, acknowledged = 0 WHERE id = :id AND reachedAt IS NULL")
    suspend fun markReached(id: String, at: Long, place: String)

    @Query("UPDATE destinations SET acknowledged = 1 WHERE id = :id")
    suspend fun acknowledge(id: String)

    @Query("DELETE FROM destinations WHERE id = :id")
    suspend fun deleteDestination(id: String)

    @Query("UPDATE pins SET x = x * :scale + :dx, y = y + :dy")
    suspend fun shiftPins(scale: Double, dx: Double, dy: Double)

    @Query("UPDATE destinations SET x = x * :scale + :dx, y = y + :dy")
    suspend fun shiftDestinations(scale: Double, dx: Double, dy: Double)
}

@Dao
interface PhotoDao {
    @Query("SELECT * FROM photos ORDER BY takenAt DESC")
    fun photos(): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos")
    suspend fun allPhotos(): List<PhotoEntity>

    @Query("SELECT * FROM photos WHERE day = :day")
    suspend fun photosOfDay(day: Int): List<PhotoEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(photo: PhotoEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(photos: List<PhotoEntity>)

    @Query("UPDATE photos SET takenAt = :takenAt, day = :day, dayKm = :dayKm WHERE id = :id")
    suspend fun updateDate(id: String, takenAt: Long, day: Int, dayKm: Double)

    @Query("UPDATE photos SET x = :x, y = :y, locSource = :source WHERE id = :id")
    suspend fun updateLocation(id: String, x: Double?, y: Double?, source: String?)

    @Query("UPDATE photos SET galleryId = :galleryId WHERE id = :id")
    suspend fun updateGalleryId(id: String, galleryId: Long?)

    @Query("DELETE FROM photos")
    suspend fun deleteAllRows()

    @Query("DELETE FROM photos WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE photos SET x = x * :scale + :dx, y = y + :dy WHERE x IS NOT NULL AND y IS NOT NULL")
    suspend fun shiftPhotos(scale: Double, dx: Double, dy: Double)
}
