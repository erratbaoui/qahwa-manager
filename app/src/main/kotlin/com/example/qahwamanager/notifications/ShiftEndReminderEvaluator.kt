package com.example.qahwamanager.notifications

import com.example.qahwamanager.data.model.Shift
import com.example.qahwamanager.data.model.ShiftScheduleEntry
import com.example.qahwamanager.data.model.ShiftStatus
import com.example.qahwamanager.data.model.Staff
import com.example.qahwamanager.data.model.StaffRole
import com.example.qahwamanager.data.repository.ShiftScheduleRepository
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class PendingShiftReminder(
    val key: String,
    val staffId: Long,
    val staffName: String,
    val startTimeLabel: String,
    val endTimeLabel: String,
    val shiftStartMillis: Long,
    val shiftEndMillis: Long,
    val hoursSinceEnd: Int,
)

data class ReminderEvaluationResult(
    val dueReminders: List<PendingShiftReminder>,
    val activePendingKeys: Set<String>,
    val nextCheckAtMillis: Long?,
)

/**
 * Pure, testable decision engine that inspects scheduled shifts and live shifts to determine:
 * 1. Which ended shifts still need their earnings & spendings recorded and are due for an hourly reminder.
 * 2. Which reminder keys remain active (so settled/recorded shifts have their notifications auto-cancelled).
 * 3. The exact next timestamp to wake up via AlarmManager (either +1h for an active pending shift,
 *    or the end time of the next upcoming scheduled shift).
 */
object ShiftEndReminderEvaluator {
    const val ONE_HOUR_MS = 60 * 60 * 1000L
    const val MAX_REMINDER_WINDOW_MS = 12 * ONE_HOUR_MS
    const val EARLY_ALARM_TOLERANCE_MS = 2 * 60 * 1000L
    const val SHIFT_END_TOLERANCE_MS = 60 * 1000L

    private val EARNINGS_ROLES = setOf(StaffRole.WAITER, StaffRole.BARMAN, StaffRole.OWNER)

    fun evaluate(
        nowMs: Long,
        schedules: List<ShiftScheduleEntry>,
        shifts: List<Shift>,
        staffList: List<Staff>,
        lastNotifiedByKey: Map<String, Long>,
        dismissedKeys: Set<String>,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): ReminderEvaluationResult {
        val staffById = staffList.associateBy { it.id }
        val activeShifts = shifts.filter { !it.isDeleted }
        val settledShifts = activeShifts.filter { it.status == ShiftStatus.SETTLED }
        val liveEndedShifts = activeShifts.filter { it.status == ShiftStatus.ENDED && it.endedAt != null }

        val activePending = mutableListOf<PendingShiftReminder>()
        val dueReminders = mutableListOf<PendingShiftReminder>()
        var nextCheckAt: Long? = null

        fun considerNextCheck(candidateMs: Long) {
            if (candidateMs <= nowMs) return
            nextCheckAt = if (nextCheckAt == null) candidateMs else minOf(nextCheckAt!!, candidateMs)
        }

        // 1. Live shifts that were explicitly ended in the app and are awaiting settlement
        val liveEndedWindows = mutableListOf<Triple<Long, Long, Long>>() // staffId, start, end
        for (shift in liveEndedShifts) {
            val endMs = shift.endedAt ?: continue
            val elapsed = nowMs - endMs
            if (elapsed < -SHIFT_END_TOLERANCE_MS || elapsed >= MAX_REMINDER_WINDOW_MS) continue

            val key = "live_${shift.id}"
            liveEndedWindows += Triple(shift.staffId, shift.startedAt, endMs)
            if (key in dismissedKeys) continue

            val staffName = staffById[shift.staffId]?.name.orEmpty().ifBlank { "#${shift.staffId}" }
            val reminder = PendingShiftReminder(
                key = key,
                staffId = shift.staffId,
                staffName = staffName,
                startTimeLabel = formatClockTime(shift.startedAt, timeZone),
                endTimeLabel = formatClockTime(endMs, timeZone),
                shiftStartMillis = shift.startedAt,
                shiftEndMillis = endMs,
                hoursSinceEnd = (elapsed.coerceAtLeast(0L) / ONE_HOUR_MS).toInt(),
            )
            activePending += reminder
            val lastNotified = lastNotifiedByKey[key] ?: 0L
            val isDue = lastNotified <= 0L || (nowMs - lastNotified) >= (ONE_HOUR_MS - EARLY_ALARM_TOLERANCE_MS)
            if (isDue) {
                dueReminders += reminder
                val nextHour = nowMs + ONE_HOUR_MS
                if (nextHour < endMs + MAX_REMINDER_WINDOW_MS) {
                    considerNextCheck(nextHour)
                }
            } else {
                val nextHour = lastNotified + ONE_HOUR_MS
                if (nextHour < endMs + MAX_REMINDER_WINDOW_MS) {
                    considerNextCheck(nextHour)
                }
            }
        }

        // 2. Scheduled shifts across yesterday, today, and tomorrow (handles overnight shifts & next wakeup)
        val dayKeys = listOf(-1, 0, 1).map { offset ->
            val cal = Calendar.getInstance(timeZone).apply {
                timeInMillis = nowMs
                add(Calendar.DAY_OF_YEAR, offset)
            }
            ShiftScheduleRepository.dateKeyForLocalMillis(cal.timeInMillis, timeZone)
        }

        val eligibleSchedules = schedules.filter { entry ->
            if (entry.isDeleted) return@filter false
            val staff = staffById[entry.staffId] ?: return@filter false
            staff.isActive && staff.role in EARNINGS_ROLES
        }

        for (dayKey in dayKeys) {
            val matchingForDay = eligibleSchedules.filter { entry ->
                entry.isFixedDaily || entry.dateKey == dayKey
            }
            for (entry in matchingForDay) {
                val bounds = computeShiftBounds(dayKey, entry.startTime, entry.endTime, timeZone) ?: continue
                val (startMs, endMs) = bounds

                // Future shift end -> remember it as a candidate for the next AlarmManager wakeup
                if (endMs > nowMs + SHIFT_END_TOLERANCE_MS) {
                    considerNextCheck(endMs)
                    continue
                }

                // Too old -> past the 12-hour post-shift reminder window
                val elapsed = nowMs - endMs
                if (elapsed >= MAX_REMINDER_WINDOW_MS) continue

                val key = "sched_${entry.id}_$dayKey"
                if (key in dismissedKeys) continue

                // Skip if a live ENDED shift already covers this staff + shift window (prevents duplicate alerts)
                val coveredByLiveEnded = liveEndedWindows.any { (staffId, liveStart, liveEnd) ->
                    staffId == entry.staffId && rangesOverlap(liveStart, liveEnd, startMs, endMs)
                }
                if (coveredByLiveEnded) continue

                // Auto-clear: skip if a SETTLED shift was already recorded for this staff + shift window
                val alreadyRecorded = settledShifts.any { settled ->
                    if (settled.staffId != entry.staffId) return@any false
                    val recordedEnd = settled.endedAt ?: settled.settledAt ?: settled.startedAt
                    rangesOverlap(settled.startedAt, recordedEnd, startMs, endMs)
                }
                if (alreadyRecorded) continue

                val staffName = staffById[entry.staffId]?.name.orEmpty().ifBlank { "#${entry.staffId}" }
                val reminder = PendingShiftReminder(
                    key = key,
                    staffId = entry.staffId,
                    staffName = staffName,
                    startTimeLabel = entry.startTime,
                    endTimeLabel = entry.endTime,
                    shiftStartMillis = startMs,
                    shiftEndMillis = endMs,
                    hoursSinceEnd = (elapsed.coerceAtLeast(0L) / ONE_HOUR_MS).toInt(),
                )
                activePending += reminder

                val lastNotified = lastNotifiedByKey[key] ?: 0L
                val isDue = lastNotified <= 0L || (nowMs - lastNotified) >= (ONE_HOUR_MS - EARLY_ALARM_TOLERANCE_MS)
                if (isDue) {
                    dueReminders += reminder
                    val nextHour = nowMs + ONE_HOUR_MS
                    if (nextHour < endMs + MAX_REMINDER_WINDOW_MS) {
                        considerNextCheck(nextHour)
                    }
                } else {
                    val nextHour = lastNotified + ONE_HOUR_MS
                    if (nextHour < endMs + MAX_REMINDER_WINDOW_MS) {
                        considerNextCheck(nextHour)
                    }
                }
            }
        }

        return ReminderEvaluationResult(
            dueReminders = dueReminders.sortedBy { it.shiftEndMillis },
            activePendingKeys = activePending.map { it.key }.toSet(),
            nextCheckAtMillis = nextCheckAt,
        )
    }

    internal fun computeShiftBounds(
        dateKey: String,
        startTime: String,
        endTime: String,
        timeZone: TimeZone,
    ): Pair<Long, Long>? {
        val dateMatch = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$").matchEntire(dateKey) ?: return null
        val startParts = parseTime(startTime) ?: return null
        val endParts = parseTime(endTime) ?: return null

        val year = dateMatch.groupValues[1].toInt()
        val month = dateMatch.groupValues[2].toInt() - 1
        val day = dateMatch.groupValues[3].toInt()

        val startCal = Calendar.getInstance(timeZone).apply {
            set(year, month, day, startParts.first, startParts.second, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val endCal = Calendar.getInstance(timeZone).apply {
            set(year, month, day, endParts.first, endParts.second, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= startCal.timeInMillis) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return startCal.timeInMillis to endCal.timeInMillis
    }

    private fun parseTime(raw: String): Pair<Int, Int>? {
        val match = Regex("^(\\d{1,2}):(\\d{2})$").matchEntire(raw.trim()) ?: return null
        val h = match.groupValues[1].toIntOrNull() ?: return null
        val m = match.groupValues[2].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h to m
    }

    private fun rangesOverlap(startA: Long, endA: Long, startB: Long, endB: Long): Boolean {
        val safeEndA = maxOf(endA, startA + 1L)
        val safeEndB = maxOf(endB, startB + 1L)
        return startA < safeEndB && safeEndA > startB
    }

    private fun formatClockTime(millis: Long, timeZone: TimeZone): String {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = millis }
        return String.format(
            Locale.US,
            "%02d:%02d",
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE),
        )
    }
}
