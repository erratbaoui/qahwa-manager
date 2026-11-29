package com.example.qahwamanager.notifications

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoOwnerAlertNotifierTest {

    @Test
    fun shouldNotify_suppressesSelfAndStaleAlerts_allowsFreshCoOwnerAlerts() {
        val alert = CoOwnerAlert(
            id = "alert-1",
            type = CoOwnerAlertType.EARNINGS,
            title = "Karim",
            amountCentimes = 45_000L,
            actorUid = "owner-uid-1",
            actorName = "Youssef",
            createdAt = 2_000L,
        )

        // Same user should never notify themselves
        assertFalse(CoOwnerAlertNotifier.shouldNotify(alert, currentUid = "owner-uid-1", lastSeenMs = 1_000L))
        // Stale or already seen alert should be suppressed
        assertFalse(CoOwnerAlertNotifier.shouldNotify(alert, currentUid = "co-owner-uid-2", lastSeenMs = 2_000L))
        assertFalse(CoOwnerAlertNotifier.shouldNotify(alert, currentUid = "co-owner-uid-2", lastSeenMs = 3_000L))
        // Signed-out user should be suppressed
        assertFalse(CoOwnerAlertNotifier.shouldNotify(alert, currentUid = null, lastSeenMs = 1_000L))
        // Fresh alert from another member should notify
        assertTrue(CoOwnerAlertNotifier.shouldNotify(alert, currentUid = "co-owner-uid-2", lastSeenMs = 1_000L))
    }
}
