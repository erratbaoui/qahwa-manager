package com.example.qahwamanager.notifications

import android.Manifest
import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.qahwamanager.ui.common.AppLocaleManager
import java.util.Locale

internal object NotificationContextHelper {

    fun hasPostNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Posts [notification] if the user allows notifications. Returns false when the permission is
     * missing or was revoked between the check and the call.
     */
    fun postNotification(context: Context, id: Int, notification: Notification): Boolean {
        if (!hasPostNotificationPermission(context)) return false
        return try {
            NotificationManagerCompat.from(context).notify(id, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun createLocalizedContext(context: Context): Context {
        val lang = AppLocaleManager.getSavedLanguage(context)
        val locale = Locale.forLanguageTag(lang)
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return context.createConfigurationContext(config)
    }
}
