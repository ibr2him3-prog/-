package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.util.Calendar
import kotlin.math.abs

enum class RecurrenceType(val labelAr: String) {
    NONE("مرة واحدة"),
    DAILY("يومي"),
    WEEKLY("أسبوعي"),
    MONTHLY("شهري");

    companion object {
        fun fromRaw(raw: String?): RecurrenceType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NONE
    }
}

enum class NoteFilter(val labelAr: String) {
    ALL("الكل"),
    DAILY("يومي"),
    WEEKLY("أسبوعي"),
    MONTHLY("شهري"),
    WITH_REMINDER("مع تذكير"),
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@Keep
@IgnoreExtraProperties
data class NoteItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val content: String = "",
    val colorHex: String = "#FAF7F2",
    val recurrence: String = RecurrenceType.NONE.name,
    val reminderEnabled: Boolean = false,
    val reminderAtMillis: Long = 0L,
    val alarmTriggered: Boolean = false,
    val pinned: Boolean = false,
    val notificationId: Long = 1L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val recurrenceType: RecurrenceType
        get() = RecurrenceType.fromRaw(recurrence)

    val safeNotificationId: Int
        get() = notificationId.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()

    val displayTitle: String
        get() = when {
            title.isNotBlank() -> title.trim()
            content.isNotBlank() -> content.trim().lineSequence().first().take(50)
            else -> "ملاحظة بدون عنوان"
        }

    val isEffectivelyEmpty: Boolean
        get() = title.isBlank() && content.isBlank() && !reminderEnabled
}

object NoteSchedulingHelper {
    const val MAX_TITLE_LENGTH = 200
    const val MAX_CONTENT_LENGTH = 400_000

    fun stableNotificationId(docId: String): Long {
        val raw = abs(docId.hashCode().toLong())
        return if (raw == 0L) 1L else raw.coerceAtMost(2_000_000_000L)
    }

    /**
     * Computes the next future timestamp strictly after [nowMillis] matching the chosen
     * [recurrence] cadence (same hour & minute).
     */
    fun computeNextOccurrence(
        baseTriggerMillis: Long,
        recurrence: RecurrenceType,
        nowMillis: Long = System.currentTimeMillis(),
    ): Long {
        if (recurrence == RecurrenceType.NONE) return baseTriggerMillis
        val cal = Calendar.getInstance().apply {
            timeInMillis = if (baseTriggerMillis > 0L) baseTriggerMillis else nowMillis
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        var guard = 0
        while (cal.timeInMillis <= nowMillis && guard < 1000) {
            when (recurrence) {
                RecurrenceType.DAILY -> cal.add(Calendar.DAY_OF_YEAR, 1)
                RecurrenceType.WEEKLY -> cal.add(Calendar.WEEK_OF_YEAR, 1)
                RecurrenceType.MONTHLY -> cal.add(Calendar.MONTH, 1)
                RecurrenceType.NONE -> break
            }
            guard++
        }
        return cal.timeInMillis
    }

    fun defaultUpcomingReminderMillis(): Long {
        val cal = Calendar.getInstance().apply {
            add(Calendar.HOUR_OF_DAY, 1)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }
}
