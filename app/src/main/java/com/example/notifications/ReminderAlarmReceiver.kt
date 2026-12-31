package com.example.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

object AlarmEvents {
    private val _triggeredNoteIds = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val triggeredNoteIds = _triggeredNoteIds.asSharedFlow()

    fun emitTriggered(noteId: String) {
        _triggeredNoteIds.tryEmit(noteId)
    }
}

class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val noteId = intent.getStringExtra(NotificationHelper.EXTRA_NOTE_ID) ?: return
        if (!LocalAlarmStore.isSafeId(noteId)) return
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "nabbihni:reminder_alarm",
        )
        try {
            wakeLock.acquire(5_000L)
            val record = LocalAlarmStore.markTriggered(context, noteId) ?: return
            if (!record.reminderEnabled) return
            NotificationHelper.showPersistentReminderNotification(
                context = context,
                record = record,
                isSilentRepost = false,
            )
            AlarmEvents.emitTriggered(noteId)
        } finally {
            if (wakeLock.isHeld) {
                wakeLock.release()
            }
        }
    }
}
