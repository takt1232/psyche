package com.psyche.app.ui.sheets

import android.Manifest
import android.app.DatePickerDialog
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.psyche.app.data.Account
import com.psyche.app.data.Category
import com.psyche.app.data.LedgerEntry
import com.psyche.app.data.RecurringIntervalUnit
import com.psyche.app.data.RecurringPayment
import com.psyche.app.ui.RecurringDraft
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
import com.psyche.app.ui.components.Stamp
import com.psyche.app.ui.theme.LocalPsychePalette
import com.psyche.app.ui.theme.PassType
import com.psyche.app.util.BillStatus
import com.psyche.app.util.Formats
import com.psyche.app.util.Money
import com.psyche.app.util.RecurringMath
import com.psyche.app.util.RecurringSummary
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.launch

private enum class BillPreset(val label: String) {
    WEEKLY("Weekly"),
    MONTHLY("Monthly"),
    YEARLY("Yearly"),
    CUSTOM("Custom"),
}

@Composable
fun BillEditorSheet(
    viewModel: FinanceViewModel,
    bill: RecurringPayment?,
    accounts: List<Account>,
    categories: List<Category>,
    lastAccountId: Long?,
    remindersEnabled: Boolean,
    onDismiss: () -> Unit,
) {
    val palette = LocalPsychePalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val zone = ZoneId.systemDefault()
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    fun requestReminderPermission() {
        if (
            remindersEnabled &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    var name by rememberSaveable { mutableStateOf(bill?.name ?: "") }
    var amount by rememberSaveable {
        mutableStateOf(bill?.amountCents?.let { Money.inputValue(it) } ?: "")
    }
    var accountId by rememberSaveable {
        mutableStateOf(
            bill?.accountId?.takeIf { id -> accounts.any { it.id == id } }
                ?: lastAccountId?.takeIf { id -> accounts.any { it.id == id } }
                ?: accounts.firstOrNull()?.id
                ?: -1L,
        )
    }
    var categoryId by rememberSaveable {
        mutableStateOf(
            bill?.categoryId?.takeIf { id -> categories.any { it.id == id } } ?: 0L,
        )
    }
    var note by rememberSaveable { mutableStateOf(bill?.note ?: "") }
    var anchorAt by rememberSaveable {
        mutableStateOf(
            bill?.firstDueAt
                ?: LocalDate.now().atStartOfDay(zone).toInstant().toEpochMilli(),
        )
    }
    var presetName by rememberSaveable {
        mutableStateOf(
            when {
                bill == null -> BillPreset.MONTHLY.name
                bill.intervalCount == 1 &&
                    bill.intervalUnit == RecurringIntervalUnit.WEEK -> BillPreset.WEEKLY.name
                bill.intervalCount == 1 &&
                    bill.intervalUnit == RecurringIntervalUnit.MONTH -> BillPreset.MONTHLY.name
                bill.intervalCount == 1 &&
                    bill.intervalUnit == RecurringIntervalUnit.YEAR -> BillPreset.YEARLY.name
                else -> BillPreset.CUSTOM.name
            },
        )
    }
    var customCount by rememberSaveable {
        mutableStateOf(bill?.intervalCount?.toString() ?: "2")
    }
    var customUnitName by rememberSaveable {
        mutableStateOf((bill?.intervalUnit ?: RecurringIntervalUnit.WEEK).name)
    }
    var scheduleTouched by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    val preset = BillPreset.valueOf(presetName)
    val unit = when (preset) {
        BillPreset.WEEKLY -> RecurringIntervalUnit.WEEK
        BillPreset.MONTHLY -> RecurringIntervalUnit.MONTH
        BillPreset.YEARLY -> RecurringIntervalUnit.YEAR
        BillPreset.CUSTOM -> RecurringIntervalUnit.valueOf(customUnitName)
    }
    val intervalCount = when (preset) {
        BillPreset.WEEKLY, BillPreset.MONTHLY, BillPreset.YEARLY -> 1
        BillPreset.CUSTOM -> customCount.toIntOrNull() ?: 0
    }
    val limits = RecurringMath.intervalLimits(unit)
    val amountParsed = Money.parse(amount)
    val account = accounts.firstOrNull { it.id == accountId }
    val anchorDate = RecurringMath.localDate(anchorAt, zone)
    val previewNextAt = if (!scheduleTouched && bill != null) {
        bill.nextDueAt
    } else {
        val index = RecurringMath.indexOnOrAfter(
            anchor = anchorDate,
            unit = unit,
            count = intervalCount.coerceAtLeast(1),
            date = LocalDate.now(),
        )
        RecurringMath.startOfDay(
            RecurringMath.occurrence(anchorDate, index, unit, intervalCount.coerceAtLeast(1)),
            zone,
        )
    }
    val valid = name.isNotBlank() &&
        amountParsed != null &&
        account != null &&
        intervalCount in limits &&
        anchorAt > 0

    SheetFrame(onDismiss = onDismiss) {
        SheetHeader(
            eyebrow = if (bill == null) "New recurring" else "Recurring",
            title = if (bill == null) "ADD BILL" else "EDIT BILL",
            onClose = onDismiss,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "A bill is a template. Paying it logs an expense and moves the next due date; it never charges anything by itself.",
            style = MaterialTheme.typography.bodySmall,
            color = palette.muted,
        )
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(40); error = null },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Bill name", style = MaterialTheme.typography.bodySmall) },
            placeholder = { Text("Netflix, rent, internet", style = MaterialTheme.typography.bodySmall) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium,
            colors = billFieldColors(),
        )
        Spacer(Modifier.height(12.dp))
        MoneyField(
            label = "Amount",
            value = amount,
            onValueChange = { amount = it; error = null },
            error = if (amount.isNotBlank() && amountParsed == null) "Use a valid amount." else null,
            supporting = "One cycle. A variable bill can be paid with a different amount from its details.",
        )
        Spacer(Modifier.height(12.dp))
        MonoText(
            text = "SOURCE ACCOUNT",
            color = palette.faint,
            style = PassType.monoLabel.copy(letterSpacing = 1.1.sp),
        )
        Spacer(Modifier.height(6.dp))
        if (accounts.isEmpty()) {
            Text(
                text = "Add a cash, bank, or card account before adding a bill.",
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
                accounts.forEach { option ->
                    ChoiceChip(
                        label = option.name,
                        selected = option.id == accountId,
                        onClick = { accountId = option.id; error = null },
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        MonoText(
            text = "CATEGORY",
            color = palette.faint,
            style = PassType.monoLabel.copy(letterSpacing = 1.1.sp),
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ChoiceChip(
                label = "Uncategorized",
                selected = categoryId == 0L,
                onClick = { categoryId = 0L; error = null },
            )
            categories.forEach { option ->
                ChoiceChip(
                    label = option.name,
                    selected = option.id == categoryId,
                    onClick = { categoryId = option.id; error = null },
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        MonoText(
            text = "REPEAT",
            color = palette.faint,
            style = PassType.monoLabel.copy(letterSpacing = 1.1.sp),
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BillPreset.entries.forEach { option ->
                ChoiceChip(
                    label = option.label,
                    selected = option == preset,
                    onClick = {
                        presetName = option.name
                        scheduleTouched = true
                        error = null
                    },
                )
            }
        }
        if (preset == BillPreset.CUSTOM) {
            Spacer(Modifier.height(10.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = palette.boardRow,
                border = BorderStroke(1.dp, palette.boardLine),
            ) {
                Column(Modifier.padding(12.dp)) {
                    MonoText(
                        text = "CUSTOM INTERVAL",
                        color = palette.accentText,
                        style = PassType.monoLabel.copy(fontSize = 8.sp, letterSpacing = 1.1.sp),
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "EVERY",
                            style = PassType.monoLabel.copy(fontSize = 9.sp),
                            color = palette.muted,
                        )
                        Spacer(Modifier.width(8.dp))
                        OutlinedTextField(
                            value = customCount,
                            onValueChange = { value ->
                                customCount = value.filter { it.isDigit() }.take(3)
                                scheduleTouched = true
                                error = null
                            },
                            modifier = Modifier.width(84.dp),
                            singleLine = true,
                            textStyle = PassType.monoData,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                            ),
                            colors = billFieldColors(),
                        )
                        Spacer(Modifier.width(8.dp))
                        MonoText(
                            text = "×",
                            color = palette.faint,
                            style = PassType.monoData,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        RecurringIntervalUnit.entries.forEach { option ->
                            ChoiceChip(
                                label = option.label,
                                selected = option == unit,
                                onClick = {
                                    customUnitName = option.name
                                    scheduleTouched = true
                                    error = null
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    MonoText(
                        text = "ALLOWED ${limits.first}\u2013${limits.last} ${unit.label.uppercase(Locale.US)}",
                        color = if (intervalCount in limits) palette.faint else palette.danger,
                        style = PassType.monoMicro.copy(fontSize = 7.sp),
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        SecondaryAction(
            text = if (bill == null) {
                "Next due \u00B7 ${Formats.fullDate(anchorAt)}"
            } else {
                "First due (anchor) \u00B7 ${Formats.fullDate(anchorAt)}"
            },
            onClick = {
                val current = Instant.ofEpochMilli(anchorAt).atZone(zone)
                DatePickerDialog(
                    context,
                    { _, year, month, day ->
                        anchorAt = LocalDate.of(year, month + 1, day)
                            .atStartOfDay(zone)
                            .toInstant()
                            .toEpochMilli()
                        scheduleTouched = true
                    },
                    current.year,
                    current.monthValue - 1,
                    current.dayOfMonth,
                ).show()
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        MonoText(
            text = "${RecurringMath.cadenceLabel(
                bill?.copy(
                    intervalCount = intervalCount.coerceAtLeast(1),
                    intervalUnit = unit,
                    firstDueAt = anchorAt,
                ) ?: previewBill(
                    name = name,
                    amountCents = amountParsed ?: 0,
                    accountId = accountId,
                    categoryId = categoryId.takeIf { it > 0 },
                    note = note,
                    intervalCount = intervalCount.coerceAtLeast(1),
                    intervalUnit = unit,
                    firstDueAt = anchorAt,
                ),
            )} \u00B7 NEXT ${Formats.shortDateWithYear(previewNextAt)}",
            color = palette.faint,
            style = PassType.monoMicro.copy(fontSize = 7.sp),
        )
        Spacer(Modifier.height(12.dp))
        BillNoteField(value = note, onValueChange = { note = it })
        if (error != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = error ?: "",
                style = PassType.monoDataSmall,
                color = palette.danger,
            )
        }
        Spacer(Modifier.height(16.dp))
        PrimaryAction(
            text = when {
                saving -> "Saving\u2026"
                bill == null -> "Add bill"
                else -> "Save bill"
            },
            onClick = {
                if (!valid) {
                    error = "Check the name, amount, account, and repeat interval."
                    return@PrimaryAction
                }
                val cents = amountParsed
                val selectedAccount = account
                saving = true
                error = null
                scope.launch {
                    val result = if (bill == null) {
                        viewModel.createRecurringPayment(
                            RecurringDraft(
                                name = name,
                                amountCents = cents,
                                accountId = selectedAccount.id,
                                categoryId = categoryId.takeIf { it > 0 },
                                note = note,
                                intervalCount = intervalCount,
                                intervalUnit = unit,
                                firstDueAt = anchorAt,
                            ),
                        ).map { Unit }
                    } else {
                        viewModel.updateRecurringPayment(
                            bill.copy(
                                name = name,
                                amountCents = cents,
                                accountId = selectedAccount.id,
                                categoryId = categoryId.takeIf { it > 0 },
                                note = note,
                                intervalCount = intervalCount,
                                intervalUnit = unit,
                                firstDueAt = anchorAt,
                            ),
                        )
                    }
                    result.onSuccess {
                        if (bill == null) requestReminderPermission()
                        onDismiss()
                    }.onFailure { error = it.message ?: "Couldn't save the bill." }
                    saving = false
                }
            },
            enabled = !saving && valid,
            modifier = Modifier.fillMaxWidth(),
        )
        if (bill != null) {
            Spacer(Modifier.height(10.dp))
            Hairline(color = palette.boardLine)
            if (bill.archived) {
                SecondaryAction(
                    text = "Restore bill",
                    onClick = {
                        scope.launch {
                            viewModel.restoreRecurringPayment(bill).onSuccess { onDismiss() }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                DangerAction(
                    text = "Archive bill",
                    onClick = {
                        scope.launch {
                            viewModel.archiveRecurringPayment(bill).onSuccess { onDismiss() }
                        }
                    },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
                MonoText(
                    text = "Archiving stops reminders and removes the bill from totals. Its paid entries stay in the record.",
                    color = palette.faint,
                    style = PassType.monoMicro.copy(fontSize = 7.sp),
                )
            }
        }
    }
}

@Composable
fun BillDetailSheet(
    viewModel: FinanceViewModel,
    summary: RecurringSummary,
    account: Account?,
    categoryName: String?,
    history: List<LedgerEntry>,
    onEdit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalPsychePalette.current
    val scope = rememberCoroutineScope()
    var customAmount by rememberSaveable { mutableStateOf("") }
    var showCustomAmount by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    val payment = summary.payment
    val statusColor = when (summary.status) {
        BillStatus.OVERDUE -> palette.danger
        BillStatus.DUE_TODAY -> palette.alert
        BillStatus.DUE_SOON -> palette.accentText
        BillStatus.UPCOMING -> palette.faint
    }

    fun pay(amountCents: Long? = null) {
        working = true
        error = null
        scope.launch {
            viewModel.payRecurringPayment(payment, amountCents)
                .onSuccess { onDismiss() }
                .onFailure { error = it.message ?: "Couldn't pay the bill." }
            working = false
        }
    }

    SheetFrame(onDismiss = onDismiss) {
        SheetHeader(
            eyebrow = summary.cadenceLabel,
            title = payment.name.uppercase(Locale.US),
            onClose = onDismiss,
        )
        Spacer(Modifier.height(12.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = palette.boardRow,
            border = BorderStroke(1.dp, palette.boardLine),
        ) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = Money.formatPeso(payment.amountCents),
                        style = PassType.monoData.copy(fontSize = 26.sp, fontWeight = FontWeight.Medium),
                        color = palette.onGround,
                    )
                    Spacer(Modifier.weight(1f))
                    Stamp(
                        text = summary.dueLabel,
                        color = statusColor,
                        borderColor = statusColor.copy(alpha = 0.55f),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatCell(
                        label = "NEXT DUE",
                        value = Formats.shortDateWithYear(summary.nextDueAt),
                        valueColor = statusColor,
                        modifier = Modifier.weight(1f),
                    )
                    StatCell(
                        label = "\u2248 / MONTH",
                        value = Money.formatPeso(summary.monthlyEquivalentCents),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (summary.overdueCycles > 0) {
                    Spacer(Modifier.height(8.dp))
                    MonoText(
                        text = "${summary.overdueCycles} ${if (summary.overdueCycles == 1) "CYCLE" else "CYCLES"} OVERDUE",
                        color = palette.danger,
                        style = PassType.monoMicro.copy(fontSize = 7.sp, letterSpacing = 1.1.sp),
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        KeyValueRow(label = "CYCLE", value = summary.cadenceLabel)
        KeyValueRow(label = "ACCOUNT", value = account?.name ?: "Account archived")
        KeyValueRow(label = "CATEGORY", value = categoryName ?: "Uncategorized")
        KeyValueRow(
            label = "LAST PAID",
            value = payment.lastPaidAt?.let { Formats.fullDate(it) } ?: "Not paid yet",
        )
        if (payment.note.isNotBlank()) {
            KeyValueRow(label = "NOTE", value = payment.note)
        }
        if (error != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = error ?: "",
                style = PassType.monoDataSmall,
                color = palette.danger,
            )
        }
        Spacer(Modifier.height(12.dp))
        PrimaryAction(
            text = if (working) "Paying\u2026" else "Pay ${Money.formatPeso(payment.amountCents)}",
            onClick = { pay() },
            enabled = !working,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        SecondaryAction(
            text = if (showCustomAmount) "Hide different amount" else "Pay a different amount",
            onClick = { showCustomAmount = !showCustomAmount },
            modifier = Modifier.fillMaxWidth(),
        )
        if (showCustomAmount) {
            Spacer(Modifier.height(10.dp))
            MoneyField(
                label = "Amount this cycle",
                value = customAmount,
                onValueChange = { customAmount = it; error = null },
                supporting = "Use this for utilities or any bill that changes each cycle.",
            )
            Spacer(Modifier.height(8.dp))
            SecondaryAction(
                text = "Pay custom amount",
                onClick = {
                    val cents = Money.parse(customAmount)
                    if (cents == null) {
                        error = "Enter a valid amount."
                    } else {
                        pay(cents)
                    }
                },
                enabled = !working,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryAction(
                text = "Skip this cycle",
                onClick = {
                    working = true
                    scope.launch {
                        viewModel.skipRecurringPayment(payment)
                            .onSuccess { onDismiss() }
                            .onFailure { error = it.message ?: "Couldn't skip the bill." }
                        working = false
                    }
                },
                enabled = !working,
                modifier = Modifier.weight(1f),
            )
            if (summary.overdueCycles > 1) {
                SecondaryAction(
                    text = "Skip missed",
                    onClick = {
                        working = true
                        scope.launch {
                            viewModel.skipMissedRecurringPayment(payment)
                                .onSuccess { onDismiss() }
                                .onFailure { error = it.message ?: "Couldn't skip the missed cycles." }
                            working = false
                        }
                    },
                    enabled = !working,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (payment.lastPaidAt != null) {
            Spacer(Modifier.height(8.dp))
            SecondaryAction(
                text = "Reverse last payment",
                onClick = {
                    working = true
                    error = null
                    scope.launch {
                        viewModel.reverseBillPayment(payment)
                            .onSuccess { onDismiss() }
                            .onFailure { error = it.message ?: "Couldn't reverse the payment." }
                        working = false
                    }
                },
                enabled = !working,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            MonoText(
                text = "REMOVES THE EXPENSE AND RESTORES THE DUE DATE. THE REVERSAL IS RECORDED.",
                color = palette.faint,
                style = PassType.monoMicro.copy(fontSize = 7.sp),
                maxLines = 2,
            )
        }
        Spacer(Modifier.height(10.dp))
        QuietAction(
            text = "Edit bill",
            onClick = onEdit,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        if (history.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            Hairline(color = palette.boardLine)
            Spacer(Modifier.height(12.dp))
            MonoText(
                text = "PAYMENT HISTORY",
                color = palette.faint,
                style = PassType.monoLabel.copy(letterSpacing = 1.2.sp),
            )
            Spacer(Modifier.height(4.dp))
            history.take(6).forEach { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = Formats.fullDate(entry.occurredAt),
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.onGround,
                        )
                        MonoText(
                            text = "EXPENSE \u00B7 PAID",
                            color = palette.faint,
                            style = PassType.monoMicro.copy(fontSize = 7.sp),
                        )
                    }
                    Text(
                        text = Money.formatPeso(entry.amountCents),
                        style = PassType.monoData,
                        color = palette.onGround,
                    )
                }
                Hairline(color = palette.boardLine)
            }
        }
        Spacer(Modifier.height(12.dp))
        if (payment.archived) {
            SecondaryAction(
                text = "Restore bill",
                onClick = {
                    scope.launch {
                        viewModel.restoreRecurringPayment(payment).onSuccess { onDismiss() }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            DangerAction(
                text = "Archive bill",
                onClick = {
                    scope.launch {
                        viewModel.archiveRecurringPayment(payment).onSuccess { onDismiss() }
                    }
                },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
        Spacer(Modifier.height(6.dp))
        MonoText(
            text = "BILL PAYMENTS CANNOT BE DELETED FROM THE ACTIVITY BOARD. USE REVERSE LAST PAYMENT HERE.",
            color = palette.faint,
            style = PassType.monoMicro.copy(fontSize = 7.sp),
            maxLines = 2,
        )
    }
}

@Composable
private fun BillNoteField(
    value: String,
    onValueChange: (String) -> Unit,
) {
    val palette = LocalPsychePalette.current
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MonoText(
                text = "NOTE (OPTIONAL)",
                color = palette.faint,
                style = PassType.monoLabel.copy(letterSpacing = 1.1.sp),
            )
            Spacer(Modifier.weight(1f))
            MonoText(
                text = "${value.length}/80",
                color = palette.faint,
                style = PassType.monoMicro.copy(fontSize = 7.sp),
            )
        }
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(
            value = value,
            onValueChange = { onValueChange(it.take(80)) },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Optional", style = MaterialTheme.typography.bodySmall) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium,
            colors = billFieldColors(),
        )
    }
}

@Composable
private fun billFieldColors(): TextFieldColors {
    val palette = LocalPsychePalette.current
    return OutlinedTextFieldDefaults.colors(
        focusedTextColor = palette.onGround,
        unfocusedTextColor = palette.onGround,
        cursorColor = palette.onGround,
        focusedBorderColor = palette.onGround,
        unfocusedBorderColor = palette.panelLine,
        errorBorderColor = palette.danger,
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
        errorContainerColor = Color.Transparent,
    )
}

private fun previewBill(
    name: String,
    amountCents: Long,
    accountId: Long,
    categoryId: Long?,
    note: String,
    intervalCount: Int,
    intervalUnit: RecurringIntervalUnit,
    firstDueAt: Long,
): RecurringPayment = RecurringPayment(
    id = 0,
    name = name,
    amountCents = amountCents,
    accountId = accountId,
    categoryId = categoryId,
    note = note,
    intervalCount = intervalCount,
    intervalUnit = intervalUnit,
    firstDueAt = firstDueAt,
    nextDueAt = firstDueAt,
    nextOccurrenceIndex = 0,
    lastPaidForDueAt = null,
    lastPaidAt = null,
    sortOrder = 0,
    archived = false,
)
