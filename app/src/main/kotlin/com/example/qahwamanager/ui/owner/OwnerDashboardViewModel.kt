package com.example.qahwamanager.ui.owner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.qahwamanager.data.db.EmptySpendingDao
import com.example.qahwamanager.data.model.ShiftWithStaff
import com.example.qahwamanager.data.model.Spending
import com.example.qahwamanager.data.model.Staff
import com.example.qahwamanager.data.model.StaffRole
import com.example.qahwamanager.data.repository.ShiftRepository
import com.example.qahwamanager.data.repository.SpendingRepository
import com.example.qahwamanager.data.repository.StaffRepository
import com.example.qahwamanager.data.time.Clock
import com.example.qahwamanager.data.time.SystemClock
import com.example.qahwamanager.security.OwnerSession
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.TimeZone
import javax.inject.Inject

enum class DashboardPeriod { TODAY, THIS_WEEK, THIS_MONTH, ALL_TIME }

enum class ShiftSlot { MORNING, AFTERNOON }

data class StaffPerformance(
    val staffId: Long,
    val staffName: String,
    val totalCentimes: Long,
    val shiftCount: Int,
) {
    val averageCentimes: Long
        get() = if (shiftCount == 0) 0L else totalCentimes / shiftCount
}

data class SlotStats(
    val totalCentimes: Long = 0L,
    val shiftCount: Int = 0,
) {
    val averageCentimes: Long
        get() = if (shiftCount == 0) 0L else totalCentimes / shiftCount
}

data class DailyEarning(
    val dayStartMillis: Long,
    val totalCentimes: Long,
)

data class WeeklyEarning(
    val weekStartMillis: Long,
    val weekEndMillis: Long,
    val totalCentimes: Long,
    val shiftCount: Int,
    val spendingsCentimes: Long = 0L,
    val changePercent: Int? = null,
) {
    val averagePerShiftCentimes: Long
        get() = if (shiftCount == 0) 0L else totalCentimes / shiftCount

    val netCentimes: Long
        get() = totalCentimes - spendingsCentimes
}

data class MonthlyEarning(
    val monthStartMillis: Long,
    val monthEndMillis: Long,
    val totalCentimes: Long,
    val shiftCount: Int,
    val spendingsCentimes: Long = 0L,
    val changePercent: Int? = null,
) {
    val averagePerShiftCentimes: Long
        get() = if (shiftCount == 0) 0L else totalCentimes / shiftCount

    val netCentimes: Long
        get() = totalCentimes - spendingsCentimes
}

data class OwnerDashboardUiState(
    val period: DashboardPeriod = DashboardPeriod.THIS_WEEK,
    val totalEarningsCentimes: Long = 0L,
    val totalSpendingsCentimes: Long = 0L,
    val totalShifts: Int = 0,
    val activeDaysCount: Int = 0,
    val bestDay: DailyEarning? = null,
    val morningStats: SlotStats = SlotStats(),
    val afternoonStats: SlotStats = SlotStats(),
    val topStaff: List<StaffPerformance> = emptyList(),
    val dailyEarnings: List<DailyEarning> = emptyList(),
    val weeklyEarnings: List<WeeklyEarning> = emptyList(),
    val monthlyEarnings: List<MonthlyEarning> = emptyList(),
    val manualPastShifts: List<ShiftWithStaff> = emptyList(),
    val spendings: List<Spending> = emptyList(),
) {
    val netEarningsCentimes: Long
        get() = totalEarningsCentimes - totalSpendingsCentimes

    val averagePerShiftCentimes: Long
        get() = if (totalShifts == 0) 0L else totalEarningsCentimes / totalShifts

    val averagePerDayCentimes: Long
        get() = if (activeDaysCount == 0) 0L else totalEarningsCentimes / activeDaysCount
}

/**
 * Classifies a shift into [ShiftSlot.MORNING] (05:00–13:59) or [ShiftSlot.AFTERNOON] (14:00–04:59)
 * using the shift's start time in [timeZone].
 */
fun classifyShiftSlot(startedAtMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): ShiftSlot {
    val cal = Calendar.getInstance(timeZone).apply { timeInMillis = startedAtMillis }
    val hour = cal.get(Calendar.HOUR_OF_DAY)
    return if (hour in 5..13) ShiftSlot.MORNING else ShiftSlot.AFTERNOON
}

/**
 * Unified gross revenue for a closed shift:
 * - Manual past earnings entry -> uses recorded gross amount (`countedCentimes ?: expectedCentimes`).
 * - Live POS shift with orders -> uses `expectedCentimes` (sum of paid orders, never double-deducting shift spendings).
 * - Ticket-bowl shift (no POS orders, `expectedCentimes == 0`) -> `countedCentimes + shiftSpendingsCentimes`
 *   so drawer spendings paid out before handover are never double-deducted when computing Net Profit.
 */
fun ShiftWithStaff.earningsCentimes(shiftSpendingsCentimes: Long = 0L): Long {
    val expected = shift.expectedCentimes ?: 0L
    val counted = shift.countedCentimes
    return when {
        shift.isManualEntry -> counted ?: expected
        counted != null -> maxOf(expected, counted + shiftSpendingsCentimes)
        else -> expected
    }
}

fun computeOwnerDashboardState(
    closedShifts: List<ShiftWithStaff>,
    period: DashboardPeriod,
    nowMillis: Long,
    timeZone: TimeZone = TimeZone.getDefault(),
    allSpendings: List<Spending> = emptyList(),
): OwnerDashboardUiState {
    val minStart = when (period) {
        DashboardPeriod.TODAY -> startOfDay(nowMillis, timeZone)
        DashboardPeriod.THIS_WEEK -> startOfWeek(nowMillis, timeZone)
        DashboardPeriod.THIS_MONTH -> startOfMonth(nowMillis, timeZone)
        DashboardPeriod.ALL_TIME -> Long.MIN_VALUE
    }

    val activeSpendings = allSpendings.filter { !it.isDeleted }
    val spendingsByShiftId = activeSpendings
        .filter { it.shiftId != null }
        .groupBy { it.shiftId!! }
        .mapValues { (_, list) -> list.sumOf { it.amountCentimes } }

    val filteredSpendings = activeSpendings.filter { it.spentAt >= minStart }
    val totalSpendings = filteredSpendings.sumOf { it.amountCentimes }

    val allWaiterShifts = closedShifts.filter { it.staffRole == StaffRole.WAITER && !it.shift.isDeleted }
    val weeklyEarnings = computeWeeklyEarnings(allWaiterShifts, activeSpendings, spendingsByShiftId, timeZone)
    val monthlyEarnings = computeMonthlyEarnings(allWaiterShifts, activeSpendings, spendingsByShiftId, timeZone)

    val filtered = allWaiterShifts.filter { it.shift.startedAt >= minStart }
    val manualPastShifts = filtered.filter { it.shift.isManualEntry }
    if (filtered.isEmpty()) {
        return OwnerDashboardUiState(
            period = period,
            totalSpendingsCentimes = totalSpendings,
            weeklyEarnings = weeklyEarnings,
            monthlyEarnings = monthlyEarnings,
            manualPastShifts = manualPastShifts,
            spendings = filteredSpendings,
        )
    }

    var totalEarnings = 0L
    var morningTotal = 0L
    var morningCount = 0
    var afternoonTotal = 0L
    var afternoonCount = 0

    val byStaff = linkedMapOf<Long, Triple<String, Long, Int>>()
    val byDay = sortedMapOf<Long, Long>()

    for (entry in filtered) {
        val shiftSpendings = spendingsByShiftId[entry.shift.id] ?: 0L
        val earnings = entry.earningsCentimes(shiftSpendings)
        totalEarnings += earnings

        when (classifyShiftSlot(entry.shift.startedAt, timeZone)) {
            ShiftSlot.MORNING -> {
                morningTotal += earnings
                morningCount++
            }
            ShiftSlot.AFTERNOON -> {
                afternoonTotal += earnings
                afternoonCount++
            }
        }

        val currentStaff = byStaff[entry.shift.staffId]
        byStaff[entry.shift.staffId] = if (currentStaff == null) {
            Triple(entry.staffName, earnings, 1)
        } else {
            Triple(currentStaff.first, currentStaff.second + earnings, currentStaff.third + 1)
        }

        val dayStart = startOfDay(entry.shift.startedAt, timeZone)
        byDay[dayStart] = (byDay[dayStart] ?: 0L) + earnings
    }

    val topStaff = byStaff.entries
        .map { (id, triple) ->
            StaffPerformance(
                staffId = id,
                staffName = triple.first,
                totalCentimes = triple.second,
                shiftCount = triple.third,
            )
        }
        .sortedWith(compareByDescending<StaffPerformance> { it.totalCentimes }.thenBy { it.staffName })

    val allDays = byDay.entries.map { DailyEarning(dayStartMillis = it.key, totalCentimes = it.value) }
    val dailyEarnings = allDays.takeLast(7)
    val bestDay = allDays.maxByOrNull { it.totalCentimes }

    return OwnerDashboardUiState(
        period = period,
        totalEarningsCentimes = totalEarnings,
        totalSpendingsCentimes = totalSpendings,
        totalShifts = filtered.size,
        activeDaysCount = allDays.size,
        bestDay = bestDay,
        morningStats = SlotStats(totalCentimes = morningTotal, shiftCount = morningCount),
        afternoonStats = SlotStats(totalCentimes = afternoonTotal, shiftCount = afternoonCount),
        topStaff = topStaff,
        dailyEarnings = dailyEarnings,
        weeklyEarnings = weeklyEarnings,
        monthlyEarnings = monthlyEarnings,
        manualPastShifts = manualPastShifts,
        spendings = filteredSpendings,
    )
}

private fun computeWeeklyEarnings(
    waiterShifts: List<ShiftWithStaff>,
    spendings: List<Spending>,
    spendingsByShiftId: Map<Long, Long>,
    timeZone: TimeZone,
): List<WeeklyEarning> {
    if (waiterShifts.isEmpty() && spendings.isEmpty()) return emptyList()
    val byWeek = sortedMapOf<Long, Pair<Long, Int>>()
    val spendingsByWeek = hashMapOf<Long, Long>()

    for (entry in waiterShifts) {
        val weekStart = startOfWeek(entry.shift.startedAt, timeZone)
        val current = byWeek[weekStart]
        val earnings = entry.earningsCentimes(spendingsByShiftId[entry.shift.id] ?: 0L)
        byWeek[weekStart] = if (current == null) {
            earnings to 1
        } else {
            (current.first + earnings) to (current.second + 1)
        }
    }

    for (spending in spendings) {
        val weekStart = startOfWeek(spending.spentAt, timeZone)
        spendingsByWeek[weekStart] = (spendingsByWeek[weekStart] ?: 0L) + spending.amountCentimes
        if (weekStart !in byWeek) {
            byWeek[weekStart] = 0L to 0
        }
    }

    val chronological = byWeek.entries.toList()
    return chronological.mapIndexed { index, (weekStart, pair) ->
        val (total, count) = pair
        val weekSpendings = spendingsByWeek[weekStart] ?: 0L
        val prevTotal = chronological.getOrNull(index - 1)?.value?.first
        val changePct = if (prevTotal != null && prevTotal > 0L) {
            (((total - prevTotal) * 100L) / prevTotal).toInt()
        } else {
            null
        }
        val weekEnd = Calendar.getInstance(timeZone).apply {
            timeInMillis = weekStart
            add(Calendar.DAY_OF_YEAR, 6)
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis
        WeeklyEarning(
            weekStartMillis = weekStart,
            weekEndMillis = weekEnd,
            totalCentimes = total,
            shiftCount = count,
            spendingsCentimes = weekSpendings,
            changePercent = changePct,
        )
    }.asReversed().take(12)
}

private fun computeMonthlyEarnings(
    waiterShifts: List<ShiftWithStaff>,
    spendings: List<Spending>,
    spendingsByShiftId: Map<Long, Long>,
    timeZone: TimeZone,
): List<MonthlyEarning> {
    if (waiterShifts.isEmpty() && spendings.isEmpty()) return emptyList()
    val byMonth = sortedMapOf<Long, Pair<Long, Int>>()
    val spendingsByMonth = hashMapOf<Long, Long>()

    for (entry in waiterShifts) {
        val monthStart = startOfMonth(entry.shift.startedAt, timeZone)
        val current = byMonth[monthStart]
        val earnings = entry.earningsCentimes(spendingsByShiftId[entry.shift.id] ?: 0L)
        byMonth[monthStart] = if (current == null) {
            earnings to 1
        } else {
            (current.first + earnings) to (current.second + 1)
        }
    }

    for (spending in spendings) {
        val monthStart = startOfMonth(spending.spentAt, timeZone)
        spendingsByMonth[monthStart] = (spendingsByMonth[monthStart] ?: 0L) + spending.amountCentimes
        if (monthStart !in byMonth) {
            byMonth[monthStart] = 0L to 0
        }
    }

    val chronological = byMonth.entries.toList()
    return chronological.mapIndexed { index, (monthStart, pair) ->
        val (total, count) = pair
        val monthSpendings = spendingsByMonth[monthStart] ?: 0L
        val prevTotal = chronological.getOrNull(index - 1)?.value?.first
        val changePct = if (prevTotal != null && prevTotal > 0L) {
            (((total - prevTotal) * 100L) / prevTotal).toInt()
        } else {
            null
        }
        val monthEnd = Calendar.getInstance(timeZone).apply {
            timeInMillis = monthStart
            add(Calendar.MONTH, 1)
            add(Calendar.MILLISECOND, -1)
        }.timeInMillis
        MonthlyEarning(
            monthStartMillis = monthStart,
            monthEndMillis = monthEnd,
            totalCentimes = total,
            shiftCount = count,
            spendingsCentimes = monthSpendings,
            changePercent = changePct,
        )
    }.asReversed().take(12)
}

private fun startOfDay(nowMillis: Long, timeZone: TimeZone): Long {
    val cal = Calendar.getInstance(timeZone).apply {
        timeInMillis = nowMillis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return cal.timeInMillis
}

private fun startOfWeek(nowMillis: Long, timeZone: TimeZone): Long {
    val cal = Calendar.getInstance(timeZone).apply {
        timeInMillis = nowMillis
        firstDayOfWeek = Calendar.MONDAY
        set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        if (timeInMillis > nowMillis) add(Calendar.WEEK_OF_YEAR, -1)
    }
    return cal.timeInMillis
}

private fun startOfMonth(nowMillis: Long, timeZone: TimeZone): Long {
    val cal = Calendar.getInstance(timeZone).apply {
        timeInMillis = nowMillis
        set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return cal.timeInMillis
}

/**
 * Computes representative local shift start and end timestamps for a backdated earnings entry
 * on the calendar date identified by [utcDateMillis] (as returned by Material 3 DatePicker).
 */
fun pastShiftBounds(
    utcDateMillis: Long,
    slot: ShiftSlot,
    timeZone: TimeZone = TimeZone.getDefault(),
): Pair<Long, Long> {
    val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        timeInMillis = utcDateMillis
    }
    val year = utcCal.get(Calendar.YEAR)
    val month = utcCal.get(Calendar.MONTH)
    val day = utcCal.get(Calendar.DAY_OF_MONTH)

    val (startHour, endHour) = when (slot) {
        ShiftSlot.MORNING -> 9 to 14
        ShiftSlot.AFTERNOON -> 15 to 22
    }
    val startCal = Calendar.getInstance(timeZone).apply {
        set(year, month, day, startHour, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val endCal = Calendar.getInstance(timeZone).apply {
        set(year, month, day, endHour, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return startCal.timeInMillis to endCal.timeInMillis
}

@HiltViewModel
class OwnerDashboardViewModel @Inject constructor(
    private val shiftRepository: ShiftRepository,
    staffRepository: StaffRepository,
    private val clock: Clock,
    private val ownerSession: OwnerSession,
    private val spendingRepository: SpendingRepository = SpendingRepository(EmptySpendingDao, SystemClock),
) : ViewModel() {

    private val _period = MutableStateFlow(DashboardPeriod.THIS_WEEK)
    val period: StateFlow<DashboardPeriod> = _period.asStateFlow()

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    val waiters: StateFlow<List<Staff>> = staffRepository.observeAll()
        .map { list ->
            list.filter { it.role == StaffRole.WAITER }
                .sortedWith(compareByDescending<Staff> { it.isActive }.thenBy { it.name.lowercase() })
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    private val closedShiftsState: StateFlow<List<ShiftWithStaff>> = shiftRepository.observeClosedShifts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val spendingsState: StateFlow<List<Spending>> = spendingRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val uiState: StateFlow<OwnerDashboardUiState> = combine(
        closedShiftsState,
        spendingsState,
        _period,
    ) { shifts, spendings, selectedPeriod ->
        computeOwnerDashboardState(
            closedShifts = shifts,
            period = selectedPeriod,
            nowMillis = clock.nowMillis(),
            allSpendings = spendings,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = OwnerDashboardUiState(),
    )

    fun selectPeriod(period: DashboardPeriod) {
        _period.value = period
    }

    /** Builds the exact itemized export payload for any week or month range `[startMillis..endMillis]`. */
    fun buildPeriodExport(
        periodTitle: String,
        fileSlug: String,
        startMillis: Long,
        endMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): PeriodExportData {
        val activeSpendings = spendingsState.value.filter { !it.isDeleted }
        val spendingsByShiftId = activeSpendings
            .filter { it.shiftId != null }
            .groupBy { it.shiftId!! }
            .mapValues { (_, list) -> list.sumOf { it.amountCentimes } }

        val periodShifts = closedShiftsState.value
            .filter {
                it.staffRole == StaffRole.WAITER &&
                    !it.shift.isDeleted &&
                    it.shift.startedAt in startMillis..endMillis
            }
            .sortedBy { it.shift.startedAt }
            .map { entry ->
                val shiftSpendings = spendingsByShiftId[entry.shift.id] ?: 0L
                ShiftExportRow(
                    shiftId = entry.shift.id,
                    startedAt = entry.shift.startedAt,
                    slot = classifyShiftSlot(entry.shift.startedAt, timeZone),
                    staffName = entry.staffName,
                    isManualEntry = entry.shift.isManualEntry,
                    grossCentimes = entry.earningsCentimes(shiftSpendings),
                    shiftSpendingsCentimes = shiftSpendings,
                    countedCentimes = entry.shift.countedCentimes,
                )
            }

        val periodSpendings = activeSpendings
            .filter { it.spentAt in startMillis..endMillis }
            .sortedBy { it.spentAt }

        val gross = periodShifts.sumOf { it.grossCentimes }
        val spent = periodSpendings.sumOf { it.amountCentimes }
        return PeriodExportData(
            periodTitle = periodTitle,
            fileSlug = fileSlug,
            startMillis = startMillis,
            endMillis = endMillis,
            grossCentimes = gross,
            spendingsCentimes = spent,
            netCentimes = gross - spent,
            shifts = periodShifts,
            spendings = periodSpendings,
        )
    }

    fun addPastEarnings(
        staffId: Long,
        utcDateMillis: Long,
        slot: ShiftSlot,
        amountCentimes: Long,
        onDone: () -> Unit = {},
    ) {
        if (!ownerSession.isOwnerMode.value || _isSaving.value) return
        _isSaving.value = true
        viewModelScope.launch {
            try {
                val (startedAt, endedAt) = pastShiftBounds(utcDateMillis, slot)
                shiftRepository.recordPastShift(
                    staffId = staffId,
                    startedAt = startedAt,
                    endedAt = endedAt,
                    amountCentimes = amountCentimes,
                )
                onDone()
            } finally {
                _isSaving.value = false
            }
        }
    }

    fun deletePastShift(shiftId: Long) {
        if (!ownerSession.isOwnerMode.value) return
        viewModelScope.launch {
            shiftRepository.deletePastShift(shiftId)
        }
    }

    fun addSpending(
        title: String,
        utcDateMillis: Long,
        slot: ShiftSlot,
        amountCentimes: Long,
        onDone: () -> Unit = {},
    ) {
        if (!ownerSession.isOwnerMode.value || _isSaving.value) return
        _isSaving.value = true
        viewModelScope.launch {
            try {
                val (spentAt, _) = pastShiftBounds(utcDateMillis, slot)
                // Owner dashboard spendings are standalone café expenses (shiftId = null) so they
                // never distort an unrelated active waiter's cash drawer.
                spendingRepository.addSpending(
                    title = title,
                    amountCentimes = amountCentimes,
                    shiftId = null,
                    spentAt = spentAt,
                )
                onDone()
            } finally {
                _isSaving.value = false
            }
        }
    }

    fun deleteSpending(spendingId: Long) {
        if (!ownerSession.isOwnerMode.value) return
        viewModelScope.launch {
            spendingRepository.deleteSpending(spendingId)
        }
    }
}
