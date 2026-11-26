package com.psyche.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.psyche.app.data.WorkEntry
import com.psyche.app.data.WorkPayout
import com.psyche.app.ui.FinanceUiState
import com.psyche.app.ui.components.AppTopBar
import com.psyche.app.ui.components.EmptyPanel
import com.psyche.app.ui.components.Hairline
import com.psyche.app.ui.components.MonoText
import com.psyche.app.ui.components.MonthSwitcher
import com.psyche.app.ui.components.PrimaryAction
import com.psyche.app.ui.components.ScreenTitle
import com.psyche.app.ui.components.SectionHeading
import com.psyche.app.ui.components.StatCell
import com.psyche.app.ui.components.Stamp
import com.psyche.app.ui.theme.LocalPsychePalette
import com.psyche.app.ui.theme.PassType
import com.psyche.app.util.Formats
import com.psyche.app.util.Money
import com.psyche.app.util.WorkMath
import java.util.Locale

@Composable
fun DtrScreen(
    state: FinanceUiState,
    onSettings: () -> Unit,
    onAddEntry: () -> Unit,
    onOpenEntry: (WorkEntry) -> Unit,
    onReceiveSalary: () -> Unit,
    onUndoPayout: (WorkPayout) -> Unit,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onResetMonth: () -> Unit,
) {
    val palette = LocalPsychePalette.current
    val summary = state.workSummary
        ?: WorkMath.summarizeMonth(state.snapshot.workEntries, state.workMonth)
    val unpaid = state.workUnpaid
    var undoingPayout by remember { mutableStateOf<WorkPayout?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.ground),
    ) {
        AppTopBar(
            subtitle = "UNPAID ${Money.formatPeso(unpaid.totalCents)}",
            onSettings = onSettings,
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 108.dp),
        ) {
            item {
                ScreenTitle(eyebrow = "The work log", title = "DTR")
                Spacer(Modifier.height(12.dp))
                MonthSwitcher(
                    month = state.workMonth,
                    isCurrent = state.workMonth == java.time.YearMonth.from(state.today),
                    onPrevious = onPreviousMonth,
                    onNext = onNextMonth,
                    onReset = onResetMonth,
                )
                Spacer(Modifier.height(14.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = palette.boardRow,
                    border = BorderStroke(1.dp, palette.boardLine),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        StatCell(
                            label = "EARNED",
                            value = Money.formatPeso(summary.earnedCents),
                            valueColor = palette.onGround,
                            valueStyle = PassType.monoData.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        StatCell(
                            label = "HOURS",
                            value = Formats.decimalHours(summary.durationMinutes),
                            valueColor = palette.onGround,
                            valueStyle = PassType.monoData.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        StatCell(
                            label = "UNPAID",
                            value = Money.formatPeso(unpaid.totalCents),
                            valueColor = if (unpaid.totalCents > 0) {
                                palette.accentText
                            } else {
                                palette.onGround
                            },
                            valueStyle = PassType.monoData.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                MonoText(
                    text = "DAY RATE \u00F7 STANDARD DAY = HOURLY. EACH SHIFT IS PRORATED.",
                    color = palette.faint,
                    style = PassType.monoMicro.copy(fontSize = 7.sp),
                    maxLines = 2,
                )
                Spacer(Modifier.height(14.dp))
                if (unpaid.entryCount > 0 && unpaid.totalCents > 0) {
                    PrimaryAction(
                        text = "Receive salary \u00B7 ${Money.formatPeso(unpaid.totalCents)}",
                        onClick = onReceiveSalary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    MonoText(
                        text = "${unpaid.entryCount} UNPAID " +
                            if (unpaid.entryCount == 1) "ENTRY" else "ENTRIES",
                        color = palette.faint,
                        style = PassType.monoMicro.copy(fontSize = 7.sp),
                    )
                }
                Spacer(Modifier.height(22.dp))
            }

            if (summary.days.isEmpty()) {
                item {
                    EmptyPanel(
                        title = "No work logged this month",
                        body = "Add a shift with a start and end time. Enter the client's day rate and the app derives the hourly rate and the pay for the hours you worked.",
                        actionLabel = "Add work entry",
                        onAction = onAddEntry,
                        eyebrow = "NO DTR ENTRIES",
                    )
                }
            } else {
                items(
                    count = summary.days.size,
                    key = { index -> "work-day-${summary.days[index].date}" },
                ) { index ->
                    val day = summary.days[index]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = Formats.weekdayDate(day.date),
                                style = PassType.sectionTitle,
                                color = palette.onGround,
                            )
                            MonoText(
                                text = "${day.entries.size} " +
                                    if (day.entries.size == 1) "ENTRY" else "ENTRIES",
                                color = palette.faint,
                                style = PassType.monoMicro.copy(fontSize = 7.sp),
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = Money.formatPeso(day.earnedCents),
                                style = PassType.monoData.copy(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = palette.onGround,
                            )
                            MonoText(
                                text = Formats.duration(day.durationMinutes),
                                color = palette.faint,
                                style = PassType.monoMicro.copy(fontSize = 7.sp),
                            )
                        }
                    }
                    day.entries.forEach { entry ->
                        WorkEntryRow(
                            entry = entry,
                            onClick = { onOpenEntry(entry) },
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                }
            }

            if (state.workPayouts.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(4.dp))
                    SectionHeading(title = "Salary received")
                    Spacer(Modifier.height(8.dp))
                }
                items(
                    count = state.workPayouts.size,
                    key = { index -> "work-payout-${state.workPayouts[index].id}" },
                ) { index ->
                    val payout = state.workPayouts[index]
                    PayoutRow(
                        payout = payout,
                        accountName = state.snapshot.accounts
                            .firstOrNull { it.id == payout.accountId }
                            ?.name
                            ?: "Account archived",
                        entryCount = WorkMath.entriesForPayout(
                            state.snapshot.workEntries,
                            payout.id,
                        ).size,
                        onUndo = { undoingPayout = payout },
                    )
                }
            }
        }
    }

    val pending = undoingPayout
    if (pending != null) {
        AlertDialog(
            onDismissRequest = { undoingPayout = null },
            containerColor = palette.panel,
            titleContentColor = palette.onPanel,
            textContentColor = palette.muted,
            title = { Text("Reverse salary receipt?") },
            text = {
                Text(
                    "This removes the ${Money.formatPeso(pending.totalCents)} income entry " +
                        "from Finance and marks its work entries unpaid again.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUndoPayout(pending)
                        undoingPayout = null
                    },
                ) {
                    Text(
                        text = "REVERSE",
                        style = PassType.monoLabel,
                        color = palette.danger,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { undoingPayout = null }) {
                    Text(
                        text = "KEEP",
                        style = PassType.monoLabel,
                        color = palette.onPanel,
                    )
                }
            },
        )
    }
}

@Composable
private fun WorkEntryRow(
    entry: WorkEntry,
    onClick: () -> Unit,
) {
    val palette = LocalPsychePalette.current
    val minutes = WorkMath.durationMinutes(entry)
    val hourly = WorkMath.hourlyRateCents(entry.dayRateCents, entry.dayMinutes)
    val meta = listOfNotNull(
        entry.client.takeIf { it.isNotBlank() },
        "${Money.formatPeso(entry.dayRateCents)} / ${Formats.duration(entry.dayMinutes)} DAY",
        "${Money.formatPeso(hourly)}/HR",
    ).joinToString(" \u00B7 ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            MonoText(
                text = Formats.timeRange(entry.startAt, entry.endAt),
                color = palette.accentText,
                style = PassType.monoDataSmall.copy(fontSize = 10.sp),
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = entry.task,
                style = MaterialTheme.typography.titleSmall,
                color = palette.onGround,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            MonoText(
                text = meta.uppercase(Locale.US),
                color = palette.faint,
                style = PassType.monoMicro.copy(fontSize = 7.sp),
                maxLines = 2,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = Money.formatPeso(WorkMath.earnedCents(entry)),
                style = PassType.monoData.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = palette.onGround,
                maxLines = 1,
            )
            Spacer(Modifier.height(4.dp))
            if (entry.isPaid) {
                Stamp(
                    text = "Paid",
                    color = palette.accentText,
                    borderColor = palette.accentText.copy(alpha = 0.55f),
                )
            } else {
                MonoText(
                    text = Formats.duration(minutes),
                    color = palette.faint,
                    style = PassType.monoMicro.copy(fontSize = 7.sp),
                )
            }
        }
    }
    Hairline(color = palette.boardLine)
}

@Composable
private fun PayoutRow(
    payout: WorkPayout,
    accountName: String,
    entryCount: Int,
    onUndo: () -> Unit,
) {
    val palette = LocalPsychePalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = Money.formatPeso(payout.totalCents),
                style = PassType.monoData.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = palette.onGround,
            )
            Spacer(Modifier.height(2.dp))
            MonoText(
                text = "${Formats.fullDate(payout.paidAt).uppercase(Locale.US)} \u00B7 " +
                    "$entryCount " +
                    if (entryCount == 1) "ENTRY" else "ENTRIES",
                color = palette.faint,
                style = PassType.monoMicro.copy(fontSize = 7.sp),
            )
            MonoText(
                text = accountName.uppercase(Locale.US),
                color = palette.faint,
                style = PassType.monoMicro.copy(fontSize = 7.sp),
            )
        }
        Text(
            text = "UNDO",
            style = PassType.monoMicro.copy(fontSize = 7.sp, letterSpacing = 1.1.sp),
            color = palette.danger,
            modifier = Modifier
                .clickable(role = Role.Button, onClick = onUndo)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
    Hairline(color = palette.boardLine)
}
