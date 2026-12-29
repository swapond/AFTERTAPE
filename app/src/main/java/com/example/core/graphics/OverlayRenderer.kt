package com.example.core.graphics

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Typeface
import com.example.core.model.EffectParameters
import com.example.core.model.FrameStyle
import com.example.core.model.TimestampFormat
import com.example.core.model.TimestampStyle
import com.example.core.util.DateFormatter

/**
 * Renders optional vintage timestamps, REC indicator, and analog film/camcorder
 * borders to a reusable transparent ARGB bitmap for burn-in onto exported media
 * and real-time GL compositing.
 */
object OverlayRenderer {

    fun hasOverlay(params: EffectParameters): Boolean =
        params.timestampFormat != TimestampFormat.NONE ||
            params.frameStyle != FrameStyle.NONE ||
            params.showRecIndicator

    fun renderOverlayBitmap(
        width: Int,
        height: Int,
        params: EffectParameters,
        timestampMs: Long = System.currentTimeMillis(),
        targetBitmap: Bitmap? = null,
    ): Bitmap {
        val safeW = width.coerceAtLeast(16)
        val safeH = height.coerceAtLeast(16)
        val bitmap = if (targetBitmap != null && targetBitmap.width == safeW && targetBitmap.height == safeH) {
            targetBitmap
        } else {
            Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        }
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        drawOverlay(canvas, safeW, safeH, params, timestampMs)
        return bitmap
    }

    fun drawOverlay(
        canvas: Canvas,
        width: Int,
        height: Int,
        params: EffectParameters,
        timestampMs: Long = System.currentTimeMillis(),
    ) {
        val minSide = minOf(width, height).toFloat()

        // 1. Optional vintage frame border
        when (params.frameStyle) {
            FrameStyle.NONE -> Unit
            FrameStyle.ROUNDED_FILM -> {
                val stroke = minSide * 0.032f
                val corner = minSide * 0.055f
                val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#0A0A0A")
                    style = Paint.Style.STROKE
                    strokeWidth = stroke * 2f
                }
                canvas.drawRoundRect(
                    RectF(0f, 0f, width.toFloat(), height.toFloat()),
                    corner,
                    corner,
                    framePaint,
                )
            }
            FrameStyle.LETTERBOX -> {
                val barH = height * 0.105f
                val barPaint = Paint().apply { color = Color.parseColor("#080808") }
                canvas.drawRect(0f, 0f, width.toFloat(), barH, barPaint)
                canvas.drawRect(0f, height - barH, width.toFloat(), height.toFloat(), barPaint)
            }
            FrameStyle.DISPOSABLE -> {
                val border = minSide * 0.022f
                val borderPaint = Paint().apply {
                    color = Color.parseColor("#141311")
                    style = Paint.Style.STROKE
                    strokeWidth = border * 2f
                }
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), borderPaint)
                val innerPaint = Paint().apply {
                    color = Color.parseColor("#66EDE8DD")
                    style = Paint.Style.STROKE
                    strokeWidth = (minSide * 0.002f).coerceAtLeast(1.5f)
                }
                canvas.drawRect(border, border, width - border, height - border, innerPaint)
            }
            FrameStyle.CAMCORDER -> {
                val inset = minSide * 0.055f
                val arm = minSide * 0.055f
                val strokeW = (minSide * 0.0045f).coerceAtLeast(2f)
                val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#D8EDE8DD")
                    style = Paint.Style.STROKE
                    strokeWidth = strokeW
                }
                // Top-left
                canvas.drawLine(inset, inset, inset + arm, inset, bracketPaint)
                canvas.drawLine(inset, inset, inset, inset + arm, bracketPaint)
                // Top-right
                canvas.drawLine(width - inset, inset, width - inset - arm, inset, bracketPaint)
                canvas.drawLine(width - inset, inset, width - inset, inset + arm, bracketPaint)
                // Bottom-left
                canvas.drawLine(inset, height - inset, inset + arm, height - inset, bracketPaint)
                canvas.drawLine(inset, height - inset, inset, height - inset - arm, bracketPaint)
                // Bottom-right
                canvas.drawLine(width - inset, height - inset, width - inset - arm, height - inset, bracketPaint)
                canvas.drawLine(width - inset, height - inset, width - inset, height - inset - arm, bracketPaint)
            }
        }

        // 2. Optional REC indicator
        if (params.showRecIndicator) {
            val padX = minSide * 0.065f
            val padY = minSide * 0.08f
            val dotRadius = (minSide * 0.011f).coerceAtLeast(4f)
            val recPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#CE5148")
                style = Paint.Style.FILL
            }
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#F0EDE8DD")
                textSize = (minSide * 0.032f).coerceAtLeast(14f)
                typeface = Typeface.MONOSPACE
                setShadowLayer(4f, 1f, 1f, Color.argb(180, 0, 0, 0))
            }
            canvas.drawCircle(padX + dotRadius, padY, dotRadius, recPaint)
            canvas.drawText("REC", padX + dotRadius * 2.9f, padY + textPaint.textSize * 0.34f, textPaint)
        }

        // 3. Optional timestamp
        val dateText = DateFormatter.formatTimestamp(
            format = params.timestampFormat,
            customText = params.customTimestampText,
            timestampMs = timestampMs,
        )
        if (dateText.isNotEmpty()) {
            val sizePx = when (params.timestampStyle) {
                TimestampStyle.CLASSIC_ORANGE -> minSide * 0.044f
                TimestampStyle.CAMCORDER_WHITE -> minSide * 0.038f
                TimestampStyle.ANALOG_METADATA -> minSide * 0.026f
                TimestampStyle.VHS_TECHNICAL -> minSide * 0.034f
            }.coerceAtLeast(14f)

            val colorInt = when (params.timestampStyle) {
                TimestampStyle.CLASSIC_ORANGE -> Color.parseColor("#EE8034")
                TimestampStyle.CAMCORDER_WHITE -> Color.parseColor("#E6EDE8DD")
                TimestampStyle.ANALOG_METADATA -> Color.parseColor("#CCC6A36B")
                TimestampStyle.VHS_TECHNICAL -> Color.parseColor("#E6E8E2D2")
            }

            val shadowColor = when (params.timestampStyle) {
                TimestampStyle.CLASSIC_ORANGE -> Color.argb(165, 220, 75, 18)
                else -> Color.argb(190, 0, 0, 0)
            }

            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = colorInt
                textSize = sizePx
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                letterSpacing = if (params.timestampStyle == TimestampStyle.VHS_TECHNICAL) 0.14f else 0.08f
                setShadowLayer(sizePx * 0.22f, 1.5f, 1.5f, shadowColor)
            }

            val label = if (params.timestampStyle == TimestampStyle.VHS_TECHNICAL) {
                "SP  $dateText"
            } else {
                dateText
            }
            val padRight = minSide * 0.065f
            val padBottom = minSide * 0.08f
            val measured = textPaint.measureText(label)
            val x = if (params.timestampStyle == TimestampStyle.CAMCORDER_WHITE || params.timestampStyle == TimestampStyle.VHS_TECHNICAL) {
                padRight
            } else {
                (width - measured - padRight).coerceAtLeast(12f)
            }
            val y = (height - padBottom).coerceAtLeast(sizePx + 8f)
            canvas.drawText(label, x, y, textPaint)
        }
    }
}
