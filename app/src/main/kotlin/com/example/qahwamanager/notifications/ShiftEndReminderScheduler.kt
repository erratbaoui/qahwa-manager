package com.example.qahwamanager.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.qahwamanager.data.db.ShiftDao
import com.example.qahwamanager.data.db.ShiftScheduleDao
import com.example.qahwamanager.data.db.StaffDao
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

/**
 * Abstraction injected into repositories so changes to shift schedules or recorded shifts
 * immediately refresh pending post-shift reminders without coupling repositories to Android APIs.
 */
interface ShiftEndReminderTrigger {
    fun refresh()
}

object NoOpShiftEndReminderTrigger : ShiftEndReminderTrigger {
    override fun refresh() = Unit
}

class AndroidShiftEndReminderTrigger(
    private val appContext: Context,
) : ShiftEndReminderTrigger {
    override fun refresh() {
        ShiftEndReminderScheduler.ensureScheduledAndCheckNow(appContext)
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ShiftEndReminderEntryPoint {
    fun shiftScheduleDao(): ShiftScheduleDao
    fun shiftDao(): ShiftDao
    fun staffDao(): StaffDao
}

/**
 * Coordinates reading Room shift/schedule state, posting any due hourly notifications,
 * auto-cancelling notifications for shifts whose earnings were recorded, and arming the next alarm.
 */
object ShiftEndReminderCoordinator {
    private const val TAG = "ShiftEndReminder"

    suspend fun checkAndReschedule(
        context: Context,
        scheduleDao: ShiftScheduleDao,
        shiftDao: ShiftDao,
        staffDao: StaffDao,
        nowMs: Long = System.currentTimeMillis(),
    ): Int {
        val appContext = context.applicationContext
        val schedules = scheduleDao.getAllSnapshot()
        val shifts = shiftDao.getAllSnapshot()
        val staff = staffDao.getAllSnapshot()

        val lastNotified = ShiftEndReminderNotifier.loadLastNotifiedMap(appContext)
        val dismissed = ShiftEndReminderNotifier.loadDismissedKeys(appContext)

        val evaluation = ShiftEndReminderEvaluator.evaluate(
            nowMs = nowMs,
            schedules = schedules,
            shifts = shifts,
            staffList = staff,
            lastNotifiedByKey = lastNotified,
            dismissedKeys = dismissed,
        )

        ShiftEndReminderNotifier.cancelResolvedNotifications(appContext, evaluation.activePendingKeys)

        var postedCount = 0
        for (reminder in evaluation.dueReminders) {
            if (ShiftEndReminderNotifier.postReminder(appContext, reminder, nowMs)) {
                postedCount++
            }
        }

        ShiftEndReminderNotifier.pruneStaleState(appContext, nowMs)
        ShiftEndReminderScheduler.scheduleNextAlarm(appContext, evaluation.nextCheckAtMillis)
        Log.d(
            TAG,
            "Evaluated shift-end reminders: due=${evaluation.dueReminders.size}, posted=$postedCount, nextAlarm=${evaluation.nextCheckAtMillis}",
        )
        return postedCount
    }
}

/**
 * Combines a targeted Doze-aware [AlarmManager] wakeup (for exact shift-end times and +1h follow-ups)
 * with a 1-hour [WorkManager] safety net so reminders still fire even if the app is closed or swiped away.
 */
object ShiftEndReminderScheduler {
    private const val ALARM_REQUEST_CODE = 4001
    private const val UNIQUE_WORK_NAME = "qahwa_shift_end_hourly_reminders"

    fun schedulePeriodicSafetyNet(context: Context) {
        val appContext = context.applicationContext
        val request = PeriodicWorkRequestBuilder<ShiftEndReminderWorker>(1, TimeUnit.HOURS).build()
        WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    fun ensureScheduledAndCheckNow(context: Context) {
        val appContext = context.applicationContext
        schedulePeriodicSafetyNet(appContext)
        val checkIntent = Intent(appContext, ShiftEndReminderReceiver::class.java).apply {
            action = ShiftEndReminderReceiver.ACTION_CHECK_SHIFT_END
        }
        appContext.sendBroadcast(checkIntent)
    }

    fun scheduleNextAlarm(context: Context, triggerAtMillis: Long?) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return

        val intent = Intent(appContext, ShiftEndReminderReceiver::class.java).apply {
            action = ShiftEndReminderReceiver.ACTION_CHECK_SHIFT_END
        }
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        if (triggerAtMillis == null) {
            alarmManager.cancel(pendingIntent)
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent,
            )
        } else {
            alarmManager.set(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent,
            )
        }
    }
}

class ShiftEndReminderWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return runCatching {
            val entryPoint = EntryPointAccessors.fromApplication(
                applicationContext,
                ShiftEndReminderEntryPoint::class.java,
            )
            ShiftEndReminderCoordinator.checkAndReschedule(
                context = applicationContext,
                scheduleDao = entryPoint.shiftScheduleDao(),
                shiftDao = entryPoint.shiftDao(),
                staffDao = entryPoint.staffDao(),
            )
            Result.success()
        }.getOrElse { err ->
            Log.w("ShiftEndReminderWorker", "Shift-end reminder check failed, will retry", err)
            Result.retry()
        }
    }
}
