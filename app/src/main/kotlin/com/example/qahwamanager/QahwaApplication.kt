package com.example.qahwamanager

import android.app.Application
import com.example.qahwamanager.notifications.CoOwnerAlertPoller
import com.example.qahwamanager.notifications.LowStockScheduler
import com.example.qahwamanager.notifications.ShiftEndReminderScheduler
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class QahwaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        LowStockScheduler.scheduleBiHourlyCheck(this)
        CoOwnerAlertPoller.schedulePeriodicSync(this)
        ShiftEndReminderScheduler.ensureScheduledAndCheckNow(this)
    }
}
