package com.photocast.tv.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

class DbConverters {
    @TypeConverter
    fun fromSourceType(type: SourceType): String = type.name

    @TypeConverter
    fun toSourceType(value: String): SourceType = SourceType.valueOf(value)
}

@Database(
    entities = [
        PhotoSourceEntity::class,
        CachedPhotoEntity::class,
        HiddenPhotoEntity::class,
        MusicLinkEntity::class
    ],
    version = 1,
    exportSchema = false
)
@TypeConverters(DbConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun photoSourceDao(): PhotoSourceDao
    abstract fun cachedPhotoDao(): CachedPhotoDao
    abstract fun hiddenPhotoDao(): HiddenPhotoDao
    abstract fun musicLinkDao(): MusicLinkDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "photocast_tv.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
