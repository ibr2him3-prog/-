package com.example.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object ArabicDateFormatter {
    private val arabicLocale = Locale("ar")

    fun formatDate(millis: Long): String {
        if (millis <= 0L) return "اختر التاريخ"
        return SimpleDateFormat("EEEE، d MMMM yyyy", arabicLocale).format(Date(millis))
    }

    fun formatShortDate(millis: Long): String {
        if (millis <= 0L) return ""
        return SimpleDateFormat("d MMM", arabicLocale).format(Date(millis))
    }

    fun formatTime(millis: Long): String {
        if (millis <= 0L) return "اختر الساعة"
        return SimpleDateFormat("hh:mm a", arabicLocale).format(Date(millis))
    }

    fun formatCompactDateTime(millis: Long): String {
        if (millis <= 0L) return ""
        val calNow = Calendar.getInstance()
        val calTarget = Calendar.getInstance().apply { timeInMillis = millis }
        val timeText = formatTime(millis)
        return when {
            isSameDay(calNow, calTarget) -> "اليوم • $timeText"
            isTomorrow(calNow, calTarget) -> "غداً • $timeText"
            else -> "${formatShortDate(millis)} • $timeText"
        }
    }

    fun formatRelativeCountdown(targetMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        val diff = targetMillis - nowMillis
        if (diff <= 0L) return "حان الموعد أو مضى"
        val totalMinutes = diff / 60_000L
        val days = totalMinutes / (60L * 24L)
        val hours = (totalMinutes % (60L * 24L)) / 60L
        val minutes = totalMinutes % 60L
        return when {
            days > 0L -> "متبقي $days يوم و $hours ساعة"
            hours > 0L && minutes > 0L -> "متبقي $hours ساعة و $minutes دقيقة"
            hours > 0L -> "متبقي $hours ساعة"
            minutes > 0L -> "متبقي $minutes دقيقة"
            else -> "أقل من دقيقة"
        }
    }

    fun countWords(text: String): Int {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return 0
        return trimmed.split(Regex("\\s+")).count { it.isNotEmpty() }
    }

    private fun isSameDay(a: Calendar, b: Calendar): Boolean =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

    private fun isTomorrow(now: Calendar, target: Calendar): Boolean {
        val tomorrow = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
        return isSameDay(tomorrow, target)
    }
}
