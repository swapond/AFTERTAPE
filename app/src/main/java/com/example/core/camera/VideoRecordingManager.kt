package com.example.core.camera

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import java.util.concurrent.Executor

/**
 * Manages real CameraX VideoCapture recording lifecycle with immutable PendingRecording
 * audio chaining, pause/resume, real elapsed duration tracking, and MediaStore output.
 */
class VideoRecordingManager(
    private val context: Context,
) {
    private var activeRecording: Recording? = null
    private var isPausedFlag = false
    var isRecording: Boolean = false
        private set

    interface Listener {
        fun onStarted(hasAudio: Boolean)
        fun onStatus(elapsedMs: Long, hasAudio: Boolean)
        fun onPaused(elapsedMs: Long, hasAudio: Boolean)
        fun onResumed(elapsedMs: Long, hasAudio: Boolean)
        fun onFinalized(outputUri: Uri?, errorMessage: String?)
    }

    @SuppressLint("MissingPermission")
    fun startRecording(
        videoCapture: VideoCapture<Recorder>,
        executor: Executor,
        enableAudio: Boolean,
        listener: Listener,
    ) {
        if (activeRecording != null) return

        val fileName = "AFTERTAPE_${System.currentTimeMillis()}.mp4"
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/AFTERTAPE")
            }
        }
        val outputOptions = MediaStoreOutputOptions.Builder(
            context.contentResolver,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
        )
            .setContentValues(contentValues)
            .build()

        // PendingRecording is immutable — always reassign chained builder calls.
        var pending = videoCapture.output.prepareRecording(context, outputOptions)
        if (enableAudio) {
            pending = pending.withAudioEnabled()
        }

        var lastElapsedMs = 0L
        activeRecording = pending.start(executor) { event ->
            when (event) {
                is VideoRecordEvent.Start -> {
                    isRecording = true
                    isPausedFlag = false
                    listener.onStarted(enableAudio)
                }
                is VideoRecordEvent.Status -> {
                    lastElapsedMs = event.recordingStats.recordedDurationNanos / 1_000_000L
                    if (!isPausedFlag) {
                        listener.onStatus(lastElapsedMs, enableAudio)
                    }
                }
                is VideoRecordEvent.Pause -> {
                    isPausedFlag = true
                    listener.onPaused(lastElapsedMs, enableAudio)
                }
                is VideoRecordEvent.Resume -> {
                    isPausedFlag = false
                    listener.onResumed(lastElapsedMs, enableAudio)
                }
                is VideoRecordEvent.Finalize -> {
                    isRecording = false
                    isPausedFlag = false
                    activeRecording = null
                    if (event.hasError()) {
                        val msg = when (event.error) {
                            VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE -> "Insufficient storage space"
                            VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA -> "Recording too short or empty"
                            VideoRecordEvent.Finalize.ERROR_RECORDER_ERROR -> "Video encoder error"
                            VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE -> "Camera interrupted"
                            else -> "Recording failed (${event.error})"
                        }
                        listener.onFinalized(null, msg)
                    } else {
                        listener.onFinalized(event.outputResults.outputUri, null)
                    }
                }
            }
        }
    }

    fun togglePauseResume() {
        val rec = activeRecording ?: return
        if (isPausedFlag) {
            rec.resume()
        } else {
            rec.pause()
        }
    }

    fun stopRecording() {
        activeRecording?.stop()
    }

    fun release() {
        runCatching { activeRecording?.stop() }
        activeRecording = null
        isRecording = false
        isPausedFlag = false
    }
}
