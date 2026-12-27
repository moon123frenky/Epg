package com.example.engine

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object XmltvDateParser {

    /**
     * Parses XMLTV date strings such as:
     * "20261227143000 +0100", "20261227143000 +0000", "20261227143000"
     */
    fun parseToUtcMillis(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        if (trimmed.length < 12) return null

        return try {
            val year = trimmed.substring(0, 4).toInt()
            val month = trimmed.substring(4, 6).toInt() - 1
            val day = trimmed.substring(6, 8).toInt()
            val hour = trimmed.substring(8, 10).toInt()
            val minute = trimmed.substring(10, 12).toInt()
            val second = if (trimmed.length >= 14 && trimmed[12].isDigit() && trimmed[13].isDigit()) {
                trimmed.substring(12, 14).toInt()
            } else {
                0
            }

            val offsetIndex = trimmed.indexOfFirst { it == '+' || it == '-' }
            val offsetMillis = if (offsetIndex != -1 && offsetIndex + 5 <= trimmed.length) {
                val sign = if (trimmed[offsetIndex] == '-') -1 else 1
                val offHours = trimmed.substring(offsetIndex + 1, offsetIndex + 3).toIntOrNull() ?: 0
                val offMins = trimmed.substring(offsetIndex + 3, offsetIndex + 5).toIntOrNull() ?: 0
                sign * ((offHours * 60L + offMins) * 60_000L)
            } else {
                0L
            }

            val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
            cal.clear()
            cal.set(year, month, day, hour, minute, second)
            cal.timeInMillis - offsetMillis
        } catch (_: Exception) {
            null
        }
    }

    fun formatLocalTime(millis: Long): String {
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
        return sdf.format(Date(millis))
    }

    fun formatLocalDateTime(millis: Long): String {
        val sdf = SimpleDateFormat("dd.MM.yyyy. HH:mm", Locale.getDefault())
        return sdf.format(Date(millis))
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.2f MB", mb)
    }
}
