package com.example.core.util

import com.example.core.model.TimestampFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DateFormatter {
    fun formatTimestamp(
        format: TimestampFormat,
        customText: String = "",
        timestampMs: Long = System.currentTimeMillis(),
    ): String {
        if (format == TimestampFormat.NONE) return ""
        if (format == TimestampFormat.CUSTOM) return customText.trim().ifEmpty { "''98 08 14" }
        val pattern = format.pattern ?: return ""
        return SimpleDateFormat(pattern, Locale.US).format(Date(timestampMs))
    }

    fun formatDuration(durationMs: Long): String {
        val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatArchiveDateHeader(timestampMs: Long): String {
        return SimpleDateFormat("MMM dd, yyyy", Locale.US).format(Date(timestampMs)).uppercase()
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "0 KB"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
        return String.format(Locale.US, "%.1f MB", kb / 1024.0)
    }
}
