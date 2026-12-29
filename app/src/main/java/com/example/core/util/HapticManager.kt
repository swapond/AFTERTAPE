package com.example.core.util

import android.content.Context
import android.media.MediaActionSound
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

class HapticManager(private val context: Context) {
    private val vibrator: Vibrator? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    fun tick(enabled: Boolean) {
        if (!enabled) return
        val v = vibrator ?: return
        runCatching {
            v.vibrate(VibrationEffect.createOneShot(12L, 65))
        }
    }

    fun shutter(enabled: Boolean) {
        if (!enabled) return
        val v = vibrator ?: return
        runCatching {
            v.vibrate(VibrationEffect.createOneShot(24L, 140))
        }
    }
}

class ShutterSoundPlayer {
    private var mediaActionSound: MediaActionSound? = null

    fun playShutter(enabled: Boolean) {
        if (!enabled) return
        runCatching {
            val sound = mediaActionSound ?: MediaActionSound().also {
                it.load(MediaActionSound.SHUTTER_CLICK)
                mediaActionSound = it
            }
            sound.play(MediaActionSound.SHUTTER_CLICK)
        }
    }

    fun playStartVideo(enabled: Boolean) {
        if (!enabled) return
        runCatching {
            val sound = mediaActionSound ?: MediaActionSound().also {
                it.load(MediaActionSound.START_VIDEO_RECORDING)
                mediaActionSound = it
            }
            sound.play(MediaActionSound.START_VIDEO_RECORDING)
        }
    }

    fun playStopVideo(enabled: Boolean) {
        if (!enabled) return
        runCatching {
            val sound = mediaActionSound ?: MediaActionSound().also {
                it.load(MediaActionSound.STOP_VIDEO_RECORDING)
                mediaActionSound = it
            }
            sound.play(MediaActionSound.STOP_VIDEO_RECORDING)
        }
    }

    fun release() {
        runCatching { mediaActionSound?.release() }
        mediaActionSound = null
    }
}
