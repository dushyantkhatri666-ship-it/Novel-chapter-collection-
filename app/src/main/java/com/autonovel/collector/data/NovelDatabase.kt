package com.autonovel.collector.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [CollectionJobEntity::class, CollectedChapterEntity::class],
    version = 1,
    exportSchema = false
)
abstract class NovelDatabase : RoomDatabase() {
    abstract fun novelDao(): NovelDao

    companion object {
        @Volatile
        private var INSTANCE: NovelDatabase? = null

        fun getInstance(context: Context): NovelDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    NovelDatabase::class.java,
                    "auto_novel_collector.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
