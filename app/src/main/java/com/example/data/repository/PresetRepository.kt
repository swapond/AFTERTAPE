package com.example.data.repository

import com.example.core.model.EffectParameters
import com.example.core.model.FilmPreset
import com.example.data.local.AftertapeDao
import com.example.data.local.CustomPresetEntity
import com.example.data.presets.BuiltInPresets
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class PresetRepository(private val dao: AftertapeDao) {

    val allPresets: Flow<List<FilmPreset>> = dao.observeCustomPresets().map { customEntities ->
        val custom = customEntities.map { entity ->
            FilmPreset(
                id = entity.id,
                name = entity.name.uppercase(),
                code = entity.code,
                mood = "Custom saved film recipe.",
                parameters = EffectParameters.fromJsonString(entity.paramsJson),
                isBuiltIn = false,
                isPremiumTier = true,
                swatchPrimaryHex = 0xFF7B6B52,
                swatchShadowHex = 0xFF211C16,
                swatchHighlightHex = 0xFFE3D4B8,
            )
        }
        BuiltInPresets.all + custom
    }

    suspend fun saveCustomPreset(name: String, parameters: EffectParameters): FilmPreset {
        val cleanName = name.trim().ifEmpty { "CUSTOM FILM" }.take(24).uppercase()
        val id = "custom_${UUID.randomUUID().toString().take(8)}"
        val code = "CU-${(10..99).random()}"
        val entity = CustomPresetEntity(
            id = id,
            name = cleanName,
            code = code,
            paramsJson = parameters.clamped().toJsonString(),
        )
        dao.upsertCustomPreset(entity)
        return FilmPreset(
            id = id,
            name = cleanName,
            code = code,
            mood = "Custom saved film recipe.",
            parameters = parameters.clamped(),
            isBuiltIn = false,
            isPremiumTier = true,
            swatchPrimaryHex = 0xFF7B6B52,
            swatchShadowHex = 0xFF211C16,
            swatchHighlightHex = 0xFFE3D4B8,
        )
    }

    suspend fun renameCustomPreset(id: String, newName: String) {
        val clean = newName.trim().ifEmpty { return }.take(24).uppercase()
        dao.renameCustomPreset(id, clean)
    }

    suspend fun deleteCustomPreset(id: String) {
        dao.deleteCustomPreset(id)
    }
}
