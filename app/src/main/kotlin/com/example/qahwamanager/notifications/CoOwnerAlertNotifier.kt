package com.example.qahwamanager.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.qahwamanager.MainActivity
import com.example.qahwamanager.R
import com.example.qahwamanager.ui.common.AppLocaleManager
import com.example.qahwamanager.ui.owner.FinancialReportExporter
import com.example.qahwamanager.util.formatQuantity
import java.util.Locale

enum class CoOwnerAlertType { EARNINGS, SPENDING, LOW_STOCK }

data class CoOwnerAlert(
    val id: String,
    val type: CoOwnerAlertType,
    val title: String,
    val amountCentimes: Long? = null,
    val quantity: Double? = null,
    val unit: String? = null,
    val actorUid: String,
    val actorName: String = "",
    val createdAt: Long,
)

/**
 * Posts localized real-time Android notifications to Co-Owners when another café member
 * records new earnings, logs a spending, or drops an inventory item to low stock.
 */
object CoOwnerAlertNotifier {
    const val CHANNEL_ID = "co_owner_activity_channel"
    private const val PREFS_NAME = "qahwa_co_owner_alerts_prefs"

    /** Pure filter rule: notify only for alerts created by someone else after [lastSeenMs]. */
    fun shouldNotify(alert: CoOwnerAlert, currentUid: String?, lastSeenMs: Long): Boolean {
        if (currentUid.isNullOrBlank()) return false
        if (alert.actorUid == currentUid) return false
        return alert.createdAt > lastSeenMs
    }

    /** Returns the persisted watermark for [cafeId], seeding it to [nowMs] on first run. */
    fun getOrInitLastSeen(context: Context, cafeId: String, nowMs: Long = System.currentTimeMillis()): Long {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = "last_seen_$cafeId"
        val existing = prefs.getLong(key, 0L)
        if (existing > 0L) return existing
        prefs.edit().putLong(key, nowMs).apply()
        return nowMs
    }

    fun updateLastSeen(context: Context, cafeId: String, timestampMs: Long) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = "last_seen_$cafeId"
        val current = prefs.getLong(key, 0L)
        if (timestampMs > current) {
            prefs.edit().putLong(key, timestampMs).apply()
        }
    }

    fun notifyIfRelevant(
        context: Context,
        cafeId: String,
        currentUid: String?,
        alert: CoOwnerAlert,
    ): Boolean {
        val lastSeen = getOrInitLastSeen(context, cafeId)
        if (!shouldNotify(alert, currentUid, lastSeen)) return false

        updateLastSeen(context, cafeId, alert.createdAt)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }

        val localizedContext = createLocalizedContext(context)
        val locale = Locale.forLanguageTag(AppLocaleManager.getSavedLanguage(context))
        ensureChannel(localizedContext)

        val actorSuffix = if (alert.actorName.isNotBlank()) " · ${alert.actorName}" else ""
        val (notifTitle, notifBody) = when (alert.type) {
            CoOwnerAlertType.EARNINGS -> {
                val amount = "${FinancialReportExporter.formatMadPlain(alert.amountCentimes ?: 0L)} MAD"
                localizedContext.getString(R.string.co_owner_alert_earnings_title) to
                    localizedContext.getString(R.string.co_owner_alert_earnings_body, amount, alert.title) + actorSuffix
            }
            CoOwnerAlertType.SPENDING -> {
                val amount = "${FinancialReportExporter.formatMadPlain(alert.amountCentimes ?: 0L)} MAD"
                localizedContext.getString(R.string.co_owner_alert_spending_title) to
                    localizedContext.getString(R.string.co_owner_alert_spending_body, amount, alert.title) + actorSuffix
            }
            CoOwnerAlertType.LOW_STOCK -> {
                val qtyText = "${formatQuantity(alert.quantity ?: 0.0, locale)} ${alert.unit.orEmpty()}".trim()
                localizedContext.getString(R.string.co_owner_alert_low_stock_title) to
                    localizedContext.getString(R.string.co_owner_alert_low_stock_body, alert.title, qtyText) + actorSuffix
            }
        }

        val notificationId = 3000 + (alert.id.hashCode() and 0x7FFF)
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(localizedContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_qahwa_logo)
            .setContentTitle(notifTitle)
            .setContentText(notifBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notifBody))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(notificationId, notification)
        return true
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channelName = context.getString(R.string.co_owner_alert_channel)
            val channel = NotificationChannel(
                CHANNEL_ID,
                channelName,
                NotificationManager.IMPORTANCE_HIGH,
            )
            val manager = context.getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun createLocalizedContext(context: Context): Context {
        val lang = AppLocaleManager.getSavedLanguage(context)
        val locale = Locale.forLanguageTag(lang)
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return context.createConfigurationContext(config)
    }
}
