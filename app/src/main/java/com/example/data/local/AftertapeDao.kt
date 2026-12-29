package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AftertapeDao {
    @Query("SELECT * FROM custom_presets ORDER BY createdAtMs DESC")
    fun observeCustomPresets(): Flow<List<CustomPresetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCustomPreset(preset: CustomPresetEntity)

    @Query("UPDATE custom_presets SET name = :newName WHERE id = :id")
    suspend fun renameCustomPreset(id: String, newName: String)

    @Query("DELETE FROM custom_presets WHERE id = :id")
    suspend fun deleteCustomPreset(id: String)

    @Query("SELECT * FROM media_meta")
    fun observeAllMediaMeta(): Flow<List<MediaMetaEntity>>

    @Query("SELECT * FROM media_meta WHERE mediaUri = :uri LIMIT 1")
    suspend fun getMediaMeta(uri: String): MediaMetaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMediaMeta(meta: MediaMetaEntity)

    @Query("DELETE FROM media_meta WHERE mediaUri = :uri")
    suspend fun deleteMediaMeta(uri: String)
}
