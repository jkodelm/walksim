package com.walksim.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        PointEntity::class,
        StepsEntity::class,
        WalkedCellEntity::class,
        DayStatsEntity::class,
        DerivedMetaEntity::class,
        PinEntity::class,
        DestinationEntity::class,
        PhotoEntity::class,
    ],
    version = 5,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun cellDao(): CellDao
    abstract fun dayStatsDao(): DayStatsDao
    abstract fun metaDao(): MetaDao
    abstract fun placeDao(): PlaceDao
    abstract fun photoDao(): PhotoDao

    companion object {
        const val NAME = "walksim.db"

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME).build()
    }
}
