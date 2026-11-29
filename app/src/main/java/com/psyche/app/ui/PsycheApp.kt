package com.psyche.app.ui

import android.appwidget.AppWidgetManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.psyche.app.R
import com.psyche.app.notifications.BillReminderScheduler
import com.psyche.app.data.Account
import com.psyche.app.data.AccountType
import com.psyche.app.data.QuickTransaction
import com.psyche.app.data.RecurringPayment
import com.psyche.app.data.SavingsGoal
import com.psyche.app.data.TransactionType
import com.psyche.app.ui.capture.CaptureContent
import com.psyche.app.ui.components.PsycheBottomBar
import com.psyche.app.ui.components.TopFeedbackBanner
import com.psyche.app.ui.screens.AccountsScreen
import com.psyche.app.ui.screens.ActivityScreen
import com.psyche.app.ui.screens.BillsScreen
import com.psyche.app.ui.screens.DebtDetailScreen
import com.psyche.app.ui.screens.DebtsScreen
import com.psyche.app.ui.screens.DtrScreen
import com.psyche.app.ui.screens.HomeScreen
import com.psyche.app.ui.sheets.AccountEditorSheet
import com.psyche.app.ui.sheets.BillDetailSheet
import com.psyche.app.ui.sheets.BillEditorSheet
import com.psyche.app.ui.sheets.CategoriesSheet
import com.psyche.app.ui.sheets.ContributionSheet
import com.psyche.app.ui.sheets.DebtEditorSheet
import com.psyche.app.ui.sheets.DebtPaymentSheet
import com.psyche.app.ui.sheets.EntryDetailSheet
import com.psyche.app.ui.sheets.ExportSheet
import com.psyche.app.ui.sheets.GoalEditorSheet
import com.psyche.app.ui.sheets.GoalReleaseSheet
import com.psyche.app.ui.sheets.LedgerChangesSheet
import com.psyche.app.ui.sheets.MoreSheet
import com.psyche.app.ui.sheets.QuickTransactionEditorSheet
import com.psyche.app.ui.sheets.QuickTransactionsSheet
import com.psyche.app.ui.sheets.ReconcileSheet
import com.psyche.app.ui.sheets.SettingsSheet
import com.psyche.app.ui.sheets.TransferSheet
import com.psyche.app.ui.sheets.WorkEntrySheet
import com.psyche.app.ui.sheets.WorkSalarySheet
import com.psyche.app.ui.sheets.WriteOffSheet
import com.psyche.app.ui.theme.LocalPsychePalette
import com.psyche.app.util.ActivityRow
import com.psyche.app.util.GoalProgress
import com.psyche.app.util.PositionMath
import com.psyche.app.widget.QuickTransactionWidget
import com.psyche.app.widget.QuickWidgetRenderer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private sealed interface Overlay {
    data object Capture : Overlay
    data object Settings : Overlay
    data object Transfer : Overlay
    data object Categories : Overlay
    data object LedgerChanges : Overlay
    data object Export : Overlay
    data class AccountEditor(
        val accountId: Long?,
        val initialType: AccountType? = null,
    ) : Overlay
    data class Reconcile(val accountId: Long) : Overlay
    data class GoalEditor(val goalId: Long?) : Overlay
    data class GoalRelease(val goalId: Long) : Overlay
    data class Contribution(val goalId: Long) : Overlay
    data class DebtEditor(
        val accountId: Long?,
        val receivable: Boolean = false,
    ) : Overlay
    data class DebtDetail(val accountId: Long) : Overlay
    data class WriteOff(val accountId: Long) : Overlay
    data class DebtPayment(
        val accountId: Long,
        val collect: Boolean = false,
        val installmentIndex: Int? = null,
    ) : Overlay
    data class Entry(val row: ActivityRow) : Overlay
    data object QuickActions : Overlay
    data class QuickEditor(val quickId: Long?) : Overlay
    data class BillEditor(val billId: Long?) : Overlay
    data class BillDetail(val billId: Long) : Overlay
    data object More : Overlay
    data class WorkEditor(val entryId: Long?) : Overlay
    data object WorkSalary : Overlay
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PsycheApp(
    viewModel: FinanceViewModel,
    requestedTab: String? = null,
    onRequestedTabConsumed: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val palette = LocalPsychePalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingFeedback by remember { mutableStateOf<List<UiEvent>>(emptyList()) }
    var activeFeedback by remember { mutableStateOf<UiEvent?>(null) }
    var visibleFeedback by remember { mutableStateOf<UiEvent?>(null) }
    var tabName by rememberSaveable { mutableStateOf(MainTab.HOME.name) }
    val tab = MainTab.valueOf(tabName)
    var activityViewName by rememberSaveable { mutableStateOf(ActivityViewMode.LIST.name) }
    val activityView = ActivityViewMode.valueOf(activityViewName)
    var overlay by remember { mutableStateOf<Overlay?>(null) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshToday()
        scope.launch { runCatching { QuickWidgetRenderer.updateAll(context) } }
    }

    LaunchedEffect(
        state.settings.billRemindersEnabled,
        state.settings.billReminderHour,
        state.settings.billReminderMinute,
    ) {
        BillReminderScheduler.schedule(
            context = context,
            enabled = state.settings.billRemindersEnabled,
            hour = state.settings.billReminderHour,
            minute = state.settings.billReminderMinute,
        )
    }

    LaunchedEffect(requestedTab) {
        if (requestedTab == MainTab.BILLS.name) {
            tabName = MainTab.BILLS.name
            overlay = null
            onRequestedTabConsumed()
        }
    }

    fun copySummary() {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(
            ClipData.newPlainText(
                "Psyche balance summary",
                PositionMath.summaryText(
                    position = state.position,
                    balances = state.accountBalances,
                    goals = state.goals,
                    today = state.today,
                ),
            ),
        )
        viewModel.notify("Balance summary copied")
    }

    fun openBillEditor(billId: Long?) {
        if (state.snapshot.activeSpendAccounts.isEmpty()) {
            viewModel.notify("Add a cash, bank, or card account before adding a bill.")
            overlay = Overlay.AccountEditor(null)
        } else {
            overlay = Overlay.BillEditor(billId)
        }
    }

    fun addWidget() {
        val manager = AppWidgetManager.getInstance(context)
        val requested = if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            manager.isRequestPinAppWidgetSupported
        ) {
            runCatching {
                manager.requestPinAppWidget(
                    ComponentName(context, QuickTransactionWidget::class.java),
                    null,
                    null,
                )
            }.getOrDefault(false)
        } else {
            false
        }
        viewModel.notify(
            if (requested) {
                "Confirm the widget on your home screen"
            } else {
                "Long-press your home screen \u2192 Widgets \u2192 Psyche"
            },
        )
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            pendingFeedback = pendingFeedback + event
        }
    }

    LaunchedEffect(activeFeedback, pendingFeedback) {
        if (activeFeedback == null && pendingFeedback.isNotEmpty()) {
            activeFeedback = pendingFeedback.first()
            pendingFeedback = pendingFeedback.drop(1)
        }
    }

    LaunchedEffect(activeFeedback) {
        val current = activeFeedback ?: return@LaunchedEffect
        visibleFeedback = current
        delay(if (current.actionLabel != null) 6_000L else 3_500L)
        if (activeFeedback == current) activeFeedback = null
    }

    BackHandler(enabled = tab != MainTab.HOME && overlay == null) {
        tabName = MainTab.HOME.name
    }
    BackHandler(enabled = overlay is Overlay.DebtDetail) {
        overlay = null
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        containerColor = palette.ground,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            PsycheBottomBar(
                selected = tab,
                onSelect = {
                    tabName = it.name
                    overlay = null
                },
                onMore = { overlay = Overlay.More },
                moreSelected = tab == MainTab.WORK || overlay is Overlay.More,
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    if (tab == MainTab.DEBTS) {
                        overlay = Overlay.DebtEditor(null)
                    } else if (tab == MainTab.BILLS) {
                        openBillEditor(null)
                    } else if (tab == MainTab.WORK) {
                        overlay = Overlay.WorkEditor(null)
                    } else if (state.snapshot.activeSpendAccounts.isEmpty()) {
                        viewModel.notify("Add a starting account before logging money.")
                        overlay = Overlay.AccountEditor(null)
                    } else {
                        overlay = Overlay.Capture
                    }
                },
                modifier = Modifier.size(60.dp),
                shape = CircleShape,
                containerColor = palette.alert,
                contentColor = palette.onAlert,
                elevation = FloatingActionButtonDefaults.elevation(
                    defaultElevation = 8.dp,
                    pressedElevation = 12.dp,
                ),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_add),
                    contentDescription = when {
                        tab == MainTab.DEBTS -> "Add debt"
                        tab == MainTab.BILLS -> "Add bill"
                        tab == MainTab.WORK -> "Add work entry"
                        state.snapshot.activeSpendAccounts.isEmpty() -> "Add an account"
                        else -> "Log expense"
                    },
                    modifier = Modifier.size(26.dp),
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (tab) {
            MainTab.HOME -> HomeScreen(
                state = state,
                onRunQuick = viewModel::runQuickTransactionFromUi,
                onManageQuick = { overlay = Overlay.QuickActions },
                onCapture = { overlay = Overlay.Capture },
                onSettings = { overlay = Overlay.Settings },
                onOpenEntry = { overlay = Overlay.Entry(it) },
                onAddAccount = { overlay = Overlay.AccountEditor(null) },
                onAddCard = { overlay = Overlay.AccountEditor(null, AccountType.CREDIT) },
                onEditAccount = { overlay = Overlay.AccountEditor(it.id) },
                onAccounts = { tabName = MainTab.ACCOUNTS.name },
                onActivity = { tabName = MainTab.ACTIVITY.name },
                activityView = activityView,
                onActivityViewChange = { activityViewName = it.name },
                onBills = { tabName = MainTab.BILLS.name },
                onOpenBill = { overlay = Overlay.BillDetail(it.id) },
                onPayBill = { summary ->
                    scope.launch {
                        viewModel.payRecurringPayment(summary.payment).onFailure {
                            viewModel.notify(it.message ?: "Couldn't pay the bill.")
                        }
                    }
                },
                onCopySummary = ::copySummary,
            )

            MainTab.ACTIVITY -> ActivityScreen(
                state = state,
                onOpenEntry = { overlay = Overlay.Entry(it) },
                onSettings = { overlay = Overlay.Settings },
                onPreviousMonth = { viewModel.shiftActivityMonth(-1) },
                onNextMonth = { viewModel.shiftActivityMonth(1) },
                onResetMonth = viewModel::resetActivityMonth,
                onCapture = { overlay = Overlay.Capture },
                viewMode = activityView,
                onViewModeChange = { activityViewName = it.name },
            )

            MainTab.BILLS -> BillsScreen(
                state = state,
                onSettings = { overlay = Overlay.Settings },
                onAddBill = { openBillEditor(null) },
                onOpenBill = { overlay = Overlay.BillDetail(it.id) },
                onPayBill = { summary ->
                    scope.launch {
                        viewModel.payRecurringPayment(summary.payment).onFailure {
                            viewModel.notify(it.message ?: "Couldn't pay the bill.")
                        }
                    }
                },
                onRestoreBill = { bill ->
                    scope.launch {
                        viewModel.restoreRecurringPayment(bill).onFailure {
                            viewModel.notify(it.message ?: "Couldn't restore the bill.")
                        }
                    }
                },
            )

            MainTab.ACCOUNTS -> AccountsScreen(
                state = state,
                onSettings = { overlay = Overlay.Settings },
                onAddAccount = { overlay = Overlay.AccountEditor(null) },
                onTransfer = { overlay = Overlay.Transfer },
                onEditAccount = { overlay = Overlay.AccountEditor(it.id) },
                onRestoreAccount = { account ->
                    scope.launch { viewModel.restoreAccount(account) }
                },
                onAddGoal = { overlay = Overlay.GoalEditor(null) },
                onEditGoal = { overlay = Overlay.GoalEditor(it.id) },
                onContribute = { overlay = Overlay.Contribution(it.goal.id) },
                onRestoreGoal = { goal ->
                    scope.launch { viewModel.restoreGoal(goal) }
                },
            )

            MainTab.DEBTS -> DebtsScreen(
                state = state,
                onSettings = { overlay = Overlay.Settings },
                onAddDebt = { overlay = Overlay.DebtEditor(null) },
                onAddReceivable = { overlay = Overlay.DebtEditor(null, receivable = true) },
                onOpenDebt = { overlay = Overlay.DebtDetail(it.id) },
                onPay = { overlay = Overlay.DebtPayment(it.account.id) },
                onCollect = { overlay = Overlay.DebtPayment(it.account.id, collect = true) },
                onAccounts = { tabName = MainTab.ACCOUNTS.name },
                onRestoreAccount = { account ->
                    scope.launch { viewModel.restoreAccount(account) }
                },
                )

            MainTab.WORK -> DtrScreen(
                state = state,
                onSettings = { overlay = Overlay.Settings },
                onAddEntry = { overlay = Overlay.WorkEditor(null) },
                onOpenEntry = { overlay = Overlay.WorkEditor(it.id) },
                onReceiveSalary = { overlay = Overlay.WorkSalary },
                onUndoPayout = { payout ->
                    scope.launch {
                        viewModel.undoWorkSalary(payout.id)
                            .onFailure {
                                viewModel.notify(it.message ?: "Couldn't reverse the salary receipt.")
                            }
                    }
                },
                onPreviousMonth = { viewModel.shiftWorkMonth(-1) },
                onNextMonth = { viewModel.shiftWorkMonth(1) },
                onResetMonth = viewModel::resetWorkMonth,
            )
        }
        }
    }

    when (val current = overlay) {
        Overlay.Capture -> {
            ModalBottomSheet(
                onDismissRequest = { overlay = null },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = palette.ground,
                contentColor = palette.onGround,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(
                    topStart = 22.dp,
                    topEnd = 22.dp,
                ),
            ) {
                CaptureContent(
                    viewModel = viewModel,
                    state = state,
                    onDismiss = { overlay = null },
                    onTransfer = { overlay = Overlay.Transfer },
                )
            }
        }

        Overlay.Settings -> SettingsSheet(
            viewModel = viewModel,
            state = state,
            onCopySummary = ::copySummary,
            onManageQuickActions = { overlay = Overlay.QuickActions },
            onManageCategories = { overlay = Overlay.Categories },
            onAddWidget = ::addWidget,
            onExport = { overlay = Overlay.Export },
            onLedgerChanges = { overlay = Overlay.LedgerChanges },
            onDismiss = { overlay = null },
        )

        Overlay.Export -> ExportSheet(
            viewModel = viewModel,
            state = state,
            onDismiss = { overlay = Overlay.Settings },
        )

        Overlay.LedgerChanges -> LedgerChangesSheet(
            viewModel = viewModel,
            onDismiss = { overlay = Overlay.Settings },
        )

        Overlay.QuickActions -> QuickTransactionsSheet(
            viewModel = viewModel,
            quickTransactions = state.snapshot.quickTransactions,
            accounts = state.snapshot.activeSpendAccounts,
            categories = state.snapshot.activeCategories,
            onAdd = { overlay = Overlay.QuickEditor(null) },
            onEdit = { overlay = Overlay.QuickEditor(it.id) },
            onDismiss = { overlay = null },
        )

        is Overlay.QuickEditor -> {
            val quick: QuickTransaction? = current.quickId?.let { id ->
                state.snapshot.quickTransactions.firstOrNull { it.id == id }
            }
            if (current.quickId != null && quick == null) {
                overlay = Overlay.QuickActions
            } else {
                QuickTransactionEditorSheet(
                    viewModel = viewModel,
                    quick = quick,
                    accounts = state.snapshot.activeSpendAccounts,
                    categories = state.snapshot.activeCategories,
                    lastAccountId = state.settings.lastAccountId,
                    onDismiss = { overlay = Overlay.QuickActions },
                )
            }
        }

        Overlay.Categories -> CategoriesSheet(
            viewModel = viewModel,
            categories = state.snapshot.categories,
            onDismiss = { overlay = Overlay.Settings },
        )

        Overlay.Transfer -> TransferSheet(
            viewModel = viewModel,
            accounts = state.snapshot.activeAccounts,
            balances = state.accountBalances,
            lastAccountId = state.settings.lastAccountId,
            onDismiss = { overlay = null },
        )

        is Overlay.AccountEditor -> {
            val account: Account? = current.accountId?.let { id ->
                state.snapshot.accounts.firstOrNull { it.id == id }
            }
            AccountEditorSheet(
                viewModel = viewModel,
                account = account,
                balance = current.accountId?.let { id ->
                    state.accountBalances.firstOrNull { it.account.id == id }
                },
                initialType = current.initialType,
                onReconcile = { overlay = Overlay.Reconcile(it.id) },
                onDismiss = { overlay = null },
            )
        }

        is Overlay.Reconcile -> {
            val account = state.snapshot.accounts.firstOrNull { it.id == current.accountId }
            val balance = state.accountBalances.firstOrNull { it.account.id == current.accountId }
            if (account == null) {
                overlay = null
            } else {
                ReconcileSheet(
                    viewModel = viewModel,
                    account = account,
                    balance = balance,
                    onDismiss = { overlay = null },
                )
            }
        }

        is Overlay.GoalEditor -> {
            val goal: SavingsGoal? = current.goalId?.let { id ->
                state.snapshot.goals.firstOrNull { it.id == id }
            }
            GoalEditorSheet(
                viewModel = viewModel,
                goal = goal,
                savedCents = current.goalId?.let { id ->
                    state.goals.firstOrNull { it.goal.id == id }?.savedCents
                } ?: 0L,
                onRelease = { overlay = Overlay.GoalRelease(it.id) },
                onDismiss = { overlay = null },
            )
        }

        is Overlay.GoalRelease -> {
            val goal = state.goals.firstOrNull { it.goal.id == current.goalId }
            if (goal == null) {
                overlay = null
            } else {
                GoalReleaseSheet(
                    viewModel = viewModel,
                    goal = goal,
                    accounts = state.snapshot.activeLiquidAccounts,
                    lastAccountId = state.settings.lastAccountId,
                    onDismiss = { overlay = null },
                )
            }
        }

        is Overlay.Contribution -> {
            val goal: GoalProgress? = state.goals.firstOrNull { it.goal.id == current.goalId }
            if (goal == null) {
                overlay = null
            } else {
                ContributionSheet(
                    viewModel = viewModel,
                    goal = goal,
                    accounts = state.snapshot.activeLiquidAccounts,
                    balances = state.accountBalances,
                    lastAccountId = state.settings.lastAccountId,
                    onDismiss = { overlay = null },
                )
            }
        }

        is Overlay.DebtEditor -> {
            val account: Account? = current.accountId?.let { id ->
                state.snapshot.accounts.firstOrNull { it.id == id }
            }
            val summary = current.accountId?.let { id ->
                state.activeDebts.firstOrNull { it.account.id == id }
            }
            if (current.accountId != null && (account == null || summary == null)) {
                overlay = null
            } else {
                DebtEditorSheet(
                    viewModel = viewModel,
                    account = account,
                    summary = summary,
                    liquidAccounts = state.snapshot.activeLiquidAccounts,
                    existingAccounts = state.accountBalances
                        .filter {
                            it.account.isLiability &&
                                !it.account.isScheduledDebt &&
                                it.outstandingCents > 0
                        }
                        .map { it.account },
                    balances = state.accountBalances,
                    categories = state.snapshot.activeCategories,
                    defaultReceivable = current.receivable,
                    onDismiss = { overlay = null },
                )
            }
        }

        is Overlay.DebtDetail -> {
            val account = state.snapshot.accounts.firstOrNull { it.id == current.accountId }
            val summary = state.activeDebts.firstOrNull { it.account.id == current.accountId }
            if (account == null || summary == null) {
                overlay = null
            } else {
                DebtDetailScreen(
                    summary = summary,
                    onBack = { overlay = null },
                    onPay = { overlay = Overlay.DebtPayment(account.id) },
                    onCollect = { overlay = Overlay.DebtPayment(account.id, collect = true) },
                    onPayInstallment = { installment ->
                        overlay = Overlay.DebtPayment(
                            accountId = account.id,
                            collect = summary.isReceivable,
                            installmentIndex = installment.index,
                        )
                    },
                    onEdit = { overlay = Overlay.DebtEditor(account.id) },
                    onArchive = {
                        scope.launch {
                            viewModel.archiveAccount(account).onSuccess { overlay = null }
                        }
                    },
                    onWriteOff = { overlay = Overlay.WriteOff(account.id) },
                    onRestore = {
                        scope.launch {
                            viewModel.restoreAccount(account).onSuccess { overlay = null }
                        }
                    },
                )
            }
        }

        is Overlay.WriteOff -> {
            val summary = state.activeDebts.firstOrNull { it.account.id == current.accountId }
            if (summary == null) {
                overlay = null
            } else {
                WriteOffSheet(
                    viewModel = viewModel,
                    summary = summary,
                    onDismiss = { overlay = null },
                )
            }
        }

        is Overlay.DebtPayment -> {
            val summary = state.activeDebts.firstOrNull { it.account.id == current.accountId }
            if (summary == null) {
                overlay = null
            } else {
                DebtPaymentSheet(
                    viewModel = viewModel,
                    summary = summary,
                    liquidAccounts = state.snapshot.activeLiquidAccounts,
                    balances = state.accountBalances,
                    lastAccountId = state.settings.lastAccountId,
                    collect = current.collect,
                    installmentIndex = current.installmentIndex,
                    onDismiss = { overlay = null },
                )
            }
        }

        is Overlay.BillEditor -> {
            val bill: RecurringPayment? = current.billId?.let { id ->
                state.snapshot.recurringPayments.firstOrNull { it.id == id }
            }
            if (current.billId != null && bill == null) {
                overlay = null
            } else {
                BillEditorSheet(
                    viewModel = viewModel,
                    bill = bill,
                    accounts = state.snapshot.activeSpendAccounts,
                    categories = state.snapshot.activeCategories,
                    lastAccountId = state.settings.lastAccountId,
                    remindersEnabled = state.settings.billRemindersEnabled,
                    onDismiss = { overlay = null },
                )
            }
        }

        is Overlay.BillDetail -> {
            val summary = state.bills.firstOrNull { it.payment.id == current.billId }
            if (summary == null) {
                overlay = null
            } else {
                BillDetailSheet(
                    viewModel = viewModel,
                    summary = summary,
                    account = state.snapshot.accounts.firstOrNull {
                        it.id == summary.payment.accountId
                    },
                    categoryName = summary.payment.categoryId?.let { id ->
                        state.snapshot.categories.firstOrNull { it.id == id }?.name
                    },
                    history = state.snapshot.entries
                        .filter {
                            it.recurringPaymentId == summary.payment.id &&
                                it.type == TransactionType.EXPENSE
                        }
                        .sortedByDescending { it.occurredAt },
                    onEdit = { openBillEditor(summary.payment.id) },
                    onDismiss = { overlay = null },
                )
            }
        }

        Overlay.More -> MoreSheet(
            unpaidCents = state.workUnpaidCents,
            unpaidCount = state.workUnpaidCount,
            onOpenWork = {
                tabName = MainTab.WORK.name
                overlay = null
            },
            onOpenSettings = { overlay = Overlay.Settings },
            onDismiss = { overlay = null },
        )

        is Overlay.WorkEditor -> {
            val entry = current.entryId?.let { id ->
                state.snapshot.workEntries.firstOrNull { it.id == id }
            }
            if (current.entryId != null && entry == null) {
                overlay = null
            } else {
                val payout = entry?.payoutId?.let { id ->
                    state.snapshot.workPayouts.firstOrNull { it.id == id }
                }
                WorkEntrySheet(
                    viewModel = viewModel,
                    entry = entry,
                    payout = payout,
                    payoutAccountName = payout?.let { receipt ->
                        state.snapshot.accounts.firstOrNull { it.id == receipt.accountId }?.name
                    },
                    defaultDayRateCents = state.settings.workLastDayRateCents,
                    defaultDayMinutes = state.settings.workDayMinutes,
                    onDismiss = { overlay = null },
                    onUndoPayout = { receipt ->
                        scope.launch {
                            viewModel.undoWorkSalary(receipt.id)
                                .onFailure {
                                    viewModel.notify(
                                        it.message ?: "Couldn't reverse the salary receipt.",
                                    )
                                }
                        }
                    },
                )
            }
        }

        Overlay.WorkSalary -> WorkSalarySheet(
            viewModel = viewModel,
            unpaid = state.workUnpaid,
            accounts = state.snapshot.activeLiquidAccounts,
            lastAccountId = state.settings.lastAccountId,
            onDismiss = { overlay = null },
        )

        is Overlay.Entry -> EntryDetailSheet(
            viewModel = viewModel,
            row = current.row,
            state = state,
            onDismiss = { overlay = null },
        )

        null -> Unit
    }

    TopFeedbackBanner(
        visible = activeFeedback != null,
        message = (activeFeedback ?: visibleFeedback)?.message.orEmpty(),
        actionLabel = (activeFeedback ?: visibleFeedback)?.actionLabel,
        onAction = {
            val event = activeFeedback ?: visibleFeedback
            activeFeedback = null
            event?.followUp?.let(viewModel::handleFollowUp)
        },
        modifier = Modifier.align(Alignment.TopCenter),
    )
    }
}
