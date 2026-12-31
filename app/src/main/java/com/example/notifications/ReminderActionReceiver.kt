package com.example.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Guards against Android 14+ swipe dismissal of ongoing notifications.
 * Whenever a persistent reminder notification is swiped away while the user has NOT yet
 * opened the note inside the app and stopped the reminder, it is immediately re-posted.
 */
class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != NotificationHelper.ACTION_REPOST_IF_ACTIVE) return
        val noteId = intent.getStringExtra(NotificationHelper.EXTRA_NOTE_ID) ?: return
        if (!LocalAlarmStore.isSafeId(noteId)) return
        val record = LocalAlarmStore.getByNoteId(context, noteId) ?: return
        if (record.reminderEnabled && record.alarmTriggered) {
            NotificationHelper.showPersistentReminderNotification(
                context = context,
                record = record,
                isSilentRepost = true,
            )
        }
    }
}
