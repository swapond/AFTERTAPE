package com.example.core.media

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs

/**
 * Lightweight single-pass Media3 audio processor simulating 2000s feature-phone narrow-band
 * mono microphones (~300 Hz - 3400 Hz) with mild soft-knee compression while preserving exact
 * A/V synchronization and frame counts.
 */
@UnstableApi
class RetroMobileAudioProcessor(
    private val enabled: Boolean = true,
) : BaseAudioProcessor() {

    private var channelCountIn = 1
    private var sampleRateHz = 44_100
    private val filterState = RetroBandState()

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (!enabled) return AudioFormat.NOT_SET
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        channelCountIn = inputAudioFormat.channelCount.coerceAtLeast(1)
        sampleRateHz = inputAudioFormat.sampleRate.coerceAtLeast(8_000)
        filterState.configure(sampleRateHz)
        // Downmix to mono for authentic pocket mobile audio while keeping identical sample rate/timing.
        return AudioFormat(sampleRateHz, /* channelCount= */ 1, C.ENCODING_PCM_16BIT)
    }

    override fun onFlush() {
        filterState.reset()
    }

    override fun onReset() {
        filterState.reset()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val bytesPerFrame = channelCountIn * 2
        val frameCount = remaining / bytesPerFrame
        if (frameCount <= 0) {
            inputBuffer.position(inputBuffer.limit())
            return
        }

        val outBuffer = replaceOutputBuffer(frameCount * 2)
        for (i in 0 until frameCount) {
            var sum = 0f
            for (ch in 0 until channelCountIn) {
                sum += inputBuffer.short.toFloat() / 32768f
            }
            val mono = sum / channelCountIn
            val shaped = filterState.processSample(mono)
            val pcmOut = (shaped * 32767f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            outBuffer.putShort(pcmOut.toShort())
        }
        outBuffer.flip()
    }

    /** Pure JVM-testable 1st-order band-pass (300–3400 Hz) + mild soft-knee compressor. */
    class RetroBandState {
        private var hpAlpha = 0.96f
        private var lpAlpha = 0.35f
        private var prevIn = 0f
        private var prevHp = 0f
        private var prevLp = 0f

        fun configure(sampleRate: Int) {
            val dt = 1f / sampleRate.coerceAtLeast(8_000)
            val hpRc = 1f / (2f * PI.toFloat() * HIGH_PASS_HZ)
            hpAlpha = hpRc / (hpRc + dt)
            val lpRc = 1f / (2f * PI.toFloat() * LOW_PASS_HZ)
            lpAlpha = dt / (lpRc + dt)
            reset()
        }

        fun reset() {
            prevIn = 0f
            prevHp = 0f
            prevLp = 0f
        }

        fun processSample(sample: Float): Float {
            // 1st-order high-pass (~300 Hz) removes modern low-end bass
            val hp = hpAlpha * (prevHp + sample - prevIn)
            prevIn = sample
            prevHp = hp
            // 1st-order low-pass (~3400 Hz) softens harsh high treble
            val lp = prevLp + lpAlpha * (hp - prevLp)
            prevLp = lp
            // Mild soft-knee compression / AGC feel
            val driven = lp * PRE_GAIN
            return (driven / (1f + abs(driven) * COMPRESSION_KNEE)).coerceIn(-0.98f, 0.98f)
        }
    }

    companion object {
        private const val HIGH_PASS_HZ = 300f
        private const val LOW_PASS_HZ = 3400f
        private const val PRE_GAIN = 1.45f
        private const val COMPRESSION_KNEE = 0.58f
    }
}
