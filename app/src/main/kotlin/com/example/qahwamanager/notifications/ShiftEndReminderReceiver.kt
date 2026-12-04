package com.example.qahwamanager.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.qahwamanager.data.db.ShiftDao
import com.example.qahwamanager.data.db.ShiftScheduleDao
import com.example.qahwamanager.data.db.StaffDao
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class ShiftEndReminderReceiver : BroadcastReceiver() {

    @Inject
    lateinit var shiftScheduleDao: ShiftScheduleDao

    @Inject
    lateinit var shiftDao: ShiftDao

    @Inject
    lateinit var staffDao: StaffDao

    override fun onReceive(context: Context, intent: Intent?) {
        val appContext = context.applicationContext
        val action = intent?.action

        if (action == ACTION_DISMISS_REMINDER) {
            val key = intent.getStringExtra(EXTRA_REMINDER_KEY)
            if (!key.isNullOrBlank()) {
                ShiftEndReminderNotifier.markDismissed(appContext, key)
            }
        }

        if (
            action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED
        ) {
            ShiftEndReminderScheduler.schedulePeriodicSafetyNet(appContext)
        }

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                ShiftEndReminderCoordinator.checkAndReschedule(
                    context = appContext,
                    scheduleDao = shiftScheduleDao,
                    shiftDao = shiftDao,
                    staffDao = staffDao,
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_CHECK_SHIFT_END = "com.example.qahwamanager.action.CHECK_SHIFT_END_REMINDERS"
        const val ACTION_DISMISS_REMINDER = "com.example.qahwamanager.action.DISMISS_SHIFT_END_REMINDER"
        const val EXTRA_REMINDER_KEY = "extra_reminder_key"
    }
}
