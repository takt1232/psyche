package com.psyche.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.psyche.app.ui.ActivityViewMode
import com.psyche.app.ui.theme.LocalPsychePalette
import com.psyche.app.ui.theme.PassType
import com.psyche.app.util.ActivityRow
import com.psyche.app.util.CalendarMath
import com.psyche.app.util.Formats
import com.psyche.app.util.Money
import java.time.LocalDate
import java.time.YearMonth

/**
 * The two-state control that swaps the activity table for a month grid. The
 * selected segment fills amber, matching the filter chips.
 */
@Composable
fun ActivityViewToggle(
    mode: ActivityViewMode,
    onChange: (ActivityViewMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPsychePalette.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = Color.Transparent,
        border = BorderStroke(1.dp, palette.panelLine),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ViewModeSegment(
                text = "LIST",
                spokenLabel = "List view",
                selected = mode == ActivityViewMode.LIST,
                onClick = { onChange(ActivityViewMode.LIST) },
            )
            ViewModeSegment(
                text = "CALENDAR",
                spokenLabel = "Calendar view",
                selected = mode == ActivityViewMode.CALENDAR,
                onClick = { onChange(ActivityViewMode.CALENDAR) },
            )
        }
    }
}

@Composable
private fun ViewModeSegment(
    text: String,
    spokenLabel: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalPsychePalette.current
    Box(
        modifier = Modifier
            .height(38.dp)
            .background(if (selected) palette.alert else Color.Transparent)
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick,
            )
            .semantics { contentDescription = spokenLabel }
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = PassType.monoMicro.copy(
                fontSize = 8.sp,
                letterSpacing = 0.8.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = if (selected) palette.onAlert else palette.muted,
            maxLines = 1,
        )
    }
}

/**
 * A flat month grid. Each in-month day shows its date and daily spending, with
 * a marker when the day has any entries. The selected day fills amber; today
 * keeps an amber outline until it is selected.
 */
@Composable
fun ActivityCalendar(
    month: YearMonth,
    rows: List<ActivityRow>,
    today: LocalDate,
    selectedDate: LocalDate,
    onSelectDate: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPsychePalette.current
    val byDate = remember(rows) { CalendarMath.activityByDate(rows) }
    val cells = remember(month) { CalendarMath.monthCells(month) }
    val labels = remember { CalendarMath.weekdayLabels() }
    val litDate = remember(rows) {
        rows.firstOrNull { it.entry.needsAttention }?.let {
            CalendarMath.dateOf(it.entry.occurredAt)
        }
    }
    Column(modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth()) {
            labels.forEach { label ->
                Text(
                    text = label,
                    style = PassType.monoMicro.copy(fontSize = 7.sp, letterSpacing = 1.sp),
                    color = palette.faint,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 6.dp),
                )
            }
        }
        Hairline(color = palette.boardLine)
        cells.chunked(7).forEach { week ->
            Row(modifier = Modifier.fillMaxWidth()) {
                week.forEach { date ->
                    if (date == null) {
                        Spacer(
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp),
                        )
                    } else {
                        CalendarDayCell(
                            date = date,
                            rows = byDate[date].orEmpty(),
                            selected = date == selectedDate,
                            today = today,
                            lit = date == litDate,
                            onClick = { onSelectDate(date) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            Hairline(color = palette.boardLine)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MonoText(
                text = "DAILY SPENT",
                color = palette.faint,
                style = PassType.monoMicro.copy(fontSize = 7.sp, letterSpacing = 0.6.sp),
            )
            Spacer(Modifier.weight(1f))
            MonoText(
                text = "TAP A DAY",
                color = palette.faint,
                style = PassType.monoMicro.copy(fontSize = 7.sp, letterSpacing = 0.6.sp),
            )
        }
    }
}

@Composable
private fun CalendarDayCell(
    date: LocalDate,
    rows: List<ActivityRow>,
    selected: Boolean,
    today: LocalDate,
    lit: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPsychePalette.current
    val spent = remember(rows) { CalendarMath.daySpentCents(rows) }
    val income = remember(rows) { CalendarMath.dayIncomeCents(rows) }
    val amount = when {
        spent > 0 -> gridAmount(spent)
        income > 0 -> "+${gridAmount(income)}"
        else -> null
    }
    val future = date.isAfter(today)
    val foreground = when {
        selected -> palette.onAlert
        date == today -> palette.accentText
        future -> palette.faint
        else -> palette.onGround
    }
    val secondary = when {
        selected -> palette.onAlert.copy(alpha = 0.72f)
        future -> palette.faint
        else -> palette.muted
    }
    val dotColor = when {
        rows.isEmpty() -> Color.Transparent
        selected -> palette.onAlert
        lit -> palette.alert
        else -> palette.faint
    }
    val description = buildString {
        append(Formats.fullDate(date))
        when {
            spent > 0 -> append(". Spent ${Money.formatPeso(spent)}")
            income > 0 -> append(". Income ${Money.formatPeso(income)}")
        }
        append(
            if (rows.isEmpty()) {
                ". No entries"
            } else {
                ". ${Formats.entryCount(rows.size)}"
            },
        )
        if (date == today) append(". Today")
    }
    Column(
        modifier = modifier
            .height(52.dp)
            .background(if (selected) palette.alert else Color.Transparent)
            .then(
                if (date == today && !selected) {
                    Modifier.border(1.dp, palette.accentText.copy(alpha = 0.55f))
                } else {
                    Modifier
                },
            )
            .selectable(
                selected = selected,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = description }
            .padding(horizontal = 5.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = date.dayOfMonth.toString(),
                style = PassType.monoDataSmall.copy(
                    fontSize = 9.sp,
                    fontWeight = if (selected || date == today) {
                        FontWeight.Bold
                    } else {
                        FontWeight.Normal
                    },
                ),
                color = foreground,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            if (rows.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(if (lit) 5.dp else 4.dp)
                        .background(dotColor, CircleShape),
                )
            }
        }
        if (amount != null) {
            Text(
                text = amount,
                style = PassType.monoMicro.copy(fontSize = 7.sp, letterSpacing = 0.sp),
                color = when {
                    selected -> palette.onAlert
                    spent == 0L -> palette.accentText
                    else -> secondary
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Spacer(Modifier.height(9.dp))
        }
    }
}

@Composable
fun ActivityDayEmptyNote(
    date: LocalDate,
    today: LocalDate,
    onLogExpense: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPsychePalette.current
    val label = when (date) {
        today -> "TODAY"
        today.minusDays(1) -> "YESTERDAY"
        else -> Formats.weekdayDate(date)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MonoText(
            text = "$label \u00B7 NO ENTRIES",
            color = palette.faint,
            style = PassType.monoMicro.copy(fontSize = 7.sp, letterSpacing = 0.8.sp),
            modifier = Modifier.weight(1f),
        )
        if (onLogExpense != null) {
            Text(
                text = "LOG EXPENSE",
                style = PassType.monoMicro.copy(fontSize = 7.sp, letterSpacing = 0.8.sp),
                color = palette.muted,
                modifier = Modifier
                    .clickable(role = Role.Button, onClick = onLogExpense)
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 4.dp, vertical = 8.dp),
            )
        }
    }
    Hairline(color = palette.boardLine)
}

/**
 * Grid amounts drop centavos above ₱1,000 and omit the peso sign so a day cell
 * stays readable at phone width. The selected day below shows exact amounts.
 */
private fun gridAmount(cents: Long): String {
    val trimmed = if (cents >= 100_000) (cents / 100) * 100 else cents
    return Money.formatPeso(trimmed, showSymbol = false)
}
