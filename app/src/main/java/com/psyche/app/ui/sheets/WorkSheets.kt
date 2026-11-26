package com.psyche.app.ui.sheets

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.psyche.app.data.Account
import com.psyche.app.data.WorkEntry
import com.psyche.app.data.WorkPayout
import com.psyche.app.ui.FinanceViewModel
import com.psyche.app.ui.components.ChoiceChip
import com.psyche.app.ui.components.DangerAction
import com.psyche.app.ui.components.Hairline
import com.psyche.app.ui.components.KeyValueRow
import com.psyche.app.ui.components.MonoText
import com.psyche.app.ui.components.MoneyField
import com.psyche.app.ui.components.PrimaryAction
import com.psyche.app.ui.components.QuietAction
import com.psyche.app.ui.components.SecondaryAction
import com.psyche.app.ui.components.SheetHeader
import com.psyche.app.ui.components.StatCell
import com.psyche.app.ui.theme.LocalPsychePalette
import com.psyche.app.ui.theme.PassType
import com.psyche.app.util.Formats
import com.psyche.app.util.Money
import com.psyche.app.util.WorkMath
import com.psyche.app.util.WorkUnpaidSummary
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

private val workTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale("en", "PH"))

private fun timeLabel(minutes: Int): String =
    LocalTime.of(minutes / 60, minutes % 60).format(workTimeFormatter)

@Composable
fun WorkEntrySheet(
    viewModel: FinanceViewModel,
    entry: WorkEntry?,
    payout: WorkPayout?,
    payoutAccountName: String?,
    defaultDayRateCents: Long?,
    defaultDayMinutes: Int,
    onDismiss: () -> Unit,
    onUndoPayout: (WorkPayout) -> Unit,
) {
    if (entry?.isPaid == true) {
        PaidWorkEntrySheet(
            entry = entry,
            payout = payout,
            payoutAccountName = payoutAccountName,
            onDismiss = onDismiss,
            onUndoPayout = onUndoPayout,
        )
        return
    }

    val palette = LocalPsychePalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val zone = ZoneId.systemDefault()

    var dateEpochDay by rememberSaveable {
        mutableStateOf(
            entry?.startAt
                ?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toEpochDay() }
                ?: LocalDate.now().toEpochDay(),
        )
    }
    var startMinute by rememberSaveable {
        mutableStateOf(
            entry?.startAt
                ?.let {
                    val time = Instant.ofEpochMilli(it).atZone(zone)
                    time.hour * 60 + time.minute
                }
                ?: 8 * 60,
        )
    }
    var endMinute by rememberSaveable {
        mutableStateOf(
            entry?.endAt
                ?.let {
                    val time = Instant.ofEpochMilli(it).atZone(zone)
                    time.hour * 60 + time.minute
                }
                ?: 12 * 60,
        )
    }
    var client by rememberSaveable { mutableStateOf(entry?.client.orEmpty()) }
    var task by rememberSaveable { mutableStateOf(entry?.task.orEmpty()) }
    var dayRateInput by rememberSaveable {
        mutableStateOf(
            entry?.dayRateCents
                ?.let { Money.inputValue(it) }
                ?: defaultDayRateCents?.let { Money.inputValue(it) }
                ?: "",
        )
    }
    var taskError by remember { mutableStateOf<String?>(null) }
    var rateError by remember { mutableStateOf<String?>(null) }
    var formError by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    val date = LocalDate.ofEpochDay(dateEpochDay)
    val dayMinutes = entry?.dayMinutes ?: defaultDayMinutes
    val overnight = endMinute < startMinute
    val startAt = date
        .atTime(startMinute / 60, startMinute % 60)
        .atZone(zone)
        .toInstant()
        .toEpochMilli()
    val endAt = date
        .plusDays(if (overnight) 1 else 0)
        .atTime(endMinute / 60, endMinute % 60)
        .atZone(zone)
        .toInstant()
        .toEpochMilli()
    val duration = WorkMath.durationMinutes(startAt, endAt)
    val dayRateCents = Money.parse(dayRateInput)
    val hourlyRate = dayRateCents?.let { WorkMath.hourlyRateCents(it, dayMinutes) }
    val earned = dayRateCents?.let {
        WorkMath.earnedCents(it, duration, dayMinutes)
    }

    SheetFrame(onDismiss = onDismiss) {
        SheetHeader(
            eyebrow = if (entry == null) "Work log" else "Edit work",
            title = if (entry == null) "ADD SHIFT" else "EDIT SHIFT",
            onClose = onDismiss,
        )
        Spacer(Modifier.height(16.dp))

        SecondaryAction(
            text = "Date \u00B7 ${Formats.fullDate(date)}",
            onClick = {
                DatePickerDialog(
                    context,
                    { _, year, month, day ->
                        dateEpochDay = LocalDate.of(year, month + 1, day).toEpochDay()
                    },
                    date.year,
                    date.monthValue - 1,
                    date.dayOfMonth,
                ).show()
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SecondaryAction(
                text = "Start \u00B7 ${timeLabel(startMinute)}",
                onClick = {
                    TimePickerDialog(
                        context,
                        { _, hour, minute -> startMinute = hour * 60 + minute },
                        startMinute / 60,
                        startMinute % 60,
                        false,
                    ).show()
                },
                modifier = Modifier.weight(1f),
            )
            SecondaryAction(
                text = "End \u00B7 ${timeLabel(endMinute)}",
                onClick = {
                    TimePickerDialog(
                        context,
                        { _, hour, minute -> endMinute = hour * 60 + minute },
                        endMinute / 60,
                        endMinute % 60,
                        false,
                    ).show()
                },
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(6.dp))
        MonoText(
            text = "WORKED ${Formats.duration(duration)}" +
                if (overnight) " \u00B7 ENDS NEXT DAY" else "",
            color = if (duration > 0) palette.accentText else palette.danger,
            style = PassType.monoMicro.copy(fontSize = 7.sp),
        )
        Spacer(Modifier.height(14.dp))
        WorkTextField(
            label = "What I did",
            value = task,
            onValueChange = {
                task = it
                taskError = null
                formError = null
            },
            singleLine = false,
            minLines = 2,
        )
        if (taskError != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = taskError ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = palette.danger,
            )
        }
        Spacer(Modifier.height(10.dp))
        WorkTextField(
            label = "Client (optional)",
            value = client,
            onValueChange = { client = it },
            singleLine = true,
        )
        Spacer(Modifier.height(10.dp))
        MoneyField(
            label = "Day rate",
            value = dayRateInput,
            onValueChange = {
                dayRateInput = it
                rateError = null
                formError = null
            },
            error = rateError,
            supporting = hourlyRate?.let { hourly ->
                "${Formats.duration(dayMinutes)} STANDARD DAY \u00B7 " +
                    "${Money.formatPeso(hourly)}/HR \u00B7 " +
                    "EARNS ${earned?.let { Money.formatPeso(it) } ?: Money.formatPeso(0)}"
            },
        )
        Spacer(Modifier.height(8.dp))
        MonoText(
            text = "THE DAY RATE IS PRORATED ACROSS THE STANDARD DAY. " +
                "PARTIAL HOURS EARN PARTIAL PAY.",
            color = palette.faint,
            style = PassType.monoMicro.copy(fontSize = 7.sp),
            maxLines = 2,
        )
        Spacer(Modifier.height(16.dp))
        PrimaryAction(
            text = if (saving) "Saving\u2026" else if (entry == null) "Add shift" else "Save shift",
            onClick = {
                if (task.isBlank()) {
                    taskError = "Describe what you did."
                    return@PrimaryAction
                }
                if (dayRateCents == null) {
                    rateError = "Enter the day rate."
                    return@PrimaryAction
                }
                if (duration <= 0) {
                    formError = "Choose a valid time range."
                    return@PrimaryAction
                }
                scope.launch {
                    saving = true
                    val result = if (entry == null) {
                        viewModel.createWorkEntry(
                            client = client,
                            task = task,
                            startAt = startAt,
                            endAt = endAt,
                            dayRateCents = dayRateCents,
                            dayMinutes = dayMinutes,
                        ).map { }
                    } else {
                        viewModel.updateWorkEntry(
                            entry.copy(
                                client = client,
                                task = task,
                                startAt = startAt,
                                endAt = endAt,
                                dayRateCents = dayRateCents,
                                dayMinutes = dayMinutes,
                            ),
                        )
                    }
                    saving = false
                    result
                        .onSuccess { onDismiss() }
                        .onFailure { formError = it.message ?: "Couldn't save the shift." }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !saving,
        )
        if (formError != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = formError ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = palette.danger,
            )
        }
        if (entry != null) {
            Spacer(Modifier.height(8.dp))
            DangerAction(
                text = "Delete shift",
                onClick = {
                    if (saving) return@DangerAction
                    scope.launch {
                        saving = true
                        viewModel.deleteWorkEntry(entry)
                            .onSuccess { onDismiss() }
                            .onFailure { formError = it.message ?: "Couldn't delete the shift." }
                        saving = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun PaidWorkEntrySheet(
    entry: WorkEntry,
    payout: WorkPayout?,
    payoutAccountName: String?,
    onDismiss: () -> Unit,
    onUndoPayout: (WorkPayout) -> Unit,
) {
    val palette = LocalPsychePalette.current
    var confirmUndo by remember { mutableStateOf(false) }
    val minutes = WorkMath.durationMinutes(entry)
    val hourly = WorkMath.hourlyRateCents(entry.dayRateCents, entry.dayMinutes)

    SheetFrame(onDismiss = onDismiss) {
        SheetHeader(
            eyebrow = "Work log \u00B7 paid",
            title = "RECEIVED SHIFT",
            onClose = onDismiss,
        )
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StatCell(
                label = "EARNED",
                value = Money.formatPeso(WorkMath.earnedCents(entry)),
                modifier = Modifier.weight(1f),
            )
            StatCell(
                label = "WORKED",
                value = Formats.duration(minutes),
                modifier = Modifier.weight(1f),
            )
            StatCell(
                label = "HOURLY",
                value = Money.formatPeso(hourly),
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(16.dp))
        KeyValueRow("DATE", Formats.fullDate(entry.startAt))
        KeyValueRow("TIME", Formats.timeRange(entry.startAt, entry.endAt))
        if (entry.client.isNotBlank()) KeyValueRow("CLIENT", entry.client)
        KeyValueRow("WHAT I DID", entry.task)
        KeyValueRow(
            "DAY RATE",
            "${Money.formatPeso(entry.dayRateCents)} / ${Formats.duration(entry.dayMinutes)}",
        )
        KeyValueRow("STATUS", "PAID", valueColor = palette.accentText)
        payout?.let {
            KeyValueRow("RECEIVED", Formats.fullDate(it.paidAt))
            if (payoutAccountName != null) KeyValueRow("ACCOUNT", payoutAccountName)
            KeyValueRow("RECEIPT", Money.formatPeso(it.totalCents))
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Paid shifts are locked so the salary receipt and finance income stay in step. " +
                "Reverse the salary receipt to edit this shift again.",
            style = MaterialTheme.typography.bodySmall,
            color = palette.muted,
        )
        Spacer(Modifier.height(10.dp))
        if (payout != null) {
            DangerAction(
                text = "Reverse salary receipt",
                onClick = { confirmUndo = true },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(4.dp))
        QuietAction(
            text = "Close",
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    if (confirmUndo && payout != null) {
        AlertDialog(
            onDismissRequest = { confirmUndo = false },
            containerColor = palette.panel,
            titleContentColor = palette.onPanel,
            textContentColor = palette.muted,
            title = { Text("Reverse salary receipt?") },
            text = {
                Text(
                    "This removes the ${Money.formatPeso(payout.totalCents)} income entry from " +
                        "Finance and marks every shift in that receipt unpaid again.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmUndo = false
                        onUndoPayout(payout)
                        onDismiss()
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
                TextButton(onClick = { confirmUndo = false }) {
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
fun WorkSalarySheet(
    viewModel: FinanceViewModel,
    unpaid: WorkUnpaidSummary,
    accounts: List<Account>,
    lastAccountId: Long?,
    onDismiss: () -> Unit,
) {
    val palette = LocalPsychePalette.current
    val scope = rememberCoroutineScope()
    var accountId by rememberSaveable {
        mutableStateOf(
            lastAccountId?.takeIf { id -> accounts.any { it.id == id } }
                ?: accounts.firstOrNull()?.id
                ?: -1L,
        )
    }
    var note by rememberSaveable { mutableStateOf("DTR salary") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val preview = unpaid.entries.take(4)
    val more = (unpaid.entries.size - preview.size).coerceAtLeast(0)

    SheetFrame(onDismiss = onDismiss) {
        SheetHeader(
            eyebrow = "Work log \u00B7 payout",
            title = "RECEIVE SALARY",
            onClose = onDismiss,
        )
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StatCell(
                label = "UNPAID",
                value = Money.formatPeso(unpaid.totalCents),
                valueColor = palette.accentText,
                modifier = Modifier.weight(1f),
            )
            StatCell(
                label = "ENTRIES",
                value = unpaid.entryCount.toString(),
                modifier = Modifier.weight(1f),
            )
            StatCell(
                label = "OLDEST",
                value = unpaid.oldestStartAt
                    ?.let { Formats.shortDateWithYear(it) }
                    ?: "\u2014",
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = palette.boardRow,
            border = BorderStroke(1.dp, palette.boardLine),
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                preview.forEach { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.task,
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.onGround,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            MonoText(
                                text = "${Formats.weekdayDate(entry.startAt)} \u00B7 " +
                                    Formats.duration(WorkMath.durationMinutes(entry)),
                                color = palette.faint,
                                style = PassType.monoMicro.copy(fontSize = 7.sp),
                            )
                        }
                        Text(
                            text = Money.formatPeso(WorkMath.earnedCents(entry)),
                            style = PassType.monoData,
                            color = palette.onGround,
                        )
                    }
                    Hairline(color = palette.boardLine)
                }
                if (more > 0) {
                    Spacer(Modifier.height(6.dp))
                    MonoText(
                        text = "+ $more MORE " + if (more == 1) "ENTRY" else "ENTRIES",
                        color = palette.faint,
                        style = PassType.monoMicro.copy(fontSize = 7.sp),
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        MonoText(
            text = "DEPOSIT TO",
            color = palette.faint,
            style = PassType.monoLabel.copy(fontSize = 8.sp),
        )
        Spacer(Modifier.height(6.dp))
        if (accounts.isEmpty()) {
            Text(
                text = "Add a cash, bank, or e-wallet account in Finance before receiving salary.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.danger,
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                accounts.forEach { account ->
                    ChoiceChip(
                        label = account.name,
                        selected = account.id == accountId,
                        onClick = {
                            accountId = account.id
                            error = null
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        WorkTextField(
            label = "Note",
            value = note,
            onValueChange = {
                note = it
                error = null
            },
            singleLine = true,
        )
        Spacer(Modifier.height(8.dp))
        MonoText(
            text = "THIS LOGS ONE FINANCE INCOME ENTRY AND MARKS THESE WORK ENTRIES PAID. " +
                "YOU CAN UNDO IT FROM THE NOTICE.",
            color = palette.faint,
            style = PassType.monoMicro.copy(fontSize = 7.sp),
            maxLines = 3,
        )
        Spacer(Modifier.height(16.dp))
        PrimaryAction(
            text = if (saving) {
                "Receiving\u2026"
            } else {
                "Receive ${Money.formatPeso(unpaid.totalCents)}"
            },
            onClick = {
                if (accountId <= 0L) {
                    error = "Choose an account."
                    return@PrimaryAction
                }
                if (unpaid.totalCents <= 0L) {
                    error = "There is no unpaid work to receive."
                    return@PrimaryAction
                }
                scope.launch {
                    saving = true
                    viewModel.receiveWorkSalary(accountId = accountId, note = note)
                        .onSuccess { onDismiss() }
                        .onFailure { error = it.message ?: "Couldn't receive the salary." }
                    saving = false
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !saving && accounts.isNotEmpty() && unpaid.totalCents > 0,
        )
        if (error != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = error ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = palette.danger,
            )
        }
    }
}

@Composable
private fun WorkTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    singleLine: Boolean,
    minLines: Int = 1,
) {
    val palette = LocalPsychePalette.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = {
            Text(
                text = label,
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
            )
        },
        singleLine = singleLine,
        minLines = minLines,
        textStyle = MaterialTheme.typography.bodyLarge,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = palette.onGround,
            unfocusedTextColor = palette.onGround,
            cursorColor = palette.onGround,
            focusedBorderColor = palette.onGround,
            unfocusedBorderColor = palette.panelLine,
            focusedLabelColor = palette.muted,
            unfocusedLabelColor = palette.muted,
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
        ),
    )
}
