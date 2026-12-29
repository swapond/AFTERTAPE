package com.example.core.util

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.example.core.model.AdaptiveQualityTier
import com.example.core.model.PerformanceProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Adaptive runtime performance and thermal manager.
 *
 * Combines real Android thermal callbacks (PowerManager on API 29+), available memory
 * pressure (ActivityManager.MemoryInfo), and rolling GPU/frame render times with hysteresis
 * and cooldown windows so quality never oscillates. During active video recording, tier
 * downgrades are locked to avoid mid-stream encoder or visual discontinuities; only critical
 * thermal emergencies raise [shouldSafelyStopRecording].
 */
class PerformanceManager(
    context: Context?,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val directExecutor: Executor = Executor { it.run() },
) {
    private val powerManager: PowerManager? = context?.getSystemService(PowerManager::class.java)
    private val activityManager: ActivityManager? = context?.getSystemService(ActivityManager::class.java)

    private val _profile = MutableStateFlow(PerformanceProfile.AUTO)
    val profile: StateFlow<PerformanceProfile> = _profile.asStateFlow()

    private val _activeTier = MutableStateFlow(AdaptiveQualityTier.BALANCED)
    val activeTier: StateFlow<AdaptiveQualityTier> = _activeTier.asStateFlow()

    private val _thermalSeverity = MutableStateFlow(THERMAL_NONE)
    val thermalSeverity: StateFlow<Int> = _thermalSeverity.asStateFlow()

    private val _isLowMemory = MutableStateFlow(false)
    val isLowMemory: StateFlow<Boolean> = _isLowMemory.asStateFlow()

    private val _shouldSafelyStopRecording = MutableStateFlow(false)
    val shouldSafelyStopRecording: StateFlow<Boolean> = _shouldSafelyStopRecording.asStateFlow()

    private val _statusSummary = MutableStateFlow("AUTO · BALANCED")
    val statusSummary: StateFlow<String> = _statusSummary.asStateFlow()

    private val recordingActive = AtomicBoolean(false)
    private var lastTierChangeMs: Long = 0L
    private var emaFrameTimeMs: Float = 16.0f
    private var consecutiveSlowSamples: Int = 0
    private var consecutiveFastSamples: Int = 0
    private var frameSampleCounter: Int = 0

    private var thermalListener: Any? = null

    init {
        refreshSystemSignals(allowTierChange = true, forceImmediate = true)
        registerThermalListener()
    }

    private fun registerThermalListener() {
        val pm = powerManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val listener = PowerManager.OnThermalStatusChangedListener { status ->
                    onThermalStatusChanged(status)
                }
                pm.addThermalStatusListener(directExecutor, listener)
                thermalListener = listener
            }
        }
    }

    fun release() {
        val pm = powerManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pm != null) {
            (thermalListener as? PowerManager.OnThermalStatusChangedListener)?.let { listener ->
                runCatching { pm.removeThermalStatusListener(listener) }
            }
        }
        thermalListener = null
    }

    fun setProfile(newProfile: PerformanceProfile) {
        _profile.value = newProfile
        val target = resolveTargetTier(newProfile, _thermalSeverity.value, _isLowMemory.value)
        if (!recordingActive.get()) {
            applyTier(target, clockMs())
        } else {
            updateSummary()
        }
    }

    fun setRecordingActive(active: Boolean) {
        recordingActive.set(active)
        if (!active) {
            _shouldSafelyStopRecording.value = false
            // Re-evaluate queued pressure changes once recording finishes.
            refreshSystemSignals(allowTierChange = true, forceImmediate = false)
        }
    }

    fun acknowledgeCriticalWarning() {
        _shouldSafelyStopRecording.value = false
    }

    /**
     * Feeds a real GPU/render frame duration in milliseconds from the SurfaceProcessor.
     * Evaluated every 15 frames with EMA smoothing and hysteresis.
     */
    fun recordFrameTimeMs(frameTimeMs: Float) {
        if (frameTimeMs <= 0f || frameTimeMs > 5000f) return
        emaFrameTimeMs = emaFrameTimeMs * 0.85f + frameTimeMs * 0.15f
        frameSampleCounter++
        if (frameSampleCounter < 15) return
        frameSampleCounter = 0

        if (_profile.value != PerformanceProfile.AUTO || recordingActive.get()) return
        evaluateMemoryPressure()
        val now = clockMs()
        val current = _activeTier.value

        when {
            emaFrameTimeMs > SLOW_FRAME_THRESHOLD_MS -> {
                consecutiveSlowSamples++
                consecutiveFastSamples = 0
                if (consecutiveSlowSamples >= SLOW_SAMPLES_TO_DOWNGRADE &&
                    now - lastTierChangeMs >= DOWNGRADE_COOLDOWN_MS
                ) {
                    val next = stepDown(current)
                    if (next != current) {
                        applyTier(next, now)
                    }
                    consecutiveSlowSamples = 0
                }
            }
            emaFrameTimeMs < FAST_FRAME_THRESHOLD_MS &&
                _thermalSeverity.value <= THERMAL_LIGHT &&
                !_isLowMemory.value -> {
                consecutiveFastSamples++
                consecutiveSlowSamples = 0
                if (consecutiveFastSamples >= FAST_SAMPLES_TO_UPGRADE &&
                    now - lastTierChangeMs >= UPGRADE_COOLDOWN_MS
                ) {
                    val next = stepUp(current)
                    if (next != current) {
                        applyTier(next, now)
                    }
                    consecutiveFastSamples = 0
                }
            }
            else -> {
                consecutiveSlowSamples = (consecutiveSlowSamples - 1).coerceAtLeast(0)
                consecutiveFastSamples = (consecutiveFastSamples - 1).coerceAtLeast(0)
            }
        }
    }

    /** Exposed for deterministic unit testing and thermal listener callbacks. */
    internal fun onThermalStatusChanged(status: Int) {
        _thermalSeverity.value = status
        if (recordingActive.get() && status >= THERMAL_CRITICAL) {
            _shouldSafelyStopRecording.value = true
        }
        evaluateMemoryPressure()
        if (_profile.value == PerformanceProfile.AUTO && !recordingActive.get()) {
            val now = clockMs()
            val target = resolveTargetTier(_profile.value, status, _isLowMemory.value)
            val isDowngrade = target.ordinal > _activeTier.value.ordinal
            val urgent = status >= THERMAL_SEVERE
            val cooldownOk = when {
                urgent -> true
                isDowngrade -> now - lastTierChangeMs >= DOWNGRADE_COOLDOWN_MS
                else -> now - lastTierChangeMs >= UPGRADE_COOLDOWN_MS
            }
            if (cooldownOk && target != _activeTier.value) {
                applyTier(target, now)
            }
        }
        updateSummary()
    }

    fun recommendedQualityTier(): AdaptiveQualityTier = _activeTier.value

    private fun refreshSystemSignals(allowTierChange: Boolean, forceImmediate: Boolean) {
        val pm = powerManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pm != null) {
            _thermalSeverity.value = runCatching { pm.currentThermalStatus }.getOrDefault(THERMAL_NONE)
        }
        evaluateMemoryPressure()
        if (allowTierChange && !recordingActive.get()) {
            val target = resolveTargetTier(_profile.value, _thermalSeverity.value, _isLowMemory.value)
            val urgent = _thermalSeverity.value >= THERMAL_SEVERE
            if (forceImmediate || urgent || clockMs() - lastTierChangeMs >= DOWNGRADE_COOLDOWN_MS) {
                applyTier(target, clockMs())
            }
        }
        updateSummary()
    }

    private fun evaluateMemoryPressure() {
        val am = activityManager ?: return
        val info = ActivityManager.MemoryInfo()
        runCatching {
            am.getMemoryInfo(info)
            val lowRatio = if (info.totalMem > 0L) info.availMem.toDouble() / info.totalMem.toDouble() else 1.0
            _isLowMemory.value = info.lowMemory || lowRatio < 0.12
        }
    }

    private fun resolveTargetTier(
        profile: PerformanceProfile,
        thermal: Int,
        lowMemory: Boolean,
    ): AdaptiveQualityTier = when (profile) {
        PerformanceProfile.ECO -> AdaptiveQualityTier.COMPATIBILITY
        PerformanceProfile.BALANCED -> AdaptiveQualityTier.BALANCED
        PerformanceProfile.QUALITY -> AdaptiveQualityTier.HIGH
        PerformanceProfile.AUTO -> when {
            lowMemory || thermal >= THERMAL_SEVERE -> AdaptiveQualityTier.COMPATIBILITY
            thermal == THERMAL_MODERATE -> AdaptiveQualityTier.BALANCED
            else -> AdaptiveQualityTier.HIGH
        }
    }

    private fun applyTier(tier: AdaptiveQualityTier, nowMs: Long) {
        _activeTier.value = tier
        lastTierChangeMs = nowMs
        updateSummary()
    }

    private fun updateSummary() {
        val thermalLabel = when {
            _thermalSeverity.value >= THERMAL_CRITICAL -> "CRITICAL THERMALS"
            _thermalSeverity.value >= THERMAL_SEVERE -> "WARM DEVICE"
            _thermalSeverity.value == THERMAL_MODERATE -> "MODERATE LOAD"
            _isLowMemory.value -> "LOW MEMORY"
            else -> "NORMAL"
        }
        _statusSummary.value = "${_profile.value.label} · ${_activeTier.value.label} · $thermalLabel"
    }

    private fun stepDown(tier: AdaptiveQualityTier): AdaptiveQualityTier = when (tier) {
        AdaptiveQualityTier.HIGH -> AdaptiveQualityTier.BALANCED
        AdaptiveQualityTier.BALANCED -> AdaptiveQualityTier.COMPATIBILITY
        AdaptiveQualityTier.COMPATIBILITY -> AdaptiveQualityTier.COMPATIBILITY
    }

    private fun stepUp(tier: AdaptiveQualityTier): AdaptiveQualityTier = when (tier) {
        AdaptiveQualityTier.COMPATIBILITY -> AdaptiveQualityTier.BALANCED
        AdaptiveQualityTier.BALANCED -> AdaptiveQualityTier.HIGH
        AdaptiveQualityTier.HIGH -> AdaptiveQualityTier.HIGH
    }

    companion object {
        const val THERMAL_NONE = 0
        const val THERMAL_LIGHT = 1
        const val THERMAL_MODERATE = 2
        const val THERMAL_SEVERE = 3
        const val THERMAL_CRITICAL = 4

        const val DOWNGRADE_COOLDOWN_MS = 12_000L
        const val UPGRADE_COOLDOWN_MS = 25_000L
        private const val SLOW_FRAME_THRESHOLD_MS = 30.0f
        private const val FAST_FRAME_THRESHOLD_MS = 18.0f
        private const val SLOW_SAMPLES_TO_DOWNGRADE = 4
        private const val FAST_SAMPLES_TO_UPGRADE = 6
    }
}
