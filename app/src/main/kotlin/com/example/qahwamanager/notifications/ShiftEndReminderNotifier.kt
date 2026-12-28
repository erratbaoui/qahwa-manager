package com.example.qahwamanager.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.qahwamanager.MainActivity
import com.example.qahwamanager.R

/**
 * Persists per-shift hourly reminder state and posts/cancels localized Android notifications
 * reminding the owner to record earnings and spendings after each shift ends.
 */
object ShiftEndReminderNotifier {
    const val CHANNEL_ID = "shift_end_reminder_channel"

    private const val PREFS_NAME = "qahwa_shift_end_reminder_prefs"
    private const val PREFIX_LAST_NOTIFIED = "last_notified_"
    private const val PREFIX_DISMISSED = "dismissed_"
    private const val KEY_ACTIVE_KEYS = "active_posted_keys"
    private const val PRUNE_AGE_MS = 7L * 24 * 60 * 60 * 1000L

    fun notificationIdFor(key: String): Int = 4000 + (key.hashCode() and 0x7FFF)

    fun loadLastNotifiedMap(context: Context): Map<String, Long> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val result = mutableMapOf<String, Long>()
        for ((k, v) in prefs.all) {
            if (k.startsWith(PREFIX_LAST_NOTIFIED) && v is Long) {
                result[k.removePrefix(PREFIX_LAST_NOTIFIED)] = v
            }
        }
        return result
    }

    fun loadDismissedKeys(context: Context): Set<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val result = mutableSetOf<String>()
        for ((k, v) in prefs.all) {
            if (k.startsWith(PREFIX_DISMISSED) && v is Long) {
                result += k.removePrefix(PREFIX_DISMISSED)
            }
        }
        return result
    }

    fun markDismissed(context: Context, key: String, nowMs: Long = System.currentTimeMillis()) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val active = prefs.getStringSet(KEY_ACTIVE_KEYS, emptySet()).orEmpty().toMutableSet()
        active.remove(key)
        prefs.edit()
            .putLong(PREFIX_DISMISSED + key, nowMs)
            .putStringSet(KEY_ACTIVE_KEYS, active)
            .apply()
        NotificationManagerCompat.from(context).cancel(notificationIdFor(key))
    }

    /** Cancels notifications for any previously alerted shifts that are now recorded/settled or expired. */
    fun cancelResolvedNotifications(context: Context, activePendingKeys: Set<String>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val posted = prefs.getStringSet(KEY_ACTIVE_KEYS, emptySet()).orEmpty()
        if (posted.isEmpty()) return

        val manager = NotificationManagerCompat.from(context)
        val remaining = posted.toMutableSet()
        var changed = false
        for (key in posted) {
            if (key !in activePendingKeys) {
                manager.cancel(notificationIdFor(key))
                remaining.remove(key)
                changed = true
            }
        }
        if (changed) {
            prefs.edit().putStringSet(KEY_ACTIVE_KEYS, remaining).apply()
        }
    }

    fun postReminder(
        context: Context,
        reminder: PendingShiftReminder,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        if (!NotificationContextHelper.hasPostNotificationPermission(context)) return false

        val localizedContext = NotificationContextHelper.createLocalizedContext(context)
        ensureChannel(localizedContext)

        val timeRange = "${reminder.startTimeLabel}–${reminder.endTimeLabel}"
        val title = localizedContext.getString(R.string.shift_end_reminder_title)
        val body = if (reminder.hoursSinceEnd <= 0) {
            localizedContext.getString(
                R.string.shift_end_reminder_body_now,
                reminder.staffName,
                timeRange,
            )
        } else {
            localizedContext.getString(
                R.string.shift_end_reminder_body_hourly,
                reminder.staffName,
                timeRange,
                reminder.hoursSinceEnd,
            )
        }

        val notifId = notificationIdFor(reminder.key)
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val dismissIntent = Intent(context, ShiftEndReminderReceiver::class.java).apply {
            action = ShiftEndReminderReceiver.ACTION_DISMISS_REMINDER
            putExtra(ShiftEndReminderReceiver.EXTRA_REMINDER_KEY, reminder.key)
        }
        val dismissPendingIntent = PendingIntent.getBroadcast(
            context,
            notifId + 10_000,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(localizedContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_qahwa_logo)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(contentPendingIntent)
            .setAutoCancel(true)
            .addAction(
                0,
                localizedContext.getString(R.string.shift_end_reminder_mark_done),
                dismissPendingIntent,
            )
            .build()

        if (!NotificationContextHelper.postNotification(context, notifId, notification)) return false

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val active = prefs.getStringSet(KEY_ACTIVE_KEYS, emptySet()).orEmpty().toMutableSet()
        active += reminder.key
        prefs.edit()
            .putLong(PREFIX_LAST_NOTIFIED + reminder.key, nowMs)
            .putStringSet(KEY_ACTIVE_KEYS, active)
            .apply()
        return true
    }

    /** Removes persisted state older than 7 days so SharedPreferences stays tiny. */
    fun pruneStaleState(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cutoff = nowMs - PRUNE_AGE_MS
        val editor = prefs.edit()
        var changed = false
        for ((k, v) in prefs.all) {
            if ((k.startsWith(PREFIX_LAST_NOTIFIED) || k.startsWith(PREFIX_DISMISSED)) && v is Long && v < cutoff) {
                editor.remove(k)
                changed = true
            }
        }
        if (changed) editor.apply()
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channelName = context.getString(R.string.shift_end_reminder_channel)
            val channel = NotificationChannel(
                CHANNEL_ID,
                channelName,
                NotificationManager.IMPORTANCE_HIGH,
            )
            val manager = context.getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }
}
