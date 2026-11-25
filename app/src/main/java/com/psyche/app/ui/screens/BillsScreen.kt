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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.psyche.app.data.Account
import com.psyche.app.data.RecurringPayment
import com.psyche.app.ui.FinanceUiState
import com.psyche.app.ui.components.AppTopBar
import com.psyche.app.ui.components.EmptyPanel
import com.psyche.app.ui.components.Hairline
import com.psyche.app.ui.components.MonoText
import com.psyche.app.ui.components.ScreenTitle
import com.psyche.app.ui.components.SectionHeading
import com.psyche.app.ui.components.StatCell
import com.psyche.app.ui.components.Stamp
import com.psyche.app.ui.theme.LocalPsychePalette
import com.psyche.app.ui.theme.PassType
import com.psyche.app.util.BillStatus
import com.psyche.app.util.Formats
import com.psyche.app.util.Money
import com.psyche.app.util.RecurringSummary
import java.util.Locale

@Composable
fun BillsScreen(
    state: FinanceUiState,
    onSettings: () -> Unit,
    onAddBill: () -> Unit,
    onOpenBill: (RecurringPayment) -> Unit,
    onPayBill: (RecurringSummary) -> Unit,
    onRestoreBill: (RecurringPayment) -> Unit,
) {
    val palette = LocalPsychePalette.current
    val active = state.bills.filterNot { it.payment.archived }
    val archived = state.bills.filter { it.payment.archived }
    val due = state.dueSoonBills

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.ground),
    ) {
        AppTopBar(
            subtitle = "NET ${Money.formatPeso(state.position.netCents)}",
            onSettings = onSettings,
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 108.dp),
        ) {
            item {
                ScreenTitle(eyebrow = "The recurring", title = "BILLS")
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
                            label = "DUE 7D",
                            value = Money.formatPeso(state.billsDue7Cents),
                            valueColor = if (state.billsDue7Cents > 0) palette.alert else palette.onGround,
                            valueStyle = PassType.monoData.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                            modifier = Modifier.weight(1f),
                        )
                        StatCell(
                            label = "DUE 30D",
                            value = Money.formatPeso(state.billsDue30Cents),
                            valueColor = if (state.billsDue30Cents > 0) palette.accentText else palette.onGround,
                            valueStyle = PassType.monoData.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                            modifier = Modifier.weight(1f),
                        )
                        StatCell(
                            label = "\u2248 / MONTH",
                            value = Money.formatPeso(state.monthlyBillsCents),
                            valueColor = palette.onGround,
                            valueStyle = PassType.monoData.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                MonoText(
                    text = "BILLS ARE REMINDERS AND TEMPLATES. ONLY A PAID BILL WRITES AN EXPENSE AND MOVES NET.",
                    color = palette.faint,
                    style = PassType.monoMicro.copy(fontSize = 7.sp),
                    maxLines = 2,
                )
                Spacer(Modifier.height(22.dp))
            }

            if (due.isNotEmpty()) {
                item {
                    SectionHeading(title = "Due soon")
                    Spacer(Modifier.height(4.dp))
                    MonoText(
                        text = "NEXT 7 DAYS. PAY LOGS THE EXPENSE AND ADVANCES THE CYCLE.",
                        color = palette.faint,
                        style = PassType.monoMicro.copy(fontSize = 7.sp),
                    )
                    Spacer(Modifier.height(6.dp))
                }
                items(due.size, key = { index -> "bill-due-${due[index].payment.id}" }) { index ->
                    val summary = due[index]
                    BillRow(
                        summary = summary,
                        account = state.snapshot.accounts.firstOrNull {
                            it.id == summary.payment.accountId
                        },
                        categoryName = summary.payment.categoryId?.let { id ->
                            state.snapshot.categories.firstOrNull { it.id == id }?.name
                        },
                        todayLabel = null,
                        onClick = { onOpenBill(summary.payment) },
                        onPay = { onPayBill(summary) },
                    )
                }
                item { Spacer(Modifier.height(22.dp)) }
            }

            item {
                SectionHeading(
                    title = "All bills",
                    trailing = {
                        Text(
                            text = "ADD BILL",
                            style = PassType.monoMicro.copy(letterSpacing = 1.1.sp),
                            color = palette.muted,
                            modifier = Modifier
                                .clickable(role = Role.Button, onClick = onAddBill)
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                        )
                    },
                )
                Spacer(Modifier.height(8.dp))
            }

            if (active.isEmpty()) {
                item {
                    EmptyPanel(
                        title = "No recurring bills tracked",
                        body = "Add a subscription or a weekly, monthly, yearly, or custom bill. Paying it logs the expense and moves the next due date forward.",
                        actionLabel = "Add bill",
                        onAction = onAddBill,
                        eyebrow = "NO BILLS",
                    )
                }
            } else {
                items(active.size, key = { index -> "bill-${active[index].payment.id}" }) { index ->
                    val summary = active[index]
                    BillRow(
                        summary = summary,
                        account = state.snapshot.accounts.firstOrNull {
                            it.id == summary.payment.accountId
                        },
                        categoryName = summary.payment.categoryId?.let { id ->
                            state.snapshot.categories.firstOrNull { it.id == id }?.name
                        },
                        todayLabel = null,
                        onClick = { onOpenBill(summary.payment) },
                        onPay = { onPayBill(summary) },
                    )
                }
            }

            if (archived.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(28.dp))
                    SectionHeading(title = "Archived")
                    Spacer(Modifier.height(8.dp))
                }
                items(archived.size, key = { index -> "bill-archived-${archived[index].payment.id}" }) { index ->
                    val summary = archived[index]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = summary.payment.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            MonoText(
                                text = summary.cadenceLabel,
                                color = palette.faint,
                                style = PassType.monoMicro.copy(fontSize = 7.sp),
                            )
                        }
                        Text(
                            text = "RESTORE",
                            style = PassType.monoMicro.copy(fontSize = 7.sp),
                            color = palette.accentText,
                            modifier = Modifier
                                .clickable(role = Role.Button) {
                                    onRestoreBill(summary.payment)
                                }
                                .padding(8.dp),
                        )
                    }
                    Hairline(color = palette.boardLine)
                }
            }
        }
    }
}

@Composable
fun BillRow(
    summary: RecurringSummary,
    account: Account?,
    categoryName: String?,
    todayLabel: String?,
    onClick: () -> Unit,
    onPay: () -> Unit,
) {
    val palette = LocalPsychePalette.current
    val statusColor = when (summary.status) {
        BillStatus.OVERDUE -> palette.danger
        BillStatus.DUE_TODAY -> palette.alert
        BillStatus.DUE_SOON -> palette.accentText
        BillStatus.UPCOMING -> palette.faint
    }
    val meta = listOfNotNull(
        summary.cadenceLabel,
        account?.name ?: "Account archived",
        categoryName,
    ).joinToString(" \u00B7 ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = summary.payment.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.onGround,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (summary.status != BillStatus.UPCOMING) {
                    Spacer(Modifier.width(7.dp))
                    Stamp(
                        text = summary.dueLabel,
                        color = statusColor,
                        borderColor = statusColor.copy(alpha = 0.55f),
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            MonoText(
                text = meta.uppercase(Locale.US),
                color = palette.faint,
                style = PassType.monoMicro.copy(fontSize = 7.sp),
            )
            Spacer(Modifier.height(3.dp))
            MonoText(
                text = "NEXT ${Formats.shortDateWithYear(summary.nextDueAt)}" +
                    (todayLabel?.let { " \u00B7 $it" } ?: ""),
                color = statusColor,
                style = PassType.monoMicro.copy(fontSize = 7.sp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = Money.formatPeso(summary.payment.amountCents),
                style = PassType.monoData.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                color = palette.onGround,
                maxLines = 1,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "PAY",
                style = PassType.monoLabel.copy(fontSize = 8.sp),
                color = palette.accentText,
                modifier = Modifier
                    .clickable(role = Role.Button, onClick = onPay)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
    }
    Hairline(color = palette.boardLine)
}
