package com.example.core.model

enum class PresetCollection(val label: String) {
    FILM_TAPE("FILM"),
    CLASSIC_MOBILE("MOBILE"),
}

data class FilmPreset(
    val id: String,
    val name: String,
    val code: String,
    val mood: String,
    val parameters: EffectParameters,
    val isBuiltIn: Boolean = true,
    val isPremiumTier: Boolean = false,
    val swatchPrimaryHex: Long = 0xFF54584C,
    val swatchShadowHex: Long = 0xFF1F221C,
    val swatchHighlightHex: Long = 0xFFD8C6A2,
    val collection: PresetCollection = PresetCollection.FILM_TAPE,
)
