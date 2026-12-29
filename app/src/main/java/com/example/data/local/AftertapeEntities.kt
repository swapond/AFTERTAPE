package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "custom_presets")
data class CustomPresetEntity(
    @PrimaryKey val id: String,
    val name: String,
    val code: String,
    val paramsJson: String,
    val createdAtMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "media_meta")
data class MediaMetaEntity(
    @PrimaryKey val mediaUri: String,
    val isFavorite: Boolean = false,
    val presetId: String? = null,
    val originalPath: String? = null,
    val isAftertapeOwned: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis(),
)
