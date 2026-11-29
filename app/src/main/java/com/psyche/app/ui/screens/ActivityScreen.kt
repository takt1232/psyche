package com.psyche.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.psyche.app.data.TransactionType
import com.psyche.app.ui.ActivityMonthView
import com.psyche.app.ui.ActivityViewMode
import com.psyche.app.ui.FinanceUiState
import com.psyche.app.ui.components.ActivityBoardRow
import com.psyche.app.ui.components.ActivityCalendar
import com.psyche.app.ui.components.ActivityDayEmptyNote
import com.psyche.app.ui.components.ActivityDayHeader
import com.psyche.app.ui.components.ActivityViewToggle
import com.psyche.app.ui.components.AppTopBar
import com.psyche.app.ui.components.BoardColumnHeader
import com.psyche.app.ui.components.ChoiceChip
import com.psyche.app.ui.components.EmptyPanel
import com.psyche.app.ui.components.Hairline
import com.psyche.app.ui.components.MonoText
import com.psyche.app.ui.components.MonthSwitcher
import com.psyche.app.ui.components.ScreenTitle
import com.psyche.app.ui.components.StatCell
import com.psyche.app.ui.components.groupByLocalDate
import com.psyche.app.ui.theme.LocalPsychePalette
import com.psyche.app.ui.theme.PassType
import com.psyche.app.util.ActivityRow
import com.psyche.app.util.CalendarMath
import com.psyche.app.util.Formats
import com.psyche.app.util.Money
import com.psyche.app.util.PositionSummary
import java.time.LocalDate
import java.time.YearMonth

private enum class ActivityFilter(val label: String) {
    ALL("All"),
    EXPENSE("Expenses"),
    INCOME("Income"),
    TRANSFER("Transfers"),
}

@Composable
fun ActivityScreen(
    state: FinanceUiState,
    onOpenEntry: (ActivityRow) -> Unit,
    onSettings: () -> Unit,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onResetMonth: () -> Unit,
    onCapture: () -> Unit,
    viewMode: ActivityViewMode,
    onViewModeChange: (ActivityViewMode) -> Unit,
) {
    val palette = LocalPsychePalette.current
    val view = state.activity
    val month = view?.month ?: state.activityMonth
    val allRows = view?.rows.orEmpty()
    val byDate = remember(allRows) { CalendarMath.activityByDate(allRows) }
    var selectedEpochDay by rememberSaveable(month.toString()) { mutableStateOf<Long?>(null) }
    val defaultDate = remember(allRows, state.today, month) {
        CalendarMath.defaultSelectedDate(allRows, month, state.today)
    }
    val selectedDate = selectedEpochDay
        ?.let(LocalDate::ofEpochDay)
        ?.takeIf { YearMonth.from(it) == month }
        ?: defaultDate
    val selectedRows = byDate[selectedDate].orEmpty()
    var filterName by rememberSaveable { mutableStateOf(ActivityFilter.ALL.name) }
    val filter = ActivityFilter.valueOf(filterName)
    val filtered = allRows.filter { row ->
        when (filter) {
            ActivityFilter.ALL -> true
            ActivityFilter.EXPENSE -> row.entry.type == TransactionType.EXPENSE
            ActivityFilter.INCOME -> row.entry.type == TransactionType.INCOME
            ActivityFilter.TRANSFER -> row.entry.type == TransactionType.TRANSFER
        }
    }
    val subtitle = "NET ${Money.formatPeso(state.position.netCents)}"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.ground),
    ) {
        AppTopBar(subtitle = subtitle, onSettings = onSettings)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 108.dp),
        ) {
            item {
                ScreenTitle(
                    eyebrow = "The record",
                    title = "ACTIVITY",
                    trailing = {
                        view?.let {
                            Text(
                                text = Formats.entryCount(it.summary.entryCount),
                                style = PassType.monoMicro.copy(letterSpacing = 0.9.sp),
                                color = palette.faint,
                            )
                        }
                    },
                )
                Spacer(Modifier.height(12.dp))
                MonthSwitcher(
                    month = view?.month ?: state.activityMonth,
                    isCurrent = view?.summary?.isCurrentMonth == true,
                    onPrevious = onPreviousMonth,
                    onNext = onNextMonth,
                    onReset = onResetMonth,
                )
                Spacer(Modifier.height(14.dp))
            }
            item {
                if (view != null) {
                    ActivitySummary(view = view, position = state.position)
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (viewMode == ActivityViewMode.LIST) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ActivityFilter.entries.forEach { option ->
                                ChoiceChip(
                                    label = option.label,
                                    selected = option == filter,
                                    onClick = { filterName = option.name },
                                )
                            }
                        }
                    } else {
                        MonoText(
                            text = "MONTH AT A GLANCE",
                            color = palette.faint,
                            style = PassType.monoMicro.copy(letterSpacing = 0.9.sp),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    ActivityViewToggle(
                        mode = viewMode,
                        onChange = onViewModeChange,
                    )
                }
                Spacer(Modifier.height(16.dp))
                if (viewMode == ActivityViewMode.LIST) {
                    BoardColumnHeader()
                    Hairline(color = palette.boardLine)
                }
            }
            if (viewMode == ActivityViewMode.CALENDAR) {
                item {
                    ActivityCalendar(
                        month = month,
                        rows = allRows,
                        today = state.today,
                        selectedDate = selectedDate,
                        onSelectDate = { selectedEpochDay = it.toEpochDay() },
                    )
                    Spacer(Modifier.height(10.dp))
                    if (allRows.isEmpty()) {
                        EmptyPanel(
                            title = "This month is quiet",
                            body = "Log an expense or income and it joins the calendar, with each day's spending on the grid.",
                            actionLabel = "Log expense",
                            onAction = onCapture,
                        )
                    } else if (selectedRows.isEmpty()) {
                        ActivityDayEmptyNote(
                            date = selectedDate,
                            today = state.today,
                            onLogExpense = onCapture,
                        )
                    } else {
                        ActivityDayHeader(
                            date = selectedDate,
                            today = state.today,
                            daySpentCents = CalendarMath.daySpentCents(selectedRows),
                        )
                        BoardColumnHeader()
                        Hairline(color = palette.boardLine)
                    }
                }
                if (allRows.isNotEmpty() && selectedRows.isNotEmpty()) {
                    items(
                        selectedRows.size,
                        key = { index -> "calendar-entry-${selectedRows[index].entry.id}" },
                    ) { index ->
                        val row = selectedRows[index]
                        ActivityBoardRow(
                            row = row,
                            today = state.today,
                            onClick = { onOpenEntry(row) },
                        )
                    }
                }
            } else if (filtered.isEmpty()) {
                item {
                    Spacer(Modifier.height(18.dp))
                    EmptyPanel(
                        title = when {
                            allRows.isEmpty() -> "This month is quiet"
                            filter != ActivityFilter.ALL -> "Nothing matches this filter"
                            else -> "No activity"
                        },
                        body = when {
                            allRows.isEmpty() ->
                                "Log an expense or income and it joins the board here, with the running net after each row."
                            filter != ActivityFilter.ALL ->
                                "Switch back to All to see the rest of the month."
                            else -> "No entries in this month."
                        },
                        actionLabel = if (allRows.isNotEmpty() && filter != ActivityFilter.ALL) {
                            "Show all"
                        } else {
                            "Log expense"
                        },
                        onAction = {
                            if (allRows.isNotEmpty() && filter != ActivityFilter.ALL) {
                                filterName = ActivityFilter.ALL.name
                            } else {
                                onCapture()
                            }
                        },
                    )
                }
            } else {
                filtered.groupByLocalDate().forEach { (date, rows) ->
                    item(key = "day-$date") {
                        ActivityDayHeader(
                            date = date,
                            today = state.today,
                            daySpentCents = CalendarMath.daySpentCents(rows),
                        )
                    }
                    items(rows.size, key = { index -> "entry-${rows[index].entry.id}" }) { index ->
                        val row = rows[index]
                        ActivityBoardRow(
                            row = row,
                            today = state.today,
                            onClick = { onOpenEntry(row) },
                        )
                    }
                }
            }
            item {
                Spacer(Modifier.height(28.dp))
                MonoText(
                    text = "RUNNING NET IS THE SAME ACTIVE-ACCOUNT POSITION AS THE PASS. CARD AND DEBT PRINCIPAL PAYMENTS, TRANSFERS, AND GOAL CONTRIBUTIONS DO NOT CHANGE IT; INTEREST AND BALANCE ADJUSTMENTS DO.",
                    color = palette.faint,
                    style = PassType.monoMicro.copy(fontSize = 7.sp, letterSpacing = 0.5.sp),
                    maxLines = 3,
                )
            }
        }
    }
}

@Composable
private fun ActivitySummary(
    view: ActivityMonthView,
    position: PositionSummary,
) {
    val palette = LocalPsychePalette.current
    val summary = view.summary
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = palette.boardRow,
        border = BorderStroke(1.dp, palette.boardLine),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                StatCell(
                    label = "SPENT",
                    value = Money.formatPeso(summary.spentCents),
                    modifier = Modifier.weight(1f),
                )
                Divider()
                StatCell(
                    label = "INCOME",
                    value = Money.formatPeso(summary.incomeCents),
                    modifier = Modifier.weight(1f),
                )
                Divider()
                StatCell(
                    label = "NET CHANGE",
                    value = Money.formatPeso(summary.changeCents),
                    valueColor = if (summary.isNegativeChange) palette.danger else palette.onGround,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            Hairline(color = palette.boardLine)
            Spacer(Modifier.height(10.dp))
            if (summary.adjustmentsCents != 0L) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MonoText(
                        text = "BALANCE ADJUSTMENTS",
                        color = palette.faint,
                        style = PassType.monoMicro.copy(fontSize = 7.sp),
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = Money.formatPeso(summary.adjustmentsCents, showPlus = true),
                        style = PassType.monoDataSmall.copy(fontSize = 8.sp),
                        color = if (summary.adjustmentsCents < 0) palette.danger else palette.accentText,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
            Row {
                MonoText(
                    text = "NET NOW ${Money.formatPeso(position.netCents)}",
                    color = if (position.isNegative) palette.danger else palette.muted,
                    style = PassType.monoMicro.copy(fontSize = 7.sp),
                )
                Spacer(Modifier.weight(1f))
                MonoText(
                    text = "OWED ${Money.formatPeso(position.owedCents)}",
                    color = palette.faint,
                    style = PassType.monoMicro.copy(fontSize = 7.sp),
                )
            }
            Spacer(Modifier.height(4.dp))
            Row {
                MonoText(
                    text = if (summary.updatedAt != null) {
                        "LAST ROW ${Formats.time(summary.updatedAt)}"
                    } else {
                        "NO ROWS"
                    },
                    color = palette.faint,
                    style = PassType.monoMicro.copy(fontSize = 7.sp),
                )
                Spacer(Modifier.weight(1f))
                MonoText(
                    text = "${Formats.monthYear(summary.month)}",
                    color = palette.faint,
                    style = PassType.monoMicro.copy(fontSize = 7.sp),
                )
            }
        }
    }
}

@Composable
private fun Divider() {
    val palette = LocalPsychePalette.current
    Box(
        modifier = Modifier
            .height(30.dp)
            .width(1.dp)
            .background(palette.boardLine),
    )
}
