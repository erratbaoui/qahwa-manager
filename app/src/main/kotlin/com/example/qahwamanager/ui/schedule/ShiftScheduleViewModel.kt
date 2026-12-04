package com.example.qahwamanager.ui.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.qahwamanager.data.model.ShiftScheduleWithStaff
import com.example.qahwamanager.data.model.Staff
import com.example.qahwamanager.data.repository.ShiftScheduleRepository
import com.example.qahwamanager.data.repository.StaffRepository
import com.example.qahwamanager.data.time.Clock
import com.example.qahwamanager.security.OwnerSession
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.TimeZone
import javax.inject.Inject

data class WeekDaySchedule(
    val dateUtcMillis: Long,
    val dateKey: String,
    val isToday: Boolean,
    val rotatingShifts: List<ShiftScheduleWithStaff>,
)

data class ShiftScheduleUiState(
    val selectedDateUtcMillis: Long = 0L,
    val selectedDateKey: String = "",
    val dayShifts: List<ShiftScheduleWithStaff> = emptyList(),
    val fixedDailyShifts: List<ShiftScheduleWithStaff> = emptyList(),
    val weekDays: List<WeekDaySchedule> = emptyList(),
    val allActiveStaff: List<Staff> = emptyList(),
)

@HiltViewModel
class ShiftScheduleViewModel @Inject constructor(
    private val scheduleRepository: ShiftScheduleRepository,
    staffRepository: StaffRepository,
    private val ownerSession: OwnerSession,
    private val clock: Clock,
) : ViewModel() {

    private val _selectedDateUtcMillis = MutableStateFlow(todayUtcMidnight(clock.nowMillis()))
    val selectedDateUtcMillis: StateFlow<Long> = _selectedDateUtcMillis.asStateFlow()

    val isOwnerMode: StateFlow<Boolean> = ownerSession.isOwnerMode

    val uiState: StateFlow<ShiftScheduleUiState> = combine(
        _selectedDateUtcMillis,
        scheduleRepository.observeAll(),
        staffRepository.observeActive(),
    ) { utcMillis, allEntries, staff ->
        val todayKey = ShiftScheduleRepository.dateKeyForLocalMillis(clock.nowMillis())
        val selectedKey = ShiftScheduleRepository.dateKeyForUtcPickerMillis(utcMillis)
        val fixedDaily = allEntries
            .filter { it.schedule.isFixedDaily }
            .sortedWith(compareBy<ShiftScheduleWithStaff> { it.schedule.startTime }.thenBy { it.schedule.id })
        val rotatingByDate = allEntries
            .filter { !it.schedule.isFixedDaily }
            .groupBy { it.schedule.dateKey }
            .mapValues { (_, list) ->
                list.sortedWith(compareBy<ShiftScheduleWithStaff> { it.schedule.startTime }.thenBy { it.schedule.id })
            }

        val weekStartCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = utcMillis
            firstDayOfWeek = Calendar.MONDAY
            set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
            if (timeInMillis > utcMillis) add(Calendar.WEEK_OF_YEAR, -1)
        }
        val weekDays = (0..6).map { offset ->
            val dayUtc = (weekStartCal.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, offset)
            }.timeInMillis
            val key = ShiftScheduleRepository.dateKeyForUtcPickerMillis(dayUtc)
            WeekDaySchedule(
                dateUtcMillis = dayUtc,
                dateKey = key,
                isToday = key == todayKey,
                rotatingShifts = rotatingByDate[key].orEmpty(),
            )
        }

        ShiftScheduleUiState(
            selectedDateUtcMillis = utcMillis,
            selectedDateKey = selectedKey,
            dayShifts = rotatingByDate[selectedKey].orEmpty(),
            fixedDailyShifts = fixedDaily,
            weekDays = weekDays,
            allActiveStaff = staff,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ShiftScheduleUiState(
            selectedDateUtcMillis = todayUtcMidnight(clock.nowMillis()),
            selectedDateKey = ShiftScheduleRepository.dateKeyForLocalMillis(clock.nowMillis()),
        ),
    )

    fun selectDateUtcMillis(utcMillis: Long) {
        _selectedDateUtcMillis.value = utcMillis
    }

    fun selectToday() {
        _selectedDateUtcMillis.value = todayUtcMidnight(clock.nowMillis())
    }

    fun shiftDays(deltaDays: Int) {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = _selectedDateUtcMillis.value
            add(Calendar.DAY_OF_YEAR, deltaDays)
        }
        _selectedDateUtcMillis.value = cal.timeInMillis
    }

    fun saveAssignment(
        editingScheduleId: Long?,
        targetDateKey: String,
        staffId: Long,
        isFixedDaily: Boolean,
        startTime: String,
        endTime: String,
        note: String,
        onDone: () -> Unit,
    ) {
        if (!ownerSession.isOwnerMode.value) return
        viewModelScope.launch {
            runCatching {
                if (editingScheduleId != null) {
                    scheduleRepository.updateSchedule(
                        id = editingScheduleId,
                        staffId = staffId,
                        dateKey = targetDateKey,
                        isFixedDaily = isFixedDaily,
                        startTime = startTime,
                        endTime = endTime,
                        note = note,
                    )
                } else {
                    scheduleRepository.addSchedule(
                        staffId = staffId,
                        dateKey = targetDateKey,
                        isFixedDaily = isFixedDaily,
                        startTime = startTime,
                        endTime = endTime,
                        note = note,
                    )
                }
            }.onSuccess {
                onDone()
            }
        }
    }

    fun autoFillRotation(
        morningStaffId: Long,
        afternoonStaffId: Long,
        daysCount: Int,
        morningStart: String,
        morningEnd: String,
        afternoonStart: String,
        afternoonEnd: String,
        onDone: () -> Unit,
    ) {
        if (!ownerSession.isOwnerMode.value) return
        val startUtc = _selectedDateUtcMillis.value
        viewModelScope.launch {
            runCatching {
                scheduleRepository.generateAlternatingRotation(
                    startDateUtcMillis = startUtc,
                    daysCount = daysCount,
                    morningStaffId = morningStaffId,
                    afternoonStaffId = afternoonStaffId,
                    morningStart = morningStart,
                    morningEnd = morningEnd,
                    afternoonStart = afternoonStart,
                    afternoonEnd = afternoonEnd,
                )
            }.onSuccess {
                onDone()
            }
        }
    }

    fun deleteAssignment(scheduleId: Long) {
        if (!ownerSession.isOwnerMode.value) return
        viewModelScope.launch {
            scheduleRepository.deleteSchedule(scheduleId)
        }
    }

    companion object {
        fun todayUtcMidnight(nowMillis: Long): Long {
            val local = Calendar.getInstance().apply { timeInMillis = nowMillis }
            return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                clear()
                set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
            }.timeInMillis
        }
    }
}
