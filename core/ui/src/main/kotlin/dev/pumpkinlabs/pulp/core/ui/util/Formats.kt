package dev.pumpkinlabs.pulp.core.ui.util

import java.text.DateFormat
import java.util.Date
import java.util.Locale

object Formats {
    fun date(epochMs: Long?, locale: Locale = Locale.getDefault()): String {
        if (epochMs == null || epochMs <= 0L) return "—"
        return DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(epochMs))
    }

    fun dateTime(epochMs: Long?, locale: Locale = Locale.getDefault()): String {
        if (epochMs == null || epochMs <= 0L) return "—"
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale).format(Date(epochMs))
    }

    fun hex(argb: Long, includeAlpha: Boolean = false): String =
        if (includeAlpha) String.format(Locale.US, "#%08X", argb) else String.format(Locale.US, "#%06X", argb and 0xFFFFFF)

    /** Parses #RRGGBB, RRGGBB, #AARRGGBB or AARRGGBB. Returns an opaque ARGB value by default. */
    fun parseHex(input: String): Long? {
        val clean = input.trim().removePrefix("#")
        if (clean.length != 6 && clean.length != 8) return null
        if (!clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        val value = clean.toLongOrNull(16) ?: return null
        return if (clean.length == 6) 0xFF000000L or value else value
    }

    fun bytes(bytes: Long): String {
        if (bytes < 0) return "—"
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var idx = -1
        while (value >= 1024.0 && idx < units.lastIndex) {
            value /= 1024.0
            idx++
        }
        return if (value >= 100) "${Math.round(value)} ${units[idx]}" else String.format(Locale.US, "%.1f %s", value, units[idx])
    }

    fun duration(seconds: Long): String {
        val s = seconds.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        return when {
            h > 0 -> "${h}h ${m}m"
            m > 0 -> "${m}m"
            else -> "${s}s"
        }
    }
}
