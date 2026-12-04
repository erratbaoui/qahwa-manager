package com.example.qahwamanager.data.repository

import com.example.qahwamanager.data.cloud.NoOpSyncPublisher
import com.example.qahwamanager.data.cloud.SyncPublisher
import com.example.qahwamanager.data.db.ShiftScheduleDao
import com.example.qahwamanager.data.model.ShiftScheduleEntry
import com.example.qahwamanager.data.model.ShiftScheduleWithStaff
import com.example.qahwamanager.data.time.Clock
import com.example.qahwamanager.notifications.NoOpShiftEndReminderTrigger
import com.example.qahwamanager.notifications.ShiftEndReminderTrigger
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

@Singleton
class ShiftScheduleRepository
@Inject
constructor(
        private val scheduleDao: ShiftScheduleDao,
        private val clock: Clock,
        private val syncPublisher: SyncPublisher = NoOpSyncPublisher,
        private val reminderTrigger: ShiftEndReminderTrigger = NoOpShiftEndReminderTrigger,
) {
    fun observeForDate(dateKey: String): Flow<List<ShiftScheduleWithStaff>> =
            scheduleDao.observeForDate(dateKey)

    fun observeAll(): Flow<List<ShiftScheduleWithStaff>> = scheduleDao.observeAll()

    suspend fun addSchedule(
            staffId: Long,
            dateKey: String,
            isFixedDaily: Boolean,
            startTime: String,
            endTime: String,
            note: String = "",
    ): Long =
            addScheduleInternal(
                    staffId = staffId,
                    dateKey = dateKey,
                    isFixedDaily = isFixedDaily,
                    startTime = startTime,
                    endTime = endTime,
                    note = note,
                    refreshReminders = true,
            )

    private suspend fun addScheduleInternal(
            staffId: Long,
            dateKey: String,
            isFixedDaily: Boolean,
            startTime: String,
            endTime: String,
            note: String = "",
            refreshReminders: Boolean,
    ): Long {
        val cleanStart = normalizeTime(startTime)
        val cleanEnd = normalizeTime(endTime)
        require(cleanStart.isNotEmpty() && cleanEnd.isNotEmpty()) { "Invalid shift time range" }
        val effectiveDateKey = if (isFixedDaily) "" else dateKey.trim()
        require(isFixedDaily || effectiveDateKey.matches(Regex("^\\d{4}-\\d{2}-\\d{2}$"))) {
            "Date key must be YYYY-MM-DD"
        }

        val now = clock.nowMillis()
        val entry =
                ShiftScheduleEntry(
                        staffId = staffId,
                        dateKey = effectiveDateKey,
                        isFixedDaily = isFixedDaily,
                        startTime = cleanStart,
                        endTime = cleanEnd,
                        note = note.trim(),
                        updatedAt = now,
                )
        val id = scheduleDao.insert(entry)
        syncPublisher.pushShiftSchedule(id)
        if (refreshReminders) reminderTrigger.refresh()
        return id
    }

    /**
     * Updates an existing shift schedule entry (e.g., for an unexpected emergency swap or time
     * change).
     */
    suspend fun updateSchedule(
            id: Long,
            staffId: Long,
            dateKey: String,
            isFixedDaily: Boolean,
            startTime: String,
            endTime: String,
            note: String = "",
    ): Boolean {
        val existing = scheduleDao.getById(id) ?: return false
        val cleanStart = normalizeTime(startTime)
        val cleanEnd = normalizeTime(endTime)
        require(cleanStart.isNotEmpty() && cleanEnd.isNotEmpty()) { "Invalid shift time range" }
        val effectiveDateKey = if (isFixedDaily) "" else dateKey.trim()
        require(isFixedDaily || effectiveDateKey.matches(Regex("^\\d{4}-\\d{2}-\\d{2}$"))) {
            "Date key must be YYYY-MM-DD"
        }

        val updated =
                existing.copy(
                        staffId = staffId,
                        dateKey = effectiveDateKey,
                        isFixedDaily = isFixedDaily,
                        startTime = cleanStart,
                        endTime = cleanEnd,
                        note = note.trim(),
                        updatedAt = clock.nowMillis(),
                        isDeleted = false,
                )
        scheduleDao.update(updated)
        syncPublisher.pushShiftSchedule(id)
        reminderTrigger.refresh()
        return true
    }

    /**
     * Automatically populates [daysCount] consecutive days starting from [startDateUtcMillis] with
     * an alternating morning/afternoon rotation:
     * - Day 0: [morningStaffId] works morning, [afternoonStaffId] works afternoon
     * - Day 1: [afternoonStaffId] works morning, [morningStaffId] works afternoon
     * - Day 2: [morningStaffId] works morning, [afternoonStaffId] works afternoon, etc.
     *
     * Replaces any existing rotating (non-fixed) entries for those two staff members on those dates
     * so re-running auto-fill never creates duplicates.
     */
    suspend fun generateAlternatingRotation(
            startDateUtcMillis: Long,
            daysCount: Int,
            morningStaffId: Long,
            afternoonStaffId: Long,
            morningStart: String = "07:00",
            morningEnd: String = "14:00",
            afternoonStart: String = "14:00",
            afternoonEnd: String = "22:00",
    ): Int {
        val safeDays = daysCount.coerceIn(1, 60)
        val cleanMorningStart = normalizeTime(morningStart)
        val cleanMorningEnd = normalizeTime(morningEnd)
        val cleanAfternoonStart = normalizeTime(afternoonStart)
        val cleanAfternoonEnd = normalizeTime(afternoonEnd)
        require(
                cleanMorningStart.isNotEmpty() &&
                        cleanMorningEnd.isNotEmpty() &&
                        cleanAfternoonStart.isNotEmpty() &&
                        cleanAfternoonEnd.isNotEmpty()
        ) { "Invalid rotation shift hours" }

        val cal =
                Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                    timeInMillis = startDateUtcMillis
                }
        val targetDateKeys =
                (0 until safeDays).map { offset ->
                    val dayCal =
                            (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, offset) }
                    dateKeyForUtcPickerMillis(dayCal.timeInMillis)
                }
        val targetDateSet = targetDateKeys.toHashSet()
        val rotatingStaffIds = setOf(morningStaffId, afternoonStaffId)

        // Remove previous rotating assignments for these two waiters on the target dates to stay
        // idempotent
        val now = clock.nowMillis()
        scheduleDao
                .getAllSnapshot()
                .filter {
                    !it.isDeleted &&
                            !it.isFixedDaily &&
                            it.dateKey in targetDateSet &&
                            it.staffId in rotatingStaffIds
                }
                .forEach { old ->
                    scheduleDao.update(old.copy(isDeleted = true, updatedAt = now))
                    syncPublisher.pushShiftSchedule(old.id)
                }

        var createdCount = 0
        targetDateKeys.forEachIndexed { dayIndex, dateKey ->
            val morningPerson = if (dayIndex % 2 == 0) morningStaffId else afternoonStaffId
            val afternoonPerson = if (dayIndex % 2 == 0) afternoonStaffId else morningStaffId

            addScheduleInternal(
                    staffId = morningPerson,
                    dateKey = dateKey,
                    isFixedDaily = false,
                    startTime = cleanMorningStart,
                    endTime = cleanMorningEnd,
                    refreshReminders = false,
            )
            createdCount++
            if (afternoonPerson != morningPerson) {
                addScheduleInternal(
                        staffId = afternoonPerson,
                        dateKey = dateKey,
                        isFixedDaily = false,
                        startTime = cleanAfternoonStart,
                        endTime = cleanAfternoonEnd,
                        refreshReminders = false,
                )
                createdCount++
            }
        }
        reminderTrigger.refresh()
        return createdCount
    }

    suspend fun deleteSchedule(id: Long) {
        val existing = scheduleDao.getById(id) ?: return
        val tombstoned = existing.copy(isDeleted = true, updatedAt = clock.nowMillis())
        scheduleDao.update(tombstoned)
        syncPublisher.pushShiftSchedule(id)
        reminderTrigger.refresh()
    }

    companion object {
        fun dateKeyForLocalMillis(
                millis: Long,
                timeZone: TimeZone = TimeZone.getDefault()
        ): String {
            val cal = Calendar.getInstance(timeZone).apply { timeInMillis = millis }
            return String.format(
                    Locale.US,
                    "%04d-%02d-%02d",
                    cal.get(Calendar.YEAR),
                    cal.get(Calendar.MONTH) + 1,
                    cal.get(Calendar.DAY_OF_MONTH),
            )
        }

        fun dateKeyForUtcPickerMillis(utcMillis: Long): String =
                dateKeyForLocalMillis(utcMillis, TimeZone.getTimeZone("UTC"))

        /** Normalizes inputs like "7:00" or "07:00" to "07:00". Returns empty string if invalid. */
        fun normalizeTime(raw: String): String {
            val match = Regex("^(\\d{1,2}):(\\d{2})$").matchEntire(raw.trim()) ?: return ""
            val hour = match.groupValues[1].toIntOrNull() ?: return ""
            val minute = match.groupValues[2].toIntOrNull() ?: return ""
            if (hour !in 0..23 || minute !in 0..59) return ""
            return String.format(Locale.US, "%02d:%02d", hour, minute)
        }
    }
}
