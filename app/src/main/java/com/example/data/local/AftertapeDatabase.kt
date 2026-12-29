package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [CustomPresetEntity::class, MediaMetaEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class AftertapeDatabase : RoomDatabase() {
    abstract fun aftertapeDao(): AftertapeDao

    companion object {
        @Volatile
        private var instance: AftertapeDatabase? = null

        fun getInstance(context: Context): AftertapeDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AftertapeDatabase::class.java,
                    "aftertape_local.db",
                ).build().also { instance = it }
            }
    }
}
