package com.example.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.MainActivity
import com.example.data.NoteItem

object ReminderScheduler {
    private const val TAG = "ReminderScheduler"

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return alarmManager.canScheduleExactAlarms()
    }

    fun scheduleNoteReminder(context: Context, note: NoteItem) {
        if (note.id.isBlank()) return
        if (!note.reminderEnabled || note.reminderAtMillis <= 0L) {
            cancelNoteAlarm(context, note.id, note.safeNotificationId)
            LocalAlarmStore.remove(context, note.id)
            return
        }

        val existing = LocalAlarmStore.getByNoteId(context, note.id)
        val alreadyTriggered = note.alarmTriggered || existing?.alarmTriggered == true
        LocalAlarmStore.upsertFromNote(context, note, overrideTriggered = alreadyTriggered)

        val record = LocalAlarmStore.getByNoteId(context, note.id) ?: return
        if (alreadyTriggered) {
            // Keep the sticky notification visible until explicitly stopped inside the note
            NotificationHelper.showPersistentReminderNotification(
                context = context,
                record = record,
                isSilentRepost = true,
            )
            return
        }

        scheduleRecord(context, record)
    }

    fun scheduleRecord(context: Context, record: LocalAlarmRecord) {
        if (!record.reminderEnabled || record.reminderAtMillis <= 0L) return

        val now = System.currentTimeMillis()
        if (record.reminderAtMillis <= now) {
            // Due right now (e.g., past-due after reboot) -> trigger persistent notification immediately
            val triggered = LocalAlarmStore.markTriggered(context, record.noteId) ?: record.copy(alarmTriggered = true)
            NotificationHelper.showPersistentReminderNotification(context, triggered, isSilentRepost = false)
            return
        }

        if (!LocalAlarmStore.isSafeId(record.noteId)) return

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            `package` = context.packageName
            putExtra(NotificationHelper.EXTRA_NOTE_ID, record.noteId)
            data = android.net.Uri.parse("nabbihni://alarm/${record.noteId}")
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            record.notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val showIntent = Intent(context, MainActivity::class.java).apply {
            `package` = context.packageName
            putExtra(NotificationHelper.EXTRA_NOTE_ID, record.noteId)
        }
        val showPendingIntent = PendingIntent.getActivity(
            context,
            record.notificationId + 200_000,
            showIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        try {
            if (canScheduleExactAlarms(context)) {
                val info = AlarmManager.AlarmClockInfo(record.reminderAtMillis, showPendingIntent)
                alarmManager.setAlarmClock(info, pendingIntent)
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    record.reminderAtMillis,
                    pendingIntent,
                )
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Exact alarm denied; falling back to inexact allow-while-idle", e)
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                record.reminderAtMillis,
                pendingIntent,
            )
        }
    }

    fun cancelNoteAlarm(context: Context, noteId: String, notificationId: Int) {
        if (!LocalAlarmStore.isSafeId(noteId)) return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            `package` = context.packageName
            putExtra(NotificationHelper.EXTRA_NOTE_ID, noteId)
            data = android.net.Uri.parse("nabbihni://alarm/$noteId")
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()
        NotificationHelper.cancelNotification(context, notificationId)
    }

    fun stopAndClearNoteReminder(context: Context, noteId: String, notificationId: Int) {
        // Clear LocalAlarmStore FIRST so deleteIntent never re-posts the notification
        LocalAlarmStore.remove(context, noteId)
        cancelNoteAlarm(context, noteId, notificationId)
    }

    fun acknowledgeAndScheduleNext(
        context: Context,
        note: NoteItem,
        nextTriggerAtMillis: Long,
    ) {
        // Clear triggered flag first so notification cancels cleanly
        NotificationHelper.cancelNotification(context, note.safeNotificationId)
        val updatedNote = note.copy(
            reminderEnabled = true,
            reminderAtMillis = nextTriggerAtMillis,
            alarmTriggered = false,
        )
        LocalAlarmStore.upsertFromNote(context, updatedNote, overrideTriggered = false)
        LocalAlarmStore.getByNoteId(context, note.id)?.let { scheduleRecord(context, it) }
    }

    fun rescheduleAllFromStore(context: Context) {
        val all = LocalAlarmStore.getAll(context)
        for (record in all) {
            if (!record.reminderEnabled) continue
            if (record.alarmTriggered) {
                NotificationHelper.showPersistentReminderNotification(
                    context = context,
                    record = record,
                    isSilentRepost = true,
                )
            } else if (record.reminderAtMillis > 0L) {
                scheduleRecord(context, record)
            }
        }
    }
}
