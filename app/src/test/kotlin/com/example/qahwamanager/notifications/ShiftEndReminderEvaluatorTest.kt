package com.example.qahwamanager.notifications

import com.example.qahwamanager.data.model.Shift
import com.example.qahwamanager.data.model.ShiftScheduleEntry
import com.example.qahwamanager.data.model.ShiftStatus
import com.example.qahwamanager.data.model.Staff
import com.example.qahwamanager.data.model.StaffRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class ShiftEndReminderEvaluatorTest {

    private val utc = TimeZone.getTimeZone("UTC")

    private val samira = Staff(id = 1L, name = "Samira", role = StaffRole.WAITER, createdAt = 1L)
    private val sellam = Staff(id = 2L, name = "Sellam", role = StaffRole.WAITER, createdAt = 1L)
    private val security = Staff(id = 3L, name = "Karim", role = StaffRole.SECURITY, createdAt = 1L)
    private val cleaning = Staff(id = 4L, name = "Fatima", role = StaffRole.CLEANING, createdAt = 1L)
    private val allStaff = listOf(samira, sellam, security, cleaning)

    private fun utcTime(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long {
        return Calendar.getInstance(utc).apply {
            set(year, month - 1, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun firesWhenWaiterShiftEnds_repeatsHourly_andIgnoresSecurityAndCleaning() {
        val dateKey = "2026-12-04"
        val schedules = listOf(
            ShiftScheduleEntry(id = 10L, staffId = samira.id, dateKey = dateKey, startTime = "07:00", endTime = "14:00"),
            ShiftScheduleEntry(id = 11L, staffId = sellam.id, dateKey = dateKey, startTime = "14:00", endTime = "22:00"),
            ShiftScheduleEntry(id = 12L, staffId = security.id, dateKey = "", isFixedDaily = true, startTime = "22:00", endTime = "07:00"),
            ShiftScheduleEntry(id = 13L, staffId = cleaning.id, dateKey = "", isFixedDaily = true, startTime = "14:00", endTime = "22:00"),
        )

        // At 13:00 (before Samira ends): nothing due yet, next wakeup is 14:00
        val beforeEnd = ShiftEndReminderEvaluator.evaluate(
            nowMs = utcTime(2026, 12, 4, 13, 0),
            schedules = schedules,
            shifts = emptyList(),
            staffList = allStaff,
            lastNotifiedByKey = emptyMap(),
            dismissedKeys = emptySet(),
            timeZone = utc,
        )
        assertTrue(beforeEnd.dueReminders.isEmpty())
        assertEquals(utcTime(2026, 12, 4, 14, 0), beforeEnd.nextCheckAtMillis)

        // At 14:00 (Samira's shift ends): Samira is due, next wakeup is 15:00 (+1h)
        val at1400 = ShiftEndReminderEvaluator.evaluate(
            nowMs = utcTime(2026, 12, 4, 14, 0),
            schedules = schedules,
            shifts = emptyList(),
            staffList = allStaff,
            lastNotifiedByKey = emptyMap(),
            dismissedKeys = emptySet(),
            timeZone = utc,
        )
        assertEquals(1, at1400.dueReminders.size)
        assertEquals("Samira", at1400.dueReminders.single().staffName)
        assertEquals(0, at1400.dueReminders.single().hoursSinceEnd)
        assertEquals(utcTime(2026, 12, 4, 15, 0), at1400.nextCheckAtMillis)

        // At 14:30 (only 30 min since last notification): NOT due yet, next wakeup still 15:00
        val key = at1400.dueReminders.single().key
        val at1430 = ShiftEndReminderEvaluator.evaluate(
            nowMs = utcTime(2026, 12, 4, 14, 30),
            schedules = schedules,
            shifts = emptyList(),
            staffList = allStaff,
            lastNotifiedByKey = mapOf(key to utcTime(2026, 12, 4, 14, 0)),
            dismissedKeys = emptySet(),
            timeZone = utc,
        )
        assertTrue(at1430.dueReminders.isEmpty())
        assertEquals(utcTime(2026, 12, 4, 15, 0), at1430.nextCheckAtMillis)

        // At 15:00 (1 hour later): Samira is due again with hoursSinceEnd = 1
        val at1500 = ShiftEndReminderEvaluator.evaluate(
            nowMs = utcTime(2026, 12, 4, 15, 0),
            schedules = schedules,
            shifts = emptyList(),
            staffList = allStaff,
            lastNotifiedByKey = mapOf(key to utcTime(2026, 12, 4, 14, 0)),
            dismissedKeys = emptySet(),
            timeZone = utc,
        )
        assertEquals(1, at1500.dueReminders.size)
        assertEquals(1, at1500.dueReminders.single().hoursSinceEnd)
        assertEquals(utcTime(2026, 12, 4, 16, 0), at1500.nextCheckAtMillis)
    }

    @Test
    fun stopsRemindingOnceShiftEarningsAreRecordedOrDismissed() {
        val dateKey = "2026-12-04"
        val schedules = listOf(
            ShiftScheduleEntry(id = 10L, staffId = samira.id, dateKey = dateKey, startTime = "07:00", endTime = "14:00"),
            ShiftScheduleEntry(id = 11L, staffId = sellam.id, dateKey = dateKey, startTime = "14:00", endTime = "22:00"),
        )

        // Owner records Samira's morning shift (09:00-14:00 settled)
        val recordedMorning = Shift(
            id = 50L,
            staffId = samira.id,
            status = ShiftStatus.SETTLED,
            startedAt = utcTime(2026, 12, 4, 9, 0),
            endedAt = utcTime(2026, 12, 4, 14, 0),
            settledAt = utcTime(2026, 12, 4, 15, 10),
            expectedCentimes = 120_000L,
            countedCentimes = 120_000L,
            isManualEntry = true,
        )

        // At 22:00, Samira is cleared (recorded), Sellam is due
        val at2200 = ShiftEndReminderEvaluator.evaluate(
            nowMs = utcTime(2026, 12, 4, 22, 0),
            schedules = schedules,
            shifts = listOf(recordedMorning),
            staffList = allStaff,
            lastNotifiedByKey = emptyMap(),
            dismissedKeys = emptySet(),
            timeZone = utc,
        )
        assertEquals(1, at2200.dueReminders.size)
        assertEquals("Sellam", at2200.dueReminders.single().staffName)

        // Dismissing Sellam's reminder via "Mark Done" silences it
        val sellamKey = at2200.dueReminders.single().key
        val afterDismiss = ShiftEndReminderEvaluator.evaluate(
            nowMs = utcTime(2026, 12, 4, 23, 0),
            schedules = schedules,
            shifts = listOf(recordedMorning),
            staffList = allStaff,
            lastNotifiedByKey = emptyMap(),
            dismissedKeys = setOf(sellamKey),
            timeZone = utc,
        )
        assertTrue(afterDismiss.dueReminders.isEmpty())
        assertTrue(afterDismiss.activePendingKeys.isEmpty())
    }

    @Test
    fun deduplicatesLiveEndedShiftAgainstScheduledShift() {
        val dateKey = "2026-12-04"
        val schedules = listOf(
            ShiftScheduleEntry(id = 10L, staffId = samira.id, dateKey = dateKey, startTime = "07:00", endTime = "14:00"),
        )
        val liveEnded = Shift(
            id = 99L,
            staffId = samira.id,
            status = ShiftStatus.ENDED,
            startedAt = utcTime(2026, 12, 4, 7, 5),
            endedAt = utcTime(2026, 12, 4, 14, 2),
        )

        val result = ShiftEndReminderEvaluator.evaluate(
            nowMs = utcTime(2026, 12, 4, 15, 5),
            schedules = schedules,
            shifts = listOf(liveEnded),
            staffList = allStaff,
            lastNotifiedByKey = emptyMap(),
            dismissedKeys = emptySet(),
            timeZone = utc,
        )
        assertEquals(1, result.dueReminders.size)
        assertEquals("live_99", result.dueReminders.single().key)
        assertEquals(1, result.dueReminders.single().hoursSinceEnd)
        assertNotNull(result.nextCheckAtMillis)
    }
}
