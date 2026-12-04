package com.example.qahwamanager.ui.schedule

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CalendarViewWeek
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.qahwamanager.R
import com.example.qahwamanager.data.model.ShiftScheduleWithStaff
import com.example.qahwamanager.data.model.Staff
import com.example.qahwamanager.data.model.StaffRole
import com.example.qahwamanager.data.repository.ShiftScheduleRepository
import com.example.qahwamanager.ui.auth.LocalOwnerGate
import com.example.qahwamanager.ui.auth.resetsOwnerIdleTimer
import com.example.qahwamanager.ui.common.QahwaCard
import com.example.qahwamanager.ui.common.QahwaDivider
import com.example.qahwamanager.ui.common.QahwaEmptyState
import com.example.qahwamanager.ui.common.QahwaPageHeader
import com.example.qahwamanager.ui.common.QahwaPrimaryButton
import com.example.qahwamanager.ui.common.QahwaSecondaryButton
import com.example.qahwamanager.ui.common.QahwaSectionHeader
import com.example.qahwamanager.ui.common.QahwaTextField
import com.example.qahwamanager.ui.common.roleLabel
import com.example.qahwamanager.ui.theme.BrandAmberGold
import com.example.qahwamanager.ui.theme.BrandForestLight
import com.example.qahwamanager.ui.theme.QahwaTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Café Shift Calendar:
 * - **Week View** (full 7-day Monday–Sunday calendar) & **Day View** toggle.
 * - **Auto-Fill Rotation**: automatically alternates Morning (07:00–14:00) & Afternoon (14:00–22:00)
 *   waiters across 7, 14, or 30 days (e.g., Samira Morning / Sellam Afternoon today -> swapped tomorrow).
 * - **Emergency Edit**: tap any shift to swap staff, adjust hours, or add an emergency note.
 * - **Fixed Daily Shifts**: Security (22:00–07:00), Cleaning (14:00–22:00), etc. repeat every day automatically.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShiftScheduleScreen(
    viewModel: ShiftScheduleViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val isOwnerMode by viewModel.isOwnerMode.collectAsStateWithLifecycle()
    val gate = LocalOwnerGate.current
    val qColors = QahwaTheme.colors

    var showWeekView by rememberSaveable { mutableStateOf(true) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var showAutoFillDialog by rememberSaveable { mutableStateOf(false) }
    var editingEntry by remember { mutableStateOf<ShiftScheduleWithStaff?>(null) }
    var addingForDateKey by rememberSaveable { mutableStateOf<String?>(null) }

    val fullDateFmt = remember {
        SimpleDateFormat("EEEE, d MMM yyyy", Locale.getDefault()).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }
    val shortRangeFmt = remember {
        SimpleDateFormat("d MMM", Locale.getDefault()).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }
    val dayOfWeekFmt = remember {
        SimpleDateFormat("EEE", Locale.getDefault()).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }
    val dayNumFmt = remember {
        SimpleDateFormat("d", Locale.getDefault()).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }

    val weekRangeTitle = remember(state.weekDays, shortRangeFmt) {
        val first = state.weekDays.firstOrNull()?.dateUtcMillis
        val last = state.weekDays.lastOrNull()?.dateUtcMillis
        if (first != null && last != null) {
            "${shortRangeFmt.format(Date(first))} – ${shortRangeFmt.format(Date(last))}"
        } else {
            fullDateFmt.format(Date(state.selectedDateUtcMillis))
        }
    }

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = state.selectedDateUtcMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let(viewModel::selectDateUtcMillis)
                        showDatePicker = false
                    },
                ) {
                    Text(stringResource(R.string.ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (showAutoFillDialog) {
        val waiters = remember(state.allActiveStaff) {
            val onlyWaiters = state.allActiveStaff.filter { it.role == StaffRole.WAITER }
            if (onlyWaiters.size >= 2) onlyWaiters else state.allActiveStaff
        }
        val defaultMorningId = state.dayShifts.firstOrNull { it.schedule.startTime < "13:00" }?.schedule?.staffId
            ?: waiters.firstOrNull()?.id
        val defaultAfternoonId = state.dayShifts.firstOrNull { it.schedule.startTime >= "13:00" }?.schedule?.staffId
            ?: waiters.firstOrNull { it.id != defaultMorningId }?.id
            ?: waiters.firstOrNull()?.id

        AutoFillRotationDialog(
            staffList = waiters,
            startDateLabel = fullDateFmt.format(Date(state.selectedDateUtcMillis)),
            initialMorningStaffId = defaultMorningId,
            initialAfternoonStaffId = defaultAfternoonId,
            onDismiss = { showAutoFillDialog = false },
            onConfirm = { morningId, afternoonId, daysCount, mStart, mEnd, aStart, aEnd ->
                gate.require {
                    viewModel.autoFillRotation(
                        morningStaffId = morningId,
                        afternoonStaffId = afternoonId,
                        daysCount = daysCount,
                        morningStart = mStart,
                        morningEnd = mEnd,
                        afternoonStart = aStart,
                        afternoonEnd = aEnd,
                        onDone = { showAutoFillDialog = false },
                    )
                }
            },
        )
    }

    val activeDialogEntry = editingEntry
    val activeAddDateKey = addingForDateKey
    if (activeDialogEntry != null || activeAddDateKey != null) {
        val targetDateKey = activeDialogEntry?.schedule?.dateKey?.ifBlank { state.selectedDateKey }
            ?: activeAddDateKey
            ?: state.selectedDateKey
        ScheduleAssignmentDialog(
            existing = activeDialogEntry,
            staffList = state.allActiveStaff,
            targetDateLabel = targetDateKey,
            onDismiss = {
                editingEntry = null
                addingForDateKey = null
            },
            onConfirm = { staffId, isFixedDaily, startTime, endTime, note ->
                gate.require {
                    viewModel.saveAssignment(
                        editingScheduleId = activeDialogEntry?.schedule?.id,
                        targetDateKey = targetDateKey,
                        staffId = staffId,
                        isFixedDaily = isFixedDaily,
                        startTime = startTime,
                        endTime = endTime,
                        note = note,
                        onDone = {
                            editingEntry = null
                            addingForDateKey = null
                        },
                    )
                }
            },
        )
    }

    Scaffold(containerColor = qColors.background) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp),
            ) {
                QahwaPageHeader(title = stringResource(R.string.shift_calendar))
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 840.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Header card: Week/Day Toggle + Date Navigation + Auto-Fill & Assign buttons
                item {
                    QahwaCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            // Week View vs Day View toggle + Today shortcut
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = showWeekView,
                                        onClick = { showWeekView = true },
                                        leadingIcon = {
                                            Icon(Icons.Default.CalendarViewWeek, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        label = { Text(stringResource(R.string.week_view)) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
                                            containerColor = qColors.background,
                                            labelColor = qColors.textSecondary,
                                        ),
                                        border = FilterChipDefaults.filterChipBorder(
                                            enabled = true,
                                            selected = showWeekView,
                                            borderColor = qColors.divider,
                                            selectedBorderColor = Color.Transparent,
                                        ),
                                    )
                                    FilterChip(
                                        selected = !showWeekView,
                                        onClick = { showWeekView = false },
                                        leadingIcon = {
                                            Icon(Icons.Default.Today, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        label = { Text(stringResource(R.string.day_view)) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
                                            containerColor = qColors.background,
                                            labelColor = qColors.textSecondary,
                                        ),
                                        border = FilterChipDefaults.filterChipBorder(
                                            enabled = true,
                                            selected = !showWeekView,
                                            borderColor = qColors.divider,
                                            selectedBorderColor = Color.Transparent,
                                        ),
                                    )
                                }
                                TextButton(onClick = viewModel::selectToday) {
                                    Text(
                                        text = stringResource(R.string.today),
                                        color = qColors.primaryAccent,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }

                            // Week/Date Navigation Bar
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(onClick = { viewModel.shiftDays(-7) }) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                        contentDescription = null,
                                        tint = qColors.textPrimary,
                                    )
                                }
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { showDatePicker = true }
                                        .padding(vertical = 4.dp),
                                ) {
                                    Text(
                                        text = if (showWeekView) weekRangeTitle else fullDateFmt.format(Date(state.selectedDateUtcMillis)),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = qColors.textPrimary,
                                    )
                                    Text(
                                        text = stringResource(R.string.tap_to_pick_date),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = qColors.primaryAccent,
                                    )
                                }
                                IconButton(onClick = { viewModel.shiftDays(7) }) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = qColors.textPrimary,
                                    )
                                }
                            }

                            // 7-day selector strip (visible in Day View)
                            if (!showWeekView) {
                                LazyRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items(state.weekDays, key = { it.dateKey }) { day ->
                                        val isSelected = day.dateKey == state.selectedDateKey
                                        Surface(
                                            onClick = { viewModel.selectDateUtcMillis(day.dateUtcMillis) },
                                            shape = RoundedCornerShape(14.dp),
                                            color = if (isSelected) MaterialTheme.colorScheme.primary else qColors.background,
                                            border = BorderStroke(
                                                1.dp,
                                                if (isSelected) Color.Transparent else if (day.isToday) BrandAmberGold else qColors.divider,
                                            ),
                                            modifier = Modifier.size(width = 52.dp, height = 62.dp),
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center,
                                            ) {
                                                Text(
                                                    text = dayOfWeekFmt.format(Date(day.dateUtcMillis)),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else qColors.textSecondary,
                                                )
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    text = dayNumFmt.format(Date(day.dateUtcMillis)),
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else qColors.textPrimary,
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Quick actions: Assign Shift + Auto-Fill Alternating Rotation
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                QahwaPrimaryButton(
                                    text = stringResource(R.string.add_shift_schedule),
                                    onClick = { gate.require { addingForDateKey = state.selectedDateKey } },
                                    leadingIcon = Icons.Default.Add,
                                    modifier = Modifier.weight(1f),
                                )
                                QahwaSecondaryButton(
                                    text = stringResource(R.string.auto_fill_rotation),
                                    onClick = { gate.require { showAutoFillDialog = true } },
                                    leadingIcon = Icons.Default.Autorenew,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                if (showWeekView) {
                    // WHOLE-WEEK VISUAL CALENDAR VIEW (Mon–Sun)
                    item {
                        QahwaSectionHeader(title = stringResource(R.string.week_calendar_title))
                    }
                    items(state.weekDays, key = { it.dateKey }) { day ->
                        WeekDayCalendarCard(
                            day = day,
                            dateLabel = fullDateFmt.format(Date(day.dateUtcMillis)),
                            fixedDailyCount = state.fixedDailyShifts.size,
                            onAddForDay = {
                                gate.require {
                                    viewModel.selectDateUtcMillis(day.dateUtcMillis)
                                    addingForDateKey = day.dateKey
                                }
                            },
                            onEditShift = { entry ->
                                gate.require { editingEntry = entry }
                            },
                            onSelectDay = {
                                viewModel.selectDateUtcMillis(day.dateUtcMillis)
                                showWeekView = false
                            },
                        )
                    }
                } else {
                    // SINGLE-DAY DETAILED VIEW
                    item {
                        QahwaSectionHeader(title = stringResource(R.string.day_shift_assignments))
                    }
                    if (state.dayShifts.isEmpty()) {
                        item {
                            QahwaEmptyState(
                                message = stringResource(R.string.no_day_shifts_scheduled),
                                icon = Icons.Default.CalendarMonth,
                            )
                        }
                    } else {
                        items(state.dayShifts, key = { it.schedule.id }) { item ->
                            ScheduleEntryCard(
                                entry = item,
                                canManage = isOwnerMode,
                                onEdit = { gate.require { editingEntry = item } },
                                onDelete = { gate.require { viewModel.deleteAssignment(item.schedule.id) } },
                            )
                        }
                    }
                }

                // Fixed Daily Recurring Shifts (Security, Cleaning, etc. — always visible!)
                item {
                    QahwaSectionHeader(title = stringResource(R.string.fixed_daily_shifts))
                }
                if (state.fixedDailyShifts.isEmpty()) {
                    item {
                        QahwaEmptyState(
                            message = stringResource(R.string.no_fixed_shifts_scheduled),
                            icon = Icons.Default.Repeat,
                        )
                    }
                } else {
                    items(state.fixedDailyShifts, key = { it.schedule.id }) { item ->
                        ScheduleEntryCard(
                            entry = item,
                            canManage = isOwnerMode,
                            onEdit = { gate.require { editingEntry = item } },
                            onDelete = { gate.require { viewModel.deleteAssignment(item.schedule.id) } },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekDayCalendarCard(
    day: WeekDaySchedule,
    dateLabel: String,
    fixedDailyCount: Int,
    onAddForDay: () -> Unit,
    onEditShift: (ShiftScheduleWithStaff) -> Unit,
    onSelectDay: () -> Unit,
) {
    val qColors = QahwaTheme.colors

    QahwaCard(
        selected = day.isToday,
        onClick = onSelectDay,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = dateLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = qColors.textPrimary,
                    )
                    if (day.isToday) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = BrandAmberGold.copy(alpha = 0.22f),
                        ) {
                            Text(
                                text = stringResource(R.string.today),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (qColors.isDark) BrandAmberGold else qColors.primaryAccent,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onAddForDay,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = stringResource(R.string.add_shift_schedule),
                        tint = qColors.primaryAccent,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            if (day.rotatingShifts.isEmpty()) {
                Text(
                    text = stringResource(R.string.no_day_shifts_scheduled),
                    style = MaterialTheme.typography.bodySmall,
                    color = qColors.textSecondary,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    day.rotatingShifts.forEach { shift ->
                        val isMorning = shift.schedule.startTime < "13:00"
                        Surface(
                            onClick = { onEditShift(shift) },
                            shape = RoundedCornerShape(12.dp),
                            color = qColors.background,
                            border = BorderStroke(
                                1.dp,
                                if (isMorning) BrandAmberGold.copy(alpha = 0.55f) else qColors.divider,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (isMorning) {
                                            BrandAmberGold.copy(alpha = 0.2f)
                                        } else {
                                            BrandForestLight.copy(alpha = 0.2f)
                                        },
                                    ) {
                                        Text(
                                            text = "${shift.schedule.startTime}–${shift.schedule.endTime}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                            fontWeight = FontWeight.Bold,
                                            color = qColors.textPrimary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = shift.staffName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = qColors.textPrimary,
                                        )
                                        if (shift.schedule.note.isNotBlank()) {
                                            Text(
                                                text = shift.schedule.note,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = qColors.warning,
                                            )
                                        }
                                    }
                                }
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = stringResource(R.string.edit_shift_schedule),
                                    tint = qColors.textSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (fixedDailyCount > 0) {
                Text(
                    text = stringResource(R.string.plus_fixed_daily_summary, fixedDailyCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = qColors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun ScheduleEntryCard(
    entry: ShiftScheduleWithStaff,
    canManage: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val qColors = QahwaTheme.colors
    val isFixed = entry.schedule.isFixedDaily

    QahwaCard(
        onClick = onEdit,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isFixed) {
                        BrandAmberGold.copy(alpha = 0.18f)
                    } else {
                        qColors.primaryAccent.copy(alpha = 0.14f)
                    },
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = if (isFixed) Icons.Default.Repeat else Icons.Default.Schedule,
                            contentDescription = null,
                            tint = if (isFixed) BrandAmberGold else qColors.primaryAccent,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "${entry.schedule.startTime}–${entry.schedule.endTime}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Bold,
                            color = qColors.textPrimary,
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = entry.staffName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = qColors.textPrimary,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = roleLabel(entry.staffRole),
                            style = MaterialTheme.typography.bodySmall,
                            color = qColors.textSecondary,
                        )
                        if (isFixed) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = BrandForestLight.copy(alpha = 0.18f),
                            ) {
                                Text(
                                    text = stringResource(R.string.fixed_daily_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = qColors.primaryAccent,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    if (entry.schedule.note.isNotBlank()) {
                        Text(
                            text = entry.schedule.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = qColors.warning,
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = stringResource(R.string.edit_shift_schedule),
                        tint = qColors.primaryAccent,
                    )
                }
                if (canManage) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.delete),
                            tint = qColors.error,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutoFillRotationDialog(
    staffList: List<Staff>,
    startDateLabel: String,
    initialMorningStaffId: Long?,
    initialAfternoonStaffId: Long?,
    onDismiss: () -> Unit,
    onConfirm: (
        morningStaffId: Long,
        afternoonStaffId: Long,
        daysCount: Int,
        morningStart: String,
        morningEnd: String,
        afternoonStart: String,
        afternoonEnd: String,
    ) -> Unit,
) {
    val qColors = QahwaTheme.colors
    var morningStaffId by rememberSaveable { mutableStateOf(initialMorningStaffId) }
    var afternoonStaffId by rememberSaveable { mutableStateOf(initialAfternoonStaffId) }
    var daysCount by rememberSaveable { mutableStateOf(7) }
    var morningStart by rememberSaveable { mutableStateOf("07:00") }
    var morningEnd by rememberSaveable { mutableStateOf("14:00") }
    var afternoonStart by rememberSaveable { mutableStateOf("14:00") }
    var afternoonEnd by rememberSaveable { mutableStateOf("22:00") }

    val morningName = staffList.find { it.id == morningStaffId }?.name ?: "—"
    val afternoonName = staffList.find { it.id == afternoonStaffId }?.name ?: "—"
    val validTimes = ShiftScheduleRepository.normalizeTime(morningStart).isNotEmpty() &&
        ShiftScheduleRepository.normalizeTime(morningEnd).isNotEmpty() &&
        ShiftScheduleRepository.normalizeTime(afternoonStart).isNotEmpty() &&
        ShiftScheduleRepository.normalizeTime(afternoonEnd).isNotEmpty()
    val canGenerate = morningStaffId != null && afternoonStaffId != null && validTimes

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = qColors.cardSurface,
            border = BorderStroke(1.dp, qColors.divider),
            modifier = Modifier
                .resetsOwnerIdleTimer()
                .widthIn(max = 460.dp),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = stringResource(R.string.auto_fill_rotation),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = qColors.textPrimary,
                )
                Text(
                    text = stringResource(R.string.auto_fill_rotation_hint, startDateLabel),
                    style = MaterialTheme.typography.bodySmall,
                    color = qColors.textSecondary,
                )

                // Day 1 Morning waiter
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.rotation_day1_morning),
                        style = MaterialTheme.typography.labelLarge,
                        color = qColors.textSecondary,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        staffList.forEach { person ->
                            val selected = morningStaffId == person.id
                            FilterChip(
                                selected = selected,
                                onClick = { morningStaffId = person.id },
                                label = { Text(person.name) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                    containerColor = qColors.background,
                                    labelColor = qColors.textSecondary,
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = qColors.divider,
                                    selectedBorderColor = Color.Transparent,
                                ),
                            )
                        }
                    }
                }

                // Day 1 Afternoon waiter
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.rotation_day1_afternoon),
                        style = MaterialTheme.typography.labelLarge,
                        color = qColors.textSecondary,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        staffList.forEach { person ->
                            val selected = afternoonStaffId == person.id
                            FilterChip(
                                selected = selected,
                                onClick = { afternoonStaffId = person.id },
                                label = { Text(person.name) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                    containerColor = qColors.background,
                                    labelColor = qColors.textSecondary,
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = qColors.divider,
                                    selectedBorderColor = Color.Transparent,
                                ),
                            )
                        }
                    }
                }

                // Duration presets (7 / 14 / 30 days)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.rotation_duration),
                        style = MaterialTheme.typography.labelLarge,
                        color = qColors.textSecondary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(7, 14, 30).forEach { count ->
                            val selected = daysCount == count
                            FilterChip(
                                selected = selected,
                                onClick = { daysCount = count },
                                label = { Text(stringResource(R.string.days_count_chip, count)) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                    containerColor = qColors.background,
                                    labelColor = qColors.textSecondary,
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = qColors.divider,
                                    selectedBorderColor = Color.Transparent,
                                ),
                            )
                        }
                    }
                }

                // Live 2-day preview showing the swap clearly
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = qColors.background,
                    border = BorderStroke(1.dp, qColors.divider),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.rotation_preview_day1, morningName, morningStart, morningEnd, afternoonName, afternoonStart, afternoonEnd),
                            style = MaterialTheme.typography.bodySmall,
                            color = qColors.textPrimary,
                            fontWeight = FontWeight.Medium,
                        )
                        QahwaDivider()
                        Text(
                            text = stringResource(R.string.rotation_preview_day2, afternoonName, morningStart, morningEnd, morningName, afternoonStart, afternoonEnd),
                            style = MaterialTheme.typography.bodySmall,
                            color = qColors.primaryAccent,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.cancel), color = qColors.textSecondary)
                    }
                    TextButton(
                        onClick = {
                            val mId = morningStaffId
                            val aId = afternoonStaffId
                            if (mId != null && aId != null && canGenerate) {
                                onConfirm(mId, aId, daysCount, morningStart, morningEnd, afternoonStart, afternoonEnd)
                            }
                        },
                        enabled = canGenerate,
                    ) {
                        Text(
                            text = stringResource(R.string.generate_schedule),
                            color = if (canGenerate) qColors.primaryAccent else qColors.textSecondary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleAssignmentDialog(
    existing: ShiftScheduleWithStaff?,
    staffList: List<Staff>,
    targetDateLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (staffId: Long, isFixedDaily: Boolean, startTime: String, endTime: String, note: String) -> Unit,
) {
    val qColors = QahwaTheme.colors
    var selectedStaffId by rememberSaveable(existing?.schedule?.id, staffList) {
        mutableStateOf(existing?.schedule?.staffId ?: staffList.firstOrNull()?.id)
    }
    var isFixedDaily by rememberSaveable(existing?.schedule?.id) {
        mutableStateOf(existing?.schedule?.isFixedDaily ?: false)
    }
    var startTime by rememberSaveable(existing?.schedule?.id) {
        mutableStateOf(existing?.schedule?.startTime ?: "07:00")
    }
    var endTime by rememberSaveable(existing?.schedule?.id) {
        mutableStateOf(existing?.schedule?.endTime ?: "14:00")
    }
    var note by rememberSaveable(existing?.schedule?.id) {
        mutableStateOf(existing?.schedule?.note ?: "")
    }

    val validTimes = ShiftScheduleRepository.normalizeTime(startTime).isNotEmpty() &&
        ShiftScheduleRepository.normalizeTime(endTime).isNotEmpty()
    val canSave = selectedStaffId != null && validTimes

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = qColors.cardSurface,
            border = BorderStroke(1.dp, qColors.divider),
            modifier = Modifier
                .resetsOwnerIdleTimer()
                .widthIn(max = 460.dp),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = stringResource(
                        if (existing != null) R.string.edit_shift_schedule else R.string.add_shift_schedule,
                    ),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = qColors.textPrimary,
                )

                // Staff picker (swap waiter in 1 tap for emergencies!)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.staff),
                        style = MaterialTheme.typography.labelLarge,
                        color = qColors.textSecondary,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        staffList.forEach { person ->
                            val selected = selectedStaffId == person.id
                            FilterChip(
                                selected = selected,
                                onClick = { selectedStaffId = person.id },
                                label = { Text("${person.name} · ${roleLabel(person.role)}") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                    containerColor = qColors.background,
                                    labelColor = qColors.textSecondary,
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = qColors.divider,
                                    selectedBorderColor = Color.Transparent,
                                ),
                            )
                        }
                    }
                }

                // Fixed daily toggle
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = qColors.background,
                    border = BorderStroke(1.dp, qColors.divider),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.fixed_daily_toggle),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = qColors.textPrimary,
                            )
                            Text(
                                text = if (isFixedDaily) {
                                    stringResource(R.string.fixed_daily_hint)
                                } else {
                                    targetDateLabel
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = qColors.textSecondary,
                            )
                        }
                        Switch(
                            checked = isFixedDaily,
                            onCheckedChange = { isFixedDaily = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    }
                }

                // 1-Tap Shift Time Presets
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.shift_time_presets),
                        style = MaterialTheme.typography.labelLarge,
                        color = qColors.textSecondary,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val presets = listOf(
                            Triple("07:00", "14:00", R.string.preset_morning_7_14),
                            Triple("14:00", "22:00", R.string.preset_afternoon_14_22),
                            Triple("22:00", "07:00", R.string.preset_night_22_07),
                        )
                        presets.forEach { (pStart, pEnd, labelRes) ->
                            val active = startTime == pStart && endTime == pEnd
                            FilterChip(
                                selected = active,
                                onClick = {
                                    startTime = pStart
                                    endTime = pEnd
                                },
                                label = { Text(stringResource(labelRes)) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                    containerColor = qColors.background,
                                    labelColor = qColors.textSecondary,
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = active,
                                    borderColor = qColors.divider,
                                    selectedBorderColor = Color.Transparent,
                                ),
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    QahwaTextField(
                        value = startTime,
                        onValueChange = { startTime = it },
                        label = stringResource(R.string.start_time_label),
                        isError = startTime.isNotBlank() && ShiftScheduleRepository.normalizeTime(startTime).isEmpty(),
                        modifier = Modifier.weight(1f),
                    )
                    QahwaTextField(
                        value = endTime,
                        onValueChange = { endTime = it },
                        label = stringResource(R.string.end_time_label),
                        isError = endTime.isNotBlank() && ShiftScheduleRepository.normalizeTime(endTime).isEmpty(),
                        modifier = Modifier.weight(1f),
                    )
                }

                QahwaTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = stringResource(R.string.schedule_note_label),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.cancel), color = qColors.textSecondary)
                    }
                    TextButton(
                        onClick = {
                            val id = selectedStaffId
                            if (id != null && canSave) {
                                onConfirm(id, isFixedDaily, startTime, endTime, note)
                            }
                        },
                        enabled = canSave,
                    ) {
                        Text(
                            text = stringResource(R.string.save),
                            color = if (canSave) qColors.primaryAccent else qColors.textSecondary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}
