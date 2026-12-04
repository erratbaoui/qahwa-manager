package com.example.qahwamanager.notifications

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.qahwamanager.data.cloud.CafeWorkspaceRepository
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

/**
 * Background poller that fetches unread Co-Owner activity alerts (earnings, spendings, low stock)
 * from Cloud Firestore even when the app is closed or swiped away, running on the free Spark Plan
 * via AndroidX [WorkManager] every 15 minutes whenever network connectivity is available.
 */
object CoOwnerAlertPoller {
    private const val TAG = "CoOwnerAlertPoller"
    private const val UNIQUE_WORK_NAME = "qahwa_co_owner_alert_sync"

    fun schedulePeriodicSync(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<CoOwnerAlertSyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    fun cancelPeriodicSync(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
    }

    /**
     * Fetches new alerts from `/cafes/{cafeId}/activity_alerts` created after this device's
     * last-seen watermark and dispatches notifications for alerts created by other members.
     * Returns the number of notifications posted.
     */
    suspend fun pollNow(context: Context): Int {
        val appContext = context.applicationContext
        val cafeId = CafeWorkspaceRepository.getSavedCafeId(appContext) ?: return 0
        val currentUid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()
            ?: return 0

        val lastSeenMs = CoOwnerAlertNotifier.getOrInitLastSeen(appContext, cafeId)
        val snapshot = FirebaseFirestore.getInstance()
            .collection("cafes").document(cafeId)
            .collection("activity_alerts")
            .whereGreaterThan("createdAt", lastSeenMs)
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .limit(20)
            .get(Source.SERVER)
            .await()

        var delivered = 0
        for (doc in snapshot.documents) {
            val typeStr = doc.getString("type") ?: continue
            val type = runCatching { CoOwnerAlertType.valueOf(typeStr) }.getOrNull() ?: continue
            val alert = CoOwnerAlert(
                id = doc.id,
                type = type,
                title = doc.getString("title").orEmpty(),
                amountCentimes = doc.getLong("amountCentimes"),
                quantity = doc.getDouble("quantity"),
                unit = doc.getString("unit"),
                actorUid = doc.getString("actorUid").orEmpty(),
                actorName = doc.getString("actorName").orEmpty(),
                createdAt = doc.getLong("createdAt") ?: 0L,
            )
            if (CoOwnerAlertNotifier.notifyIfRelevant(appContext, cafeId, currentUid, alert)) {
                delivered++
            } else if (alert.createdAt > lastSeenMs) {
                // Advance watermark even for own alerts so we don't re-fetch them on future polls.
                CoOwnerAlertNotifier.updateLastSeen(appContext, cafeId, alert.createdAt)
            }
        }
        Log.d(TAG, "Polled co-owner alerts for cafe=$cafeId: fetched=${snapshot.size()}, delivered=$delivered")
        return delivered
    }
}

class CoOwnerAlertSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return runCatching {
            CoOwnerAlertPoller.pollNow(applicationContext)
            Result.success()
        }.getOrElse { err ->
            Log.w("CoOwnerAlertSyncWorker", "Background alert sync failed, will retry", err)
            Result.retry()
        }
    }
}
