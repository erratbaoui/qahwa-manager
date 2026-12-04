package com.example.qahwamanager.data.repository

import com.example.qahwamanager.data.model.Staff
import com.example.qahwamanager.data.model.StaffRole
import com.example.qahwamanager.data.time.Clock
import com.example.qahwamanager.testing.FakeShiftScheduleDao
import com.example.qahwamanager.testing.FakeStaffDao
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ShiftScheduleRepositoryTest {

    private val clock = object : Clock {
        override fun nowMillis(): Long = 1_796_380_000_000L
    }

    @Test
    fun observeForDate_combinesRotatingDayShiftsAndFixedDailyShifts() = runTest {
        val staffDao = FakeStaffDao()
        val samiraId = staffDao.insert(Staff(name = "Samira", role = StaffRole.WAITER, createdAt = 0L))
        val sellamId = staffDao.insert(Staff(name = "Sellam", role = StaffRole.WAITER, createdAt = 0L))
        val securityId = staffDao.insert(Staff(name = "Security", role = StaffRole.SECURITY, createdAt = 0L))
        val cleaningId = staffDao.insert(Staff(name = "Cleaning", role = StaffRole.CLEANING, createdAt = 0L))

        val dao = FakeShiftScheduleDao(staffDao)
        val repo = ShiftScheduleRepository(dao, clock)

        // Today rotating shifts: Samira 07:00-14:00, Sellam 14:00-22:00
        repo.addSchedule(samiraId, dateKey = "2026-12-04", isFixedDaily = false, startTime = "7:00", endTime = "14:00")
        repo.addSchedule(sellamId, dateKey = "2026-12-04", isFixedDaily = false, startTime = "14:00", endTime = "22:00")
        // Fixed daily shifts: Security 22:00-07:00, Cleaning 14:00-22:00
        repo.addSchedule(securityId, dateKey = "", isFixedDaily = true, startTime = "22:00", endTime = "07:00")
        repo.addSchedule(cleaningId, dateKey = "", isFixedDaily = true, startTime = "14:00", endTime = "22:00")

        val todayList = repo.observeForDate("2026-12-04").first()
        assertEquals(4, todayList.size)
        assertEquals("07:00", todayList[0].schedule.startTime)
        assertEquals("Samira", todayList[0].staffName)
        assertEquals("22:00", todayList[3].schedule.startTime)
        assertEquals("Security", todayList[3].staffName)

        // Next day should automatically include the 2 fixed daily staff even before rotating shifts are assigned
        val tomorrowList = repo.observeForDate("2026-12-05").first()
        assertEquals(2, tomorrowList.size)
        assertEquals(setOf("Security", "Cleaning"), tomorrowList.map { it.staffName }.toSet())
    }

    @Test
    fun generateAlternatingRotation_andEmergencyUpdate_workCleanly() = runTest {
        val staffDao = FakeStaffDao()
        val samiraId = staffDao.insert(Staff(name = "Samira", role = StaffRole.WAITER, createdAt = 0L))
        val sellamId = staffDao.insert(Staff(name = "Sellam", role = StaffRole.WAITER, createdAt = 0L))
        val backupId = staffDao.insert(Staff(name = "Karim", role = StaffRole.WAITER, createdAt = 0L))

        val dao = FakeShiftScheduleDao(staffDao)
        val repo = ShiftScheduleRepository(dao, clock)

        val startUtc = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(2026, java.util.Calendar.DECEMBER, 4)
        }.timeInMillis

        // Auto-fill 7 days alternating Samira & Sellam
        val created = repo.generateAlternatingRotation(
            startDateUtcMillis = startUtc,
            daysCount = 7,
            morningStaffId = samiraId,
            afternoonStaffId = sellamId,
        )
        assertEquals(14, created)

        // Day 1 (Dec 4): Samira Morning (07:00), Sellam Afternoon (14:00)
        val day1 = repo.observeForDate("2026-12-04").first()
        assertEquals(listOf("Samira", "Sellam"), day1.map { it.staffName })

        // Day 2 (Dec 5): Swapped -> Sellam Morning (07:00), Samira Afternoon (14:00)
        val day2 = repo.observeForDate("2026-12-05").first()
        assertEquals(listOf("Sellam", "Samira"), day2.map { it.staffName })

        // Day 3 (Dec 6): Back to Samira Morning, Sellam Afternoon
        val day3 = repo.observeForDate("2026-12-06").first()
        assertEquals(listOf("Samira", "Sellam"), day3.map { it.staffName })

        // Emergency swap on Day 2 morning: replace Sellam with Karim + note
        val day2Morning = day2.first()
        repo.updateSchedule(
            id = day2Morning.schedule.id,
            staffId = backupId,
            dateKey = day2Morning.schedule.dateKey,
            isFixedDaily = false,
            startTime = "07:00",
            endTime = "14:00",
            note = "Emergency cover",
        )
        val updatedDay2 = repo.observeForDate("2026-12-05").first()
        assertEquals(listOf("Karim", "Samira"), updatedDay2.map { it.staffName })
        assertEquals("Emergency cover", updatedDay2.first().schedule.note)
    }
}
