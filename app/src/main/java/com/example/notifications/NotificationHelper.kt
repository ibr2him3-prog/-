package com.example.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.RecurrenceType

object NotificationHelper {
    const val CHANNEL_ID = "nabbihni_persistent_reminders_v2"
    const val EXTRA_NOTE_ID = "extra_nabbihni_note_id"
    const val ACTION_REPOST_IF_ACTIVE = "com.example.nabbihni.ACTION_REPOST_IF_ACTIVE"

    private const val TAG = "NotificationHelper"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = manager.getNotificationChannel(CHANNEL_ID)
            if (existing != null) return

            val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.notification_channel_desc)
                enableLights(true)
                lightColor = Color.parseColor("#C98A1C")
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 450L, 200L, 450L, 200L, 600L)
                // Hide private note content on the lock screen by default
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                setSound(alarmUri, audioAttributes)
                setShowBadge(true)
                try {
                    setBypassDnd(true)
                } catch (_: Exception) {
                    // Best-effort if OS restricts DnD bypass
                }
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        val managerEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        if (!managerEnabled) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    /**
     * Posts a sticky, ongoing, non-dismissible notification with NO dismiss action button
     * and a redacted public lock-screen version so private note content stays confidential.
     */
    fun showPersistentReminderNotification(
        context: Context,
        record: LocalAlarmRecord,
        isSilentRepost: Boolean = false,
    ) {
        if (!LocalAlarmStore.isSafeId(record.noteId)) return
        ensureChannel(context)
        if (!hasNotificationPermission(context)) {
            Log.w(TAG, "POST_NOTIFICATIONS permission not granted; skipping post")
            return
        }

        val openNoteIntent = Intent(context, MainActivity::class.java).apply {
            `package` = context.packageName
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_NOTE_ID, record.noteId)
            data = android.net.Uri.parse("nabbihni://note/${record.noteId}")
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            record.notificationId,
            openNoteIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val repostIntent = Intent(context, ReminderActionReceiver::class.java).apply {
            `package` = context.packageName
            action = ACTION_REPOST_IF_ACTIVE
            putExtra(EXTRA_NOTE_ID, record.noteId)
        }
        val deletePendingIntent = PendingIntent.getBroadcast(
            context,
            record.notificationId + 100_000,
            repostIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val accentColor = try {
            val parsed = Color.parseColor(record.colorHex)
            if (parsed == Color.parseColor("#FAF7F2")) Color.parseColor("#0E4E4D") else parsed
        } catch (_: Exception) {
            Color.parseColor("#0E4E4D")
        }

        val recurrenceLabel = RecurrenceType.fromRaw(record.recurrence).labelAr
        val bodyText = record.contentPreview.ifBlank {
            context.getString(R.string.notification_body_fallback)
        }
        val subText = "$recurrenceLabel • ${context.getString(R.string.notification_persistent_tag)}"

        // Redacted lock-screen notification prevents leaking personal note text while locked
        val publicLockScreenNotification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_reminder_bell)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText("لديك تذكير مهم • افتح الجهاز لعرض الملاحظة وإيقاف التنبيه")
            .setColor(Color.parseColor("#0E4E4D"))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .build()

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_reminder_bell)
            .setContentTitle(record.title.ifBlank { context.getString(R.string.note_untitled) })
            .setContentText(bodyText)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("$bodyText\n\n${context.getString(R.string.notification_persistent_tag)}"),
            )
            .setSubText(subText)
            .setColor(accentColor)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicLockScreenNotification)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(isSilentRepost)
            .setSilent(isSilentRepost)
            .setVibrate(
                if (isSilentRepost) null else longArrayOf(0L, 450L, 200L, 450L, 200L, 600L),
            )
            .setContentIntent(contentPendingIntent)
            .setDeleteIntent(deletePendingIntent)
            .build()

        notification.flags = notification.flags or
            Notification.FLAG_ONGOING_EVENT or
            Notification.FLAG_NO_CLEAR

        try {
            NotificationManagerCompat.from(context).notify(record.notificationId, notification)
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException posting persistent notification", e)
        }
    }

    fun cancelNotification(context: Context, notificationId: Int) {
        NotificationManagerCompat.from(context).cancel(notificationId)
    }

    fun cancelAllNotifications(context: Context) {
        NotificationManagerCompat.from(context).cancelAll()
    }
}
