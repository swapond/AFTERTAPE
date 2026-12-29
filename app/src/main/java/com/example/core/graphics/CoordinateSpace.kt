package com.example.core.graphics

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface

/**
 * Single source of truth for coordinate-space conversions across AFTERTAPE's rendering pipelines.
 *
 * Coordinate conventions:
 * - [DISPLAY_TOP_DOWN]: Normalized `(0, 0)` at TOP-LEFT, `(1, 1)` at BOTTOM-RIGHT.
 *   Used by Android [Bitmap], [android.graphics.Canvas], [OverlayRenderer], Compose overlays,
 *   and single-pass `glReadPixels` pbuffer output (`uTopDownOutput = 1.0`).
 * - [OPENGL_BOTTOM_UP]: Normalized `(0, 0)` at BOTTOM-LEFT, `(1, 1)` at TOP-RIGHT.
 *   Used by CameraX `SurfaceOutput` EGL windows, OpenGL FBO attachments, and Media3
 *   `GlEffect` framebuffers (`uTopDownOutput = 0.0`).
 *
 * Every texture source transforms between its native space and the canonical output/display
 * space exactly once at the appropriate stage—never by duplicating flips inside presets.
 */
object CoordinateSpace {

    enum class OutputOrigin {
        /** OpenGL ES / CameraX SurfaceOutput / Media3 GlEffect (v = 0 at bottom). */
        OPENGL_BOTTOM_UP,
        /** Android Bitmap / Canvas / single-pass pbuffer glReadPixels (v = 0 at top). */
        DISPLAY_TOP_DOWN,
    }

    /**
     * Converts output-viewport normalized coordinates (`screenU`, `screenV`) into canonical
     * top-down display coordinates (`displayU`, `displayV`) where `(0, 0)` is TOP-LEFT.
     * Matches the GLSL expression:
     * `vec2(screenUv.x, mix(1.0 - screenUv.y, screenUv.y, uTopDownOutput))`
     */
    fun screenToDisplayUv(
        screenU: Float,
        screenV: Float,
        topDownOutput: Boolean,
    ): Pair<Float, Float> {
        val displayV = if (topDownOutput) screenV else 1f - screenV
        return screenU to displayV
    }

    /**
     * Inverse of [screenToDisplayUv]: converts canonical top-down display coordinates back
     * into output-viewport normalized coordinates.
     */
    fun displayToScreenUv(
        displayU: Float,
        displayV: Float,
        topDownOutput: Boolean,
    ): Pair<Float, Float> {
        val screenV = if (topDownOutput) displayV else 1f - displayV
        return displayU to screenV
    }

    /**
     * Applies an affine 4x4 column-major OpenGL texture matrix (matching `uTexMatrix`) to a
     * 2D normalized screen coordinate `(screenU, screenV)`.
     */
    fun transformScreenToSourceUv(
        texMatrix4x4: FloatArray,
        screenU: Float,
        screenV: Float,
        clampOutput: Boolean = true,
    ): Pair<Float, Float> {
        val sx = if (clampOutput) screenU.coerceIn(0.001f, 0.999f) else screenU
        val sy = if (clampOutput) screenV.coerceIn(0.001f, 0.999f) else screenV
        // Column-major 4x4 matrix * (sx, sy, 0, 1)
        val u = texMatrix4x4[0] * sx + texMatrix4x4[4] * sy + texMatrix4x4[12]
        val v = texMatrix4x4[1] * sx + texMatrix4x4[5] * sy + texMatrix4x4[13]
        return if (clampOutput) {
            u.coerceIn(0.001f, 0.999f) to v.coerceIn(0.001f, 0.999f)
        } else {
            u to v
        }
    }

    /**
     * Maps all 8 standard EXIF orientation values into an Android [Matrix] that produces
     * an upright, un-mirrored Bitmap matching gallery previews (returns null for identity).
     */
    fun exifOrientationToMatrix(exifOrientation: Int): Matrix? {
        val matrix = Matrix()
        when (exifOrientation) {
            ExifInterface.ORIENTATION_NORMAL,
            ExifInterface.ORIENTATION_UNDEFINED -> return null
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
            else -> return null
        }
        return matrix
    }

    /**
     * Returns a correctly oriented Bitmap according to [exifOrientation], recycling [source]
     * only if a new transformed Bitmap was allocated and [recycleSource] is true.
     */
    fun applyExifOrientation(
        source: Bitmap,
        exifOrientation: Int,
        recycleSource: Boolean = true,
    ): Bitmap {
        val matrix = exifOrientationToMatrix(exifOrientation) ?: return source
        val transformed = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        if (recycleSource && transformed !== source) {
            source.recycle()
        }
        return transformed
    }
}
