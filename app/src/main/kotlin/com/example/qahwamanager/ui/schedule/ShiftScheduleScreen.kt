package com.example.qahwamanager.ui.schedule

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.WbSunny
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.example.qahwamanager.ui.common.QahwaSectionHeader
import com.example.qahwamanager.ui.common.QahwaTextField
import com.example.qahwamanager.ui.common.roleLabel
import com.example.qahwamanager.ui.theme.BrandAmberGold
import com.example.qahwamanager.ui.theme.BrandCream
import com.example.qahwamanager.ui.theme.BrandForestDeep
import com.example.qahwamanager.ui.theme.BrandForest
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
    var addingStartPreset by rememberSaveable { mutableStateOf("07:00") }
    var addingEndPreset by rememberSaveable { mutableStateOf("14:00") }

    val fullDateFmt = remember {
        SimpleDateFormat("EEE, d MMM", Locale.getDefault()).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }
    val longDateFmt = remember {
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
            longDateFmt.format(Date(state.selectedDateUtcMillis))
        }
    }

    val coveredSlotsCount = remember(state.weekDays) {
        state.weekDays.sumOf { day ->
            val hasMorning = day.rotatingShifts.any { it.schedule.startTime < "13:00" }
            val hasAfternoon = day.rotatingShifts.any { it.schedule.startTime >= "13:00" }
            (if (hasMorning) 1 else 0) + (if (hasAfternoon) 1 else 0)
        }
    }
    val totalWeekSlots = (state.weekDays.size * 2).coerceAtLeast(14)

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
            startDateLabel = longDateFmt.format(Date(state.selectedDateUtcMillis)),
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
            initialStartTime = addingStartPreset,
            initialEndTime = addingEndPreset,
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
                // 1. Segmented Week / Day Pill Toggle + Today shortcut (Stitch Design)
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val capsuleBg = if (qColors.isDark) qColors.elevatedSurface else Color(0xFFE8E0D5)
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = capsuleBg,
                            modifier = Modifier.weight(1f),
                        ) {
                            Row(
                                modifier = Modifier.padding(4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                SegmentedPillItem(
                                    label = stringResource(R.string.week_view),
                                    selected = showWeekView,
                                    onClick = { showWeekView = true },
                                    modifier = Modifier.weight(1f),
                                )
                                SegmentedPillItem(
                                    label = stringResource(R.string.day_view),
                                    selected = !showWeekView,
                                    onClick = { showWeekView = false },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        Surface(
                            onClick = viewModel::selectToday,
                            shape = RoundedCornerShape(999.dp),
                            color = qColors.cardSurface,
                            border = BorderStroke(1.dp, qColors.divider),
                        ) {
                            Text(
                                text = stringResource(R.string.today),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = qColors.primaryAccent,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                            )
                        }
                    }
                }

                // 2. Dark Forest Week Command Card (Date selector + 7-day coverage dots + actions)
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        border = BorderStroke(1.dp, BrandCream.copy(alpha = 0.12f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(brush = qColors.heroBannerBrush)
                                .padding(16.dp),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                // Date Range Navigation Row
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Surface(
                                        onClick = { viewModel.shiftDays(-7) },
                                        shape = CircleShape,
                                        color = BrandCream.copy(alpha = 0.12f),
                                        modifier = Modifier.size(38.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                                contentDescription = null,
                                                tint = BrandCream,
                                                modifier = Modifier.size(22.dp),
                                            )
                                        }
                                    }

                                    Surface(
                                        onClick = { showDatePicker = true },
                                        shape = RoundedCornerShape(999.dp),
                                        color = BrandCream.copy(alpha = 0.12f),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.CalendarMonth,
                                                contentDescription = null,
                                                tint = BrandAmberGold,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Text(
                                                text = if (showWeekView) {
                                                    weekRangeTitle
                                                } else {
                                                    fullDateFmt.format(Date(state.selectedDateUtcMillis))
                                                },
                                                style = MaterialTheme.typography.titleSmall.copy(
                                                    fontFeatureSettings = "tnum",
                                                ),
                                                fontWeight = FontWeight.Bold,
                                                color = BrandCream,
                                            )
                                        }
                                    }

                                    Surface(
                                        onClick = { viewModel.shiftDays(7) },
                                        shape = CircleShape,
                                        color = BrandCream.copy(alpha = 0.12f),
                                        modifier = Modifier.size(38.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                                contentDescription = null,
                                                tint = BrandCream,
                                                modifier = Modifier.size(22.dp),
                                            )
                                        }
                                    }
                                }

                                // Compact 7-Day Coverage Dot Strip (Mon–Sun)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    state.weekDays.forEach { day ->
                                        val isHighlighted = if (showWeekView) {
                                            day.isToday
                                        } else {
                                            day.dateKey == state.selectedDateKey
                                        }
                                        val hasMorning = day.rotatingShifts.any { it.schedule.startTime < "13:00" }
                                        val hasAfternoon = day.rotatingShifts.any { it.schedule.startTime >= "13:00" }
                                        val pillBg = if (isHighlighted) BrandAmberGold else BrandCream.copy(alpha = 0.08f)
                                        val textColor = if (isHighlighted) BrandForestDeep else BrandCream
                                        val secondaryTextColor = if (isHighlighted) {
                                            BrandForestDeep.copy(alpha = 0.8f)
                                        } else {
                                            BrandCream.copy(alpha = 0.7f)
                                        }

                                        Surface(
                                            onClick = {
                                                viewModel.selectDateUtcMillis(day.dateUtcMillis)
                                                if (!showWeekView) return@Surface
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            color = pillBg,
                                            border = if (!isHighlighted && day.isToday) {
                                                BorderStroke(1.dp, BrandAmberGold)
                                            } else {
                                                null
                                            },
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(vertical = 8.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                Text(
                                                    text = dayOfWeekFmt.format(Date(day.dateUtcMillis)),
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    color = secondaryTextColor,
                                                    maxLines = 1,
                                                )
                                                Text(
                                                    text = dayNumFmt.format(Date(day.dateUtcMillis)),
                                                    style = MaterialTheme.typography.labelLarge.copy(
                                                        fontFeatureSettings = "tnum",
                                                    ),
                                                    fontWeight = FontWeight.Bold,
                                                    color = textColor,
                                                )
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    CoverageDot(
                                                        covered = hasMorning,
                                                        filledColor = if (isHighlighted) BrandForestDeep else BrandAmberGold,
                                                        outlineColor = secondaryTextColor.copy(alpha = 0.5f),
                                                    )
                                                    CoverageDot(
                                                        covered = hasAfternoon,
                                                        filledColor = if (isHighlighted) BrandForestDeep else Color(0xFF4ADE80),
                                                        outlineColor = secondaryTextColor.copy(alpha = 0.5f),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // Action Pill Row: + Assign Shift (Gold) & Auto-Fill Rotation (Outline)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Surface(
                                        onClick = {
                                            gate.require {
                                                addingStartPreset = "07:00"
                                                addingEndPreset = "14:00"
                                                addingForDateKey = state.selectedDateKey
                                            }
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        color = BrandAmberGold,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(46.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp),
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Add,
                                                contentDescription = null,
                                                tint = BrandForestDeep,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(Modifier.size(6.dp))
                                            Text(
                                                text = stringResource(R.string.add_shift_schedule),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = BrandForestDeep,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }

                                    Surface(
                                        onClick = { gate.require { showAutoFillDialog = true } },
                                        shape = RoundedCornerShape(999.dp),
                                        color = BrandCream.copy(alpha = 0.10f),
                                        border = BorderStroke(1.dp, BrandCream.copy(alpha = 0.35f)),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(46.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp),
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Autorenew,
                                                contentDescription = null,
                                                tint = BrandAmberGold,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(Modifier.size(6.dp))
                                            Text(
                                                text = stringResource(R.string.auto_fill_rotation),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = BrandCream,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (showWeekView) {
                    // 3. WHOLE-WEEK 2-COLUMN ROTATION MATRIX (Mon–Sun)
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            QahwaSectionHeader(title = stringResource(R.string.week_calendar_title))
                            Text(
                                text = stringResource(R.string.week_coverage_summary, coveredSlotsCount, totalWeekSlots),
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.SemiBold,
                                color = qColors.textSecondary,
                            )
                        }
                    }
                    items(state.weekDays, key = { it.dateKey }) { day ->
                        WeekDayCalendarCard(
                            day = day,
                            dateLabel = fullDateFmt.format(Date(day.dateUtcMillis)),
                            onAddSlot = { startPreset, endPreset ->
                                gate.require {
                                    viewModel.selectDateUtcMillis(day.dateUtcMillis)
                                    addingStartPreset = startPreset
                                    addingEndPreset = endPreset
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

                // 4. Fixed Daily Recurring Shifts (Security, Cleaning — always visible!)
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
private fun SegmentedPillItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val qColors = QahwaTheme.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (selected) BrandForest else Color.Transparent,
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier.padding(vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) Color.White else qColors.textSecondary,
            )
        }
    }
}

@Composable
private fun CoverageDot(
    covered: Boolean,
    filledColor: Color,
    outlineColor: Color,
) {
    Box(
        modifier = Modifier
            .size(6.dp)
            .clip(CircleShape)
            .then(
                if (covered) {
                    Modifier.background(filledColor)
                } else {
                    Modifier.background(outlineColor.copy(alpha = 0.25f))
                },
            ),
    )
}

@Composable
private fun WeekDayCalendarCard(
    day: WeekDaySchedule,
    dateLabel: String,
    onAddSlot: (startPreset: String, endPreset: String) -> Unit,
    onEditShift: (ShiftScheduleWithStaff) -> Unit,
    onSelectDay: () -> Unit,
) {
    val qColors = QahwaTheme.colors
    val morningShift = day.rotatingShifts.firstOrNull { it.schedule.startTime < "13:00" }
    val afternoonShift = day.rotatingShifts.firstOrNull { it.schedule.startTime >= "13:00" }
    val extraShifts = day.rotatingShifts.filter { it.schedule.id != morningShift?.schedule?.id && it.schedule.id != afternoonShift?.schedule?.id }
    val openCount = (if (morningShift == null) 1 else 0) + (if (afternoonShift == null) 1 else 0)

    Surface(
        onClick = onSelectDay,
        shape = RoundedCornerShape(18.dp),
        color = qColors.cardSurface,
        border = BorderStroke(
            width = if (day.isToday) 1.5.dp else 1.dp,
            color = if (day.isToday) BrandAmberGold else qColors.divider,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Card Header: Date + TODAY / Open Slot badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = qColors.textPrimary,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (openCount > 0 && !day.isToday) {
                        Text(
                            text = stringResource(R.string.open_slots_count, openCount),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (qColors.isDark) BrandAmberGold else Color(0xFF9A5B25),
                        )
                    }
                    if (day.isToday) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = BrandAmberGold,
                        ) {
                            Text(
                                text = stringResource(R.string.today).uppercase(LocalConfiguration.current.locales[0]),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                fontWeight = FontWeight.ExtraBold,
                                color = BrandForestDeep,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }

            // 2-Column Side-by-Side Split: Morning (Left) | Afternoon (Right)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ShiftSlotTile(
                    shift = morningShift,
                    isMorning = true,
                    defaultHours = "07:00–14:00",
                    onEdit = { morningShift?.let(onEditShift) },
                    onAssignEmpty = { onAddSlot("07:00", "14:00") },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                ShiftSlotTile(
                    shift = afternoonShift,
                    isMorning = false,
                    defaultHours = "14:00–22:00",
                    onEdit = { afternoonShift?.let(onEditShift) },
                    onAssignEmpty = { onAddSlot("14:00", "22:00") },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }

            // Any additional shifts on the same day render cleanly underneath
            if (extraShifts.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    extraShifts.forEach { extra ->
                        ShiftSlotTile(
                            shift = extra,
                            isMorning = extra.schedule.startTime < "13:00",
                            defaultHours = "${extra.schedule.startTime}–${extra.schedule.endTime}",
                            onEdit = { onEditShift(extra) },
                            onAssignEmpty = {},
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShiftSlotTile(
    shift: ShiftScheduleWithStaff?,
    isMorning: Boolean,
    defaultHours: String,
    onEdit: () -> Unit,
    onAssignEmpty: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val qColors = QahwaTheme.colors
    val tileBg = when {
        shift == null -> qColors.background
        isMorning && !qColors.isDark -> Color(0xFFFFF7EC)
        isMorning && qColors.isDark -> Color(0xFF2B2319)
        !isMorning && !qColors.isDark -> Color(0xFFEDF5F0)
        else -> Color(0xFF172921)
    }
    val tileBorder = when {
        shift == null -> BorderStroke(1.dp, qColors.divider)
        isMorning -> BorderStroke(1.dp, BrandAmberGold.copy(alpha = if (qColors.isDark) 0.35f else 0.45f))
        else -> BorderStroke(1.dp, BrandForestLight.copy(alpha = if (qColors.isDark) 0.35f else 0.3f))
    }
    val slotIcon = if (isMorning) Icons.Default.WbSunny else Icons.Default.NightsStay
    val slotIconTint = if (isMorning) {
        if (qColors.isDark) BrandAmberGold else Color(0xFFC27A34)
    } else {
        if (qColors.isDark) BrandForestLight else BrandForest
    }

    if (shift == null) {
        Surface(
            onClick = onAssignEmpty,
            shape = RoundedCornerShape(14.dp),
            color = tileBg,
            border = tileBorder,
            modifier = modifier,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 11.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = slotIcon,
                        contentDescription = null,
                        tint = qColors.textSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = defaultHours,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = qColors.textSecondary,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.AddCircleOutline,
                        contentDescription = null,
                        tint = qColors.primaryAccent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.assign_slot_cta),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = qColors.primaryAccent,
                    )
                }
            }
        }
        return
    }

    val initials = remember(shift.staffName) {
        val clean = shift.staffName.trim()
        val parts = clean.split(Regex("\\s+")).filter { it.isNotEmpty() }
        when {
            parts.size >= 2 -> "${parts[0].first()}${parts[1].first()}".uppercase(Locale.getDefault())
            clean.length >= 2 -> clean.take(2).uppercase(Locale.getDefault())
            clean.isNotEmpty() -> clean.uppercase(Locale.getDefault())
            else -> "?"
        }
    }

    Surface(
        onClick = onEdit,
        shape = RoundedCornerShape(14.dp),
        color = tileBg,
        border = tileBorder,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = slotIcon,
                        contentDescription = null,
                        tint = slotIconTint,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "${shift.schedule.startTime}–${shift.schedule.endTime}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = qColors.textSecondary,
                    )
                }
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = stringResource(R.string.edit_shift_schedule),
                    tint = qColors.textSecondary.copy(alpha = 0.7f),
                    modifier = Modifier.size(13.dp),
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (isMorning) BrandAmberGold else BrandForest),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = initials,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        fontWeight = FontWeight.ExtraBold,
                        color = if (isMorning) BrandForestDeep else Color.White,
                    )
                }
                Text(
                    text = shift.staffName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = qColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (shift.schedule.note.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = BrandAmberGold.copy(alpha = 0.22f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.SwapHoriz,
                            contentDescription = null,
                            tint = if (qColors.isDark) BrandAmberGold else Color(0xFF8C5319),
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = shift.schedule.note,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = if (qColors.isDark) BrandAmberGold else Color(0xFF8C5319),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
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
    val roleIcon = when (entry.staffRole) {
        StaffRole.SECURITY -> Icons.Default.NightsStay
        StaffRole.CLEANING -> Icons.Default.CleaningServices
        else -> if (isFixed) Icons.Default.Repeat else Icons.Default.Schedule
    }
    val badgeBg = when (entry.staffRole) {
        StaffRole.SECURITY -> BrandForestDeep
        StaffRole.CLEANING -> if (qColors.isDark) Color(0xFF1A3327) else Color(0xFFEDF5F0)
        else -> qColors.primaryAccent.copy(alpha = 0.14f)
    }
    val badgeTint = when (entry.staffRole) {
        StaffRole.SECURITY -> BrandAmberGold
        StaffRole.CLEANING -> if (qColors.isDark) BrandForestLight else BrandForest
        else -> qColors.primaryAccent
    }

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
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(badgeBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = roleIcon,
                        contentDescription = null,
                        tint = badgeTint,
                        modifier = Modifier.size(20.dp),
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${roleLabel(entry.staffRole)} · ${entry.staffName}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = qColors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (isFixed) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (qColors.isDark) qColors.elevatedSurface else Color(0xFFF3EBE2),
                            ) {
                                Text(
                                    text = stringResource(R.string.fixed_daily_badge),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.SemiBold,
                                    color = qColors.textSecondary,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    if (entry.schedule.note.isNotBlank()) {
                        Text(
                            text = entry.schedule.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = qColors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = qColors.background,
                    border = BorderStroke(1.dp, qColors.divider),
                ) {
                    Text(
                        text = "${entry.schedule.startTime} – ${entry.schedule.endTime}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = qColors.textPrimary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
                if (canManage) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.delete),
                            tint = qColors.error,
                            modifier = Modifier.size(18.dp),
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
    initialStartTime: String = "07:00",
    initialEndTime: String = "14:00",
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
    var startTime by rememberSaveable(existing?.schedule?.id, initialStartTime) {
        mutableStateOf(existing?.schedule?.startTime ?: initialStartTime)
    }
    var endTime by rememberSaveable(existing?.schedule?.id, initialEndTime) {
        mutableStateOf(existing?.schedule?.endTime ?: initialEndTime)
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
