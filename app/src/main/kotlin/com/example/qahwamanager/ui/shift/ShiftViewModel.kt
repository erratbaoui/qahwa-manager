package com.example.qahwamanager.ui.shift

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.qahwamanager.data.db.EmptyShiftScheduleDao
import com.example.qahwamanager.data.db.EmptySpendingDao
import com.example.qahwamanager.data.db.ShiftAlreadyActiveException
import com.example.qahwamanager.data.model.Order
import com.example.qahwamanager.data.model.ShiftScheduleWithStaff
import com.example.qahwamanager.data.model.ShiftWithStaff
import com.example.qahwamanager.data.model.Spending
import com.example.qahwamanager.data.model.Staff
import com.example.qahwamanager.data.model.StaffRole
import com.example.qahwamanager.data.repository.OrderRepository
import com.example.qahwamanager.data.repository.ShiftRepository
import com.example.qahwamanager.data.repository.ShiftScheduleRepository
import com.example.qahwamanager.data.repository.SpendingRepository
import com.example.qahwamanager.data.repository.StaffRepository
import com.example.qahwamanager.data.time.Clock
import com.example.qahwamanager.data.time.SystemClock
import com.example.qahwamanager.notifications.ShiftEndReminderEvaluator
import com.example.qahwamanager.security.OwnerSession
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.TimeZone
import javax.inject.Inject

data class ScheduledShiftStatus(
    val primaryOnDuty: ShiftScheduleWithStaff? = null,
    val allOnDuty: List<ShiftScheduleWithStaff> = emptyList(),
    val nextUp: ShiftScheduleWithStaff? = null,
    val hasCalendarConfigured: Boolean = false,
)

/**
 * Resolves who is currently on duty (and who is next up today) directly from the Shift Calendar.
 * Checks both yesterday (for overnight shifts like 22:00–07:00) and today.
 */
internal fun resolveScheduledShiftStatus(
    nowMs: Long,
    schedules: List<ShiftScheduleWithStaff>,
    timeZone: TimeZone = TimeZone.getDefault(),
): ScheduledShiftStatus {
    if (schedules.isEmpty()) return ScheduledShiftStatus()

    val todayKey = ShiftScheduleRepository.dateKeyForLocalMillis(nowMs, timeZone)
    val yesterdayCal = Calendar.getInstance(timeZone).apply {
        timeInMillis = nowMs
        add(Calendar.DAY_OF_YEAR, -1)
    }
    val yesterdayKey = ShiftScheduleRepository.dateKeyForLocalMillis(yesterdayCal.timeInMillis, timeZone)

    val onDuty = mutableListOf<Pair<Long, ShiftScheduleWithStaff>>()
    val upcomingToday = mutableListOf<Pair<Long, ShiftScheduleWithStaff>>()
    val seenOnDutyIds = hashSetOf<Long>()

    for (dayKey in listOf(yesterdayKey, todayKey)) {
        for (item in schedules) {
            val entry = item.schedule
            if (!entry.isFixedDaily && entry.dateKey != dayKey) continue
            val bounds = ShiftEndReminderEvaluator.computeShiftBounds(
                dateKey = dayKey,
                startTime = entry.startTime,
                endTime = entry.endTime,
                timeZone = timeZone,
            ) ?: continue
            val (startMs, endMs) = bounds
            if (nowMs in startMs until endMs && seenOnDutyIds.add(entry.id)) {
                onDuty += startMs to item
            } else if (dayKey == todayKey && startMs > nowMs) {
                upcomingToday += startMs to item
            }
        }
    }

    val earningsRoles = setOf(StaffRole.WAITER, StaffRole.BARMAN, StaffRole.OWNER)
    val sortedOnDuty = onDuty
        .sortedWith(
            compareBy<Pair<Long, ShiftScheduleWithStaff>>(
                { if (it.second.staffRole in earningsRoles) 0 else 1 },
                { if (it.second.schedule.isFixedDaily) 1 else 0 },
                { it.first },
            ),
        )
        .map { it.second }

    val primaryOnDuty = sortedOnDuty.firstOrNull { it.staffRole in earningsRoles }
    val sortedUpcoming = upcomingToday.sortedBy { it.first }.map { it.second }
    val nextUp = sortedUpcoming.firstOrNull { it.staffRole in earningsRoles } ?: sortedUpcoming.firstOrNull()

    return ScheduledShiftStatus(
        primaryOnDuty = primaryOnDuty,
        allOnDuty = sortedOnDuty,
        nextUp = nextUp,
        hasCalendarConfigured = true,
    )
}

/** The waiter's side of shifts: auto-detect on-duty staff from calendar, start, take over, record spendings, end. */
@HiltViewModel
class ShiftViewModel @Inject constructor(
    private val shiftRepository: ShiftRepository,
    staffRepository: StaffRepository,
    private val orderRepository: OrderRepository,
    ownerSession: OwnerSession,
    private val spendingRepository: SpendingRepository = SpendingRepository(EmptySpendingDao, SystemClock),
    shiftScheduleRepository: ShiftScheduleRepository = ShiftScheduleRepository(EmptyShiftScheduleDao, SystemClock),
    private val clock: Clock = SystemClock,
) : ViewModel() {

    private val currentTimeMs = MutableStateFlow(clock.nowMillis())

    val activeShift: StateFlow<ShiftWithStaff?> = shiftRepository.observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val activeStaff: StateFlow<List<Staff>> = staffRepository.observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Who is currently on duty according to the Shift Calendar, refreshed periodically while visible. */
    val scheduledStatus: StateFlow<ScheduledShiftStatus> = combine(
        currentTimeMs,
        shiftScheduleRepository.observeAll(),
    ) { nowMs, schedules ->
        resolveScheduledShiftStatus(nowMs, schedules)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScheduledShiftStatus())

    fun refreshCurrentTime() {
        currentTimeMs.value = clock.nowMillis()
    }

    val openOrders: StateFlow<List<Order>> = orderRepository.getOpenOrders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Cash collected in the running shift; 0 when none is running. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val collectedCentimes: StateFlow<Long> = shiftRepository.observeActive()
        .flatMapLatest { shift -> if (shift == null) flowOf(0L) else shiftRepository.observeCollectedCentimes(shift.shift.id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    /** Spendings recorded during the running shift. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val shiftSpendings: StateFlow<List<Spending>> = shiftRepository.observeActive()
        .flatMapLatest { shift -> if (shift == null) flowOf(emptyList()) else spendingRepository.observeForShift(shift.shift.id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val shiftSpendingsTotalCentimes: StateFlow<Long> = shiftRepository.observeActive()
        .flatMapLatest { shift -> if (shift == null) flowOf(0L) else spendingRepository.observeTotalForShift(shift.shift.id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    val isOwnerMode: StateFlow<Boolean> = ownerSession.isOwnerMode

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    fun start(staffId: Long) = save {
        try {
            shiftRepository.start(staffId)
        } catch (e: ShiftAlreadyActiveException) {
            // Someone else's tap won; the card now shows their shift.
        }
    }

    fun takeOver(staffId: Long) = save { shiftRepository.takeOver(staffId) }

    /** Records a spending paid out during the active shift. */
    fun addSpending(title: String, amountCentimes: Long, onDone: () -> Unit = {}) = save {
        val shiftId = shiftRepository.activeShiftId() ?: return@save
        spendingRepository.addSpending(
            title = title,
            amountCentimes = amountCentimes,
            shiftId = shiftId,
        )
        onDone()
    }

    /** Ends the running shift (saving optional [countedCentimes] handed over), then calls [onDone]. */
    fun endShift(countedCentimes: Long? = null, onDone: () -> Unit) = save {
        shiftRepository.endActive(countedCentimes)
        onDone()
    }

    /** Marks an open order paid in the running shift. Does nothing without a shift. */
    fun markPaid(orderId: Long) = save {
        val shiftId = shiftRepository.activeShiftId() ?: return@save
        orderRepository.markPaid(orderId, shiftId)
    }

    /** Runs one write at a time; taps that arrive while a write is in flight are ignored. */
    private fun save(block: suspend () -> Unit) {
        if (_isSaving.value) return
        _isSaving.value = true
        viewModelScope.launch {
            try {
                block()
            } finally {
                _isSaving.value = false
            }
        }
    }
}
