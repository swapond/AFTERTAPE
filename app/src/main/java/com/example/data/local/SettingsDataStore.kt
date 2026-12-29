package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.model.AppSettings
import com.example.core.model.CameraAspectRatio
import com.example.core.model.ExportQualityOption
import com.example.core.model.FrameStyle
import com.example.core.model.GridMode
import com.example.core.model.TimerMode
import com.example.core.model.TimestampFormat
import com.example.core.model.TimestampStyle
import com.example.core.model.VideoQualityTier
import com.example.data.presets.BuiltInPresets
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.aftertapeDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "aftertape_settings",
)

class SettingsDataStore(private val context: Context) {
    private object Keys {
        val DEFAULT_PHOTO_RATIO = stringPreferencesKey("default_photo_ratio")
        val PREFERRED_VIDEO_QUALITY = stringPreferencesKey("preferred_video_quality")
        val AUDIO_RECORDING_ENABLED = booleanPreferencesKey("audio_recording_enabled")
        val GRID_MODE = stringPreferencesKey("grid_mode")
        val TIMER_MODE = stringPreferencesKey("timer_mode")
        val DEFAULT_PRESET_ID = stringPreferencesKey("default_preset_id")
        val TIMESTAMP_FORMAT = stringPreferencesKey("timestamp_format")
        val TIMESTAMP_STYLE = stringPreferencesKey("timestamp_style")
        val FRAME_STYLE = stringPreferencesKey("frame_style")
        val HAPTIC_ENABLED = booleanPreferencesKey("haptic_enabled")
        val CAPTURE_SOUND_ENABLED = booleanPreferencesKey("capture_sound_enabled")
        val KEEP_ORIGINAL_MEDIA = booleanPreferencesKey("keep_original_media")
        val EXPORT_QUALITY = stringPreferencesKey("export_quality")
    }

    val settingsFlow: Flow<AppSettings> = context.aftertapeDataStore.data.map { prefs ->
        AppSettings(
            defaultPhotoRatio = prefs[Keys.DEFAULT_PHOTO_RATIO].enumOrDefault(CameraAspectRatio.RATIO_4_3),
            preferredVideoQuality = prefs[Keys.PREFERRED_VIDEO_QUALITY].enumOrDefault(VideoQualityTier.FHD),
            audioRecordingEnabled = prefs[Keys.AUDIO_RECORDING_ENABLED] ?: true,
            gridMode = prefs[Keys.GRID_MODE].enumOrDefault(GridMode.OFF),
            timerMode = prefs[Keys.TIMER_MODE].enumOrDefault(TimerMode.OFF),
            defaultPresetId = prefs[Keys.DEFAULT_PRESET_ID] ?: BuiltInPresets.DEFAULT_ID,
            defaultTimestampFormat = prefs[Keys.TIMESTAMP_FORMAT].enumOrDefault(TimestampFormat.NONE),
            defaultTimestampStyle = prefs[Keys.TIMESTAMP_STYLE].enumOrDefault(TimestampStyle.CLASSIC_ORANGE),
            defaultFrameStyle = prefs[Keys.FRAME_STYLE].enumOrDefault(FrameStyle.NONE),
            hapticFeedbackEnabled = prefs[Keys.HAPTIC_ENABLED] ?: true,
            captureSoundEnabled = prefs[Keys.CAPTURE_SOUND_ENABLED] ?: true,
            keepOriginalMedia = prefs[Keys.KEEP_ORIGINAL_MEDIA] ?: false,
            exportQuality = prefs[Keys.EXPORT_QUALITY].enumOrDefault(ExportQualityOption.HIGH),
        )
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.aftertapeDataStore.edit { prefs ->
            val current = AppSettings(
                defaultPhotoRatio = prefs[Keys.DEFAULT_PHOTO_RATIO].enumOrDefault(CameraAspectRatio.RATIO_4_3),
                preferredVideoQuality = prefs[Keys.PREFERRED_VIDEO_QUALITY].enumOrDefault(VideoQualityTier.FHD),
                audioRecordingEnabled = prefs[Keys.AUDIO_RECORDING_ENABLED] ?: true,
                gridMode = prefs[Keys.GRID_MODE].enumOrDefault(GridMode.OFF),
                timerMode = prefs[Keys.TIMER_MODE].enumOrDefault(TimerMode.OFF),
                defaultPresetId = prefs[Keys.DEFAULT_PRESET_ID] ?: BuiltInPresets.DEFAULT_ID,
                defaultTimestampFormat = prefs[Keys.TIMESTAMP_FORMAT].enumOrDefault(TimestampFormat.NONE),
                defaultTimestampStyle = prefs[Keys.TIMESTAMP_STYLE].enumOrDefault(TimestampStyle.CLASSIC_ORANGE),
                defaultFrameStyle = prefs[Keys.FRAME_STYLE].enumOrDefault(FrameStyle.NONE),
                hapticFeedbackEnabled = prefs[Keys.HAPTIC_ENABLED] ?: true,
                captureSoundEnabled = prefs[Keys.CAPTURE_SOUND_ENABLED] ?: true,
                keepOriginalMedia = prefs[Keys.KEEP_ORIGINAL_MEDIA] ?: false,
                exportQuality = prefs[Keys.EXPORT_QUALITY].enumOrDefault(ExportQualityOption.HIGH),
            )
            val updated = transform(current)
            prefs[Keys.DEFAULT_PHOTO_RATIO] = updated.defaultPhotoRatio.name
            prefs[Keys.PREFERRED_VIDEO_QUALITY] = updated.preferredVideoQuality.name
            prefs[Keys.AUDIO_RECORDING_ENABLED] = updated.audioRecordingEnabled
            prefs[Keys.GRID_MODE] = updated.gridMode.name
            prefs[Keys.TIMER_MODE] = updated.timerMode.name
            prefs[Keys.DEFAULT_PRESET_ID] = updated.defaultPresetId
            prefs[Keys.TIMESTAMP_FORMAT] = updated.defaultTimestampFormat.name
            prefs[Keys.TIMESTAMP_STYLE] = updated.defaultTimestampStyle.name
            prefs[Keys.FRAME_STYLE] = updated.defaultFrameStyle.name
            prefs[Keys.HAPTIC_ENABLED] = updated.hapticFeedbackEnabled
            prefs[Keys.CAPTURE_SOUND_ENABLED] = updated.captureSoundEnabled
            prefs[Keys.KEEP_ORIGINAL_MEDIA] = updated.keepOriginalMedia
            prefs[Keys.EXPORT_QUALITY] = updated.exportQuality.name
        }
    }

    private inline fun <reified T : Enum<T>> String?.enumOrDefault(fallback: T): T {
        if (this == null) return fallback
        return runCatching { enumValueOf<T>(this) }.getOrDefault(fallback)
    }
}
