package com.example.core.util

import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.example.core.model.AdaptiveQualityTier

object AspectRatioMath {
    /**
     * Computes a centered crop rectangle [left, top, right, bottom] inside a source
     * frame of dimensions (srcW x srcH) matching targetAspect = width / height.
     */
    fun computeCenterCropRect(
        srcW: Int,
        srcH: Int,
        targetWidthOverHeight: Float,
    ): CropRect {
        if (srcW <= 0 || srcH <= 0 || targetWidthOverHeight <= 0f) {
            return CropRect(0, 0, srcW.coerceAtLeast(1), srcH.coerceAtLeast(1))
        }
        val srcAspect = srcW.toFloat() / srcH.toFloat()
        return if (srcAspect > targetWidthOverHeight) {
            val cropW = (srcH * targetWidthOverHeight).toInt().coerceIn(1, srcW)
            val left = (srcW - cropW) / 2
            CropRect(left, 0, left + cropW, srcH)
        } else {
            val cropH = (srcW / targetWidthOverHeight).toInt().coerceIn(1, srcH)
            val top = (srcH - cropH) / 2
            CropRect(0, top, srcW, top + cropH)
        }
    }

    data class CropRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = (right - left).coerceAtLeast(1)
        val height: Int get() = (bottom - top).coerceAtLeast(1)
    }
}

class ThermalMonitor(
    context: Context,
    private val performanceManager: PerformanceManager? = null,
) {
    private val powerManager = context.getSystemService(PowerManager::class.java)

    fun recommendedQualityTier(): AdaptiveQualityTier {
        performanceManager?.let { return it.recommendedQualityTier() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && powerManager != null) {
            return when (powerManager.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE,
                PowerManager.THERMAL_STATUS_LIGHT -> AdaptiveQualityTier.HIGH
                PowerManager.THERMAL_STATUS_MODERATE -> AdaptiveQualityTier.BALANCED
                else -> AdaptiveQualityTier.COMPATIBILITY
            }
        }
        return AdaptiveQualityTier.BALANCED
    }
}
