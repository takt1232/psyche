package com.psyche.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.psyche.app.data.Account
import com.psyche.app.data.AccountType
import com.psyche.app.data.Category
import com.psyche.app.data.DebtTerms
import com.psyche.app.data.FinanceRepository
import com.psyche.app.data.LedgerEntry
import com.psyche.app.data.QuickLogResult
import com.psyche.app.data.QuickTransaction
import com.psyche.app.data.RecurringPayment
import com.psyche.app.data.RecurringPaymentResult
import com.psyche.app.data.SavingsGoal
import com.psyche.app.data.SettingsKeys
import com.psyche.app.data.ThemeMode
import com.psyche.app.data.TransactionType
import com.psyche.app.data.WorkEntry
import com.psyche.app.data.WorkSalaryResult
import com.psyche.app.export.ExportRange
import com.psyche.app.util.Money
import com.psyche.app.util.PositionSummary
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class FinanceViewModel(
    private val repository: FinanceRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {

    private val activityMonth = MutableStateFlow(YearMonth.now(clock))
    private val workMonth = MutableStateFlow(YearMonth.now(clock))
    private val today = MutableStateFlow(LocalDate.now(clock))

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    private var lastDeleted: LedgerEntry? = null
    private var lastDeletedWork: WorkEntry? = null

    init {
        viewModelScope.launch {
            while (isActive) {
                val now = ZonedDateTime.now(clock)
                val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
                val waitMillis = Duration.between(now, nextMidnight).toMillis().coerceAtLeast(1_000L)
                delay(waitMillis + 1_000L)
                refreshToday()
            }
        }
    }

    val uiState: StateFlow<FinanceUiState> = combine(
        repository.snapshot,
        activityMonth,
        today,
        workMonth,
    ) { snapshot, activity, currentDay, currentWorkMonth ->
        FinanceStateBuilder.build(
            snapshot = snapshot,
            today = currentDay,
            activityMonth = activity,
            workMonth = currentWorkMonth,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = FinanceUiState(
            isLoading = true,
            today = LocalDate.now(clock),
            activityMonth = YearMonth.now(clock),
            workMonth = YearMonth.now(clock),
            position = PositionSummary.empty(LocalDate.now(clock)),
        ),
    )

    fun refreshToday() {
        val current = LocalDate.now(clock)
        val previous = today.value
        if (current == previous) return
        val previousMonth = YearMonth.from(previous)
        if (activityMonth.value == previousMonth) {
            activityMonth.value = YearMonth.from(current)
        }
        if (workMonth.value == previousMonth) {
            workMonth.value = YearMonth.from(current)
        }
        today.value = current
    }

    fun shiftActivityMonth(months: Long) {
        activityMonth.update { it.plusMonths(months) }
    }

    fun resetActivityMonth() {
        activityMonth.value = YearMonth.now(clock)
    }

    fun shiftWorkMonth(months: Long) {
        workMonth.update { it.plusMonths(months) }
    }

    fun resetWorkMonth() {
        workMonth.value = YearMonth.now(clock)
    }

    suspend fun recordCapture(
        draft: CaptureDraft,
        announce: Boolean = true,
    ): Result<Long> = runCatching {
        val id = when (draft.type) {
            CaptureType.EXPENSE -> repository.addExpense(
                amountCents = draft.amountCents,
                accountId = draft.accountId,
                categoryId = draft.categoryId,
                description = draft.note,
                occurredAt = draft.occurredAt,
                lightRow = true,
            )

            CaptureType.INCOME -> repository.addIncome(
                amountCents = draft.amountCents,
                accountId = draft.accountId,
                description = draft.note,
                occurredAt = draft.occurredAt,
                lightRow = true,
            )
        }
        if (announce) {
            val label = if (draft.type == CaptureType.EXPENSE) "Expense" else "Income"
            _events.emit(
                UiEvent(
                    message = "$label logged",
                    actionLabel = "UNDO",
                    followUp = SnackbarFollowUp.UndoCreate(id),
                ),
            )
        }
        id
    }

    suspend fun undoCaptured(entryId: Long): Result<Unit> = runCatching {
        repository.deleteEntry(entryId)
    }

    suspend fun changeCapturedCategory(entryId: Long, categoryId: Long?): Result<Unit> =
        runCatching {
            val entry = repository.snapshot
                .first()
                .entries
                .firstOrNull { it.id == entryId }
                ?: error("Entry not found.")
            repository.updateEntry(entry.copy(categoryId = categoryId))
        }

    suspend fun recordTransfer(
        amountCents: Long,
        fromAccountId: Long,
        toAccountId: Long?,
        goalId: Long?,
        note: String,
        occurredAt: Long = System.currentTimeMillis(),
    ): Result<Long> = runCatching {
        val id = repository.addTransfer(
            amountCents = amountCents,
            fromAccountId = fromAccountId,
            toAccountId = toAccountId,
            goalId = goalId,
            description = note,
            occurredAt = occurredAt,
            lightRow = true,
        )
        val snapshot = repository.snapshot.first()
        val toAccount = toAccountId?.let { destinationId ->
            snapshot.accounts.firstOrNull { it.id == destinationId }
        }
        val fromAccount = snapshot.accounts.firstOrNull { it.id == fromAccountId }
        val message = when {
            toAccount?.isLiability == true -> "Debt payment recorded"
            fromAccount?.type?.isReceivable == true -> "Collection recorded"
            toAccount?.type?.isReceivable == true -> "Lending recorded"
            else -> "Transfer recorded"
        }
        _events.emit(
            UiEvent(
                message = message,
                actionLabel = "UNDO",
                followUp = SnackbarFollowUp.UndoCreate(id),
            ),
        )
        id
    }

    suspend fun recordDebtPayment(
        debtAccountId: Long,
        fromAccountId: Long,
        principalCents: Long,
        interestCents: Long,
        note: String,
        occurredAt: Long = System.currentTimeMillis(),
    ): Result<Long> = runCatching {
        val id = repository.addDebtPayment(
            debtAccountId = debtAccountId,
            fromAccountId = fromAccountId,
            principalCents = principalCents,
            interestCents = interestCents,
            description = note,
            occurredAt = occurredAt,
            lightRow = true,
        )
        _events.emit(
            UiEvent(
                message = "Debt payment recorded",
                actionLabel = "UNDO",
                followUp = SnackbarFollowUp.UndoCreate(id),
            ),
        )
        id
    }

    suspend fun createDebt(draft: DebtDraft): Result<Long> = runCatching {
        val id = repository.addDebt(
            name = draft.name,
            type = draft.type,
            amountCents = draft.amountCents,
            originalPrincipalCents = draft.originalPrincipalCents,
            scheduleStartBalanceCents = draft.scheduleStartBalanceCents,
            downPaymentCents = draft.downPaymentCents,
            annualRateBps = draft.annualRateBps,
            interestMethod = draft.interestMethod,
            termMonths = draft.termMonths,
            firstDueAt = draft.firstDueAt,
            intervalCount = draft.intervalCount,
            intervalUnit = draft.intervalUnit,
            counterparty = draft.counterparty,
            origin = draft.origin,
            fundingAccountId = draft.fundingAccountId,
            existingAccountId = draft.existingAccountId,
            categoryId = draft.categoryId,
            description = draft.note,
            occurredAt = draft.occurredAt,
        )
        _events.emit(
            UiEvent(
                message = when {
                    draft.existingAccountId != null -> "Converted to installment"
                    draft.type.isReceivable -> "Receivable added"
                    else -> "Debt added"
                },
            ),
        )
        id
    }

    suspend fun updateDebt(account: Account, terms: DebtTerms?): Result<Unit> = runCatching {
        repository.updateDebt(account, terms)
        _events.emit(UiEvent("Debt updated"))
    }

    suspend fun updateEntry(
        entry: LedgerEntry,
        reason: String? = null,
        announce: Boolean = true,
    ): Result<Unit> = runCatching {
        repository.updateEntry(entry, reason)
        if (announce) _events.emit(UiEvent("Entry updated"))
    }

    fun markSeen(entry: LedgerEntry) {
        if (!entry.needsAttention) return
        viewModelScope.launch {
            repository.clearHighlight(entry.id)
        }
    }

    fun deleteEntry(entry: LedgerEntry, reason: String? = null) {
        viewModelScope.launch {
            runCatching { repository.deleteEntry(entry.id, reason) }
                .onSuccess {
                    lastDeleted = entry
                    _events.emit(
                        UiEvent(
                            message = "Entry deleted",
                            actionLabel = "UNDO",
                            followUp = SnackbarFollowUp.UndoDelete,
                        ),
                    )
                }
                .onFailure {
                    _events.emit(UiEvent(it.message ?: "Couldn't delete. Try again."))
                }
        }
    }

    suspend fun revisionsFor(entryId: Long) = runCatching {
        repository.revisionsFor(entryId)
    }

    suspend fun recentRevisions(limit: Int = 50) = runCatching {
        repository.recentRevisions(limit)
    }

    suspend fun buildExport(from: LocalDate, to: LocalDate): Result<ExportDocument> = runCatching {
        val zone = ZoneId.systemDefault()
        val range = ExportRange(from, to, zone)
        ExportDocument(
            fileName = range.suggestedFileName(),
            json = repository.exportJson(from, to, zone),
        )
    }

    fun handleFollowUp(followUp: SnackbarFollowUp) {
        when (followUp) {
            is SnackbarFollowUp.UndoCreate -> viewModelScope.launch {
                runCatching { repository.deleteEntry(followUp.entryId) }
                _events.emit(UiEvent("Entry removed"))
            }

            is SnackbarFollowUp.UndoRecurringPayment -> viewModelScope.launch {
                runCatching { repository.undoRecurringPayment(followUp.result) }
                    .onSuccess { _events.emit(UiEvent("Bill payment removed")) }
                    .onFailure { _events.emit(UiEvent("Couldn't undo the bill payment.")) }
            }

            SnackbarFollowUp.UndoDelete -> viewModelScope.launch {
                val deleted = lastDeleted
                if (deleted == null) {
                    _events.emit(UiEvent("Nothing to restore"))
                } else {
                    runCatching { repository.restoreEntry(deleted) }
                        .onSuccess {
                            lastDeleted = null
                            _events.emit(UiEvent("Entry restored"))
                        }
                        .onFailure { _events.emit(UiEvent("Couldn't restore. Try again.")) }
                }
            }

            SnackbarFollowUp.UndoWorkDelete -> viewModelScope.launch {
                val deleted = lastDeletedWork
                if (deleted == null) {
                    _events.emit(UiEvent("Nothing to restore"))
                } else {
                    runCatching { repository.restoreWorkEntry(deleted) }
                        .onSuccess {
                            lastDeletedWork = null
                            _events.emit(UiEvent("Work entry restored"))
                        }
                        .onFailure {
                            _events.emit(UiEvent(it.message ?: "Couldn't restore the work entry."))
                        }
                }
            }

            is SnackbarFollowUp.UndoWorkSalary -> viewModelScope.launch {
                undoWorkSalary(followUp.payoutId)
                    .onFailure {
                        _events.emit(UiEvent(it.message ?: "Couldn't reverse the salary receipt."))
                    }
            }

            is SnackbarFollowUp.OpenEntry -> Unit
        }
    }

    suspend fun createCategory(name: String): Result<Unit> = runCatching {
        repository.addCategory(name)
        _events.emit(UiEvent("Category added"))
    }

    suspend fun updateCategory(category: Category): Result<Unit> = runCatching {
        repository.updateCategory(category)
        _events.emit(UiEvent("Category updated"))
    }

    suspend fun archiveCategory(category: Category): Result<Unit> = runCatching {
        repository.setCategoryArchived(category.id, true)
        _events.emit(UiEvent("Category archived"))
    }

    suspend fun restoreCategory(category: Category): Result<Unit> = runCatching {
        repository.setCategoryArchived(category.id, false)
        _events.emit(UiEvent("Category restored"))
    }

    suspend fun createAccount(
        name: String,
        type: AccountType,
        openingBalanceCents: Long,
        creditLimitCents: Long,
        lastFour: String?,
    ): Result<Unit> = runCatching {
        repository.addAccount(name, type, openingBalanceCents, creditLimitCents, lastFour)
        _events.emit(UiEvent("Account added"))
    }

    suspend fun updateAccount(account: Account): Result<Unit> = runCatching {
        repository.updateAccount(account)
        _events.emit(UiEvent("Account updated"))
    }

    suspend fun reconcileAccount(
        accountId: Long,
        actualBalanceCents: Long,
        reason: String,
        note: String,
    ): Result<Long> = runCatching {
        val id = repository.reconcileAccount(
            accountId = accountId,
            actualBalanceCents = actualBalanceCents,
            reason = reason,
            note = note,
        )
        _events.emit(UiEvent("Balance reconciled"))
        id
    }

    suspend fun writeOffAccount(
        accountId: Long,
        reason: String,
        note: String,
    ): Result<Unit> = runCatching {
        repository.writeOffAccount(accountId, reason, note)
        _events.emit(UiEvent("Balance written off"))
    }

    suspend fun releaseGoal(
        goalId: Long,
        accountId: Long,
        amountCents: Long,
        note: String,
        closeGoal: Boolean = false,
    ): Result<Long> = runCatching {
        val id = repository.releaseGoalToAccount(
            goalId = goalId,
            toAccountId = accountId,
            amountCents = amountCents,
            description = note,
            closeGoal = closeGoal,
        )
        _events.emit(
            UiEvent(
                message = if (closeGoal) "Goal money returned and goal closed" else "Goal money returned",
                actionLabel = if (closeGoal) null else "UNDO",
                followUp = if (closeGoal) null else SnackbarFollowUp.UndoCreate(id),
            ),
        )
        id
    }

    suspend fun reverseBillPayment(payment: RecurringPayment): Result<Unit> = runCatching {
        repository.reverseLatestBillPayment(payment.id)
        _events.emit(UiEvent("Bill payment reversed"))
    }

    suspend fun archiveAccount(account: Account): Result<Unit> = runCatching {
        repository.setAccountArchived(account.id, true)
        _events.emit(UiEvent("Account archived"))
    }

    suspend fun restoreAccount(account: Account): Result<Unit> = runCatching {
        repository.setAccountArchived(account.id, false)
        _events.emit(UiEvent("Account restored"))
    }

    suspend fun createGoal(name: String, targetCents: Long): Result<Unit> = runCatching {
        repository.addGoal(name, targetCents)
        _events.emit(UiEvent("Savings goal added"))
    }

    suspend fun updateGoal(goal: SavingsGoal): Result<Unit> = runCatching {
        repository.updateGoal(goal)
        _events.emit(UiEvent("Savings goal updated"))
    }

    suspend fun archiveGoal(goal: SavingsGoal): Result<Unit> = runCatching {
        repository.setGoalArchived(goal.id, true)
        _events.emit(UiEvent("Savings goal archived"))
    }

    suspend fun restoreGoal(goal: SavingsGoal): Result<Unit> = runCatching {
        repository.setGoalArchived(goal.id, false)
        _events.emit(UiEvent("Savings goal restored"))
    }

    suspend fun contributeToGoal(
        amountCents: Long,
        accountId: Long,
        goalId: Long,
        note: String,
    ): Result<Long> = runCatching {
        val id = repository.contributeToGoal(amountCents, accountId, goalId, note)
        _events.emit(
            UiEvent(
                message = "Saved to goal",
                actionLabel = "UNDO",
                followUp = SnackbarFollowUp.UndoCreate(id),
            ),
        )
        id
    }

    suspend fun createQuickTransaction(
        label: String,
        type: TransactionType,
        amountCents: Long,
        accountId: Long,
        categoryId: Long?,
        note: String,
    ): Result<Unit> = runCatching {
        repository.addQuickTransaction(label, type, amountCents, accountId, categoryId, note)
        _events.emit(UiEvent("One-tap action added"))
    }

    suspend fun updateQuickTransaction(quick: QuickTransaction): Result<Unit> = runCatching {
        repository.updateQuickTransaction(quick)
        _events.emit(UiEvent("One-tap action updated"))
    }

    suspend fun archiveQuickTransaction(quick: QuickTransaction): Result<Unit> = runCatching {
        repository.setQuickTransactionArchived(quick.id, true)
        _events.emit(UiEvent("One-tap action archived"))
    }

    suspend fun restoreQuickTransaction(quick: QuickTransaction): Result<Unit> = runCatching {
        repository.setQuickTransactionArchived(quick.id, false)
        _events.emit(UiEvent("One-tap action restored"))
    }

    suspend fun runQuickTransaction(quick: QuickTransaction): Result<QuickLogResult> = runCatching {
        repository.runQuickTransaction(quick.id)
    }

    fun runQuickTransactionFromUi(quick: QuickTransaction) {
        viewModelScope.launch {
            runQuickTransaction(quick)
                .onSuccess { result ->
                    _events.emit(
                        UiEvent(
                            message = "${result.label} \u00B7 ${Money.formatPeso(result.amountCents)} logged",
                            actionLabel = "UNDO",
                            followUp = SnackbarFollowUp.UndoCreate(result.entryId),
                        ),
                    )
                }
                .onFailure {
                    _events.emit(UiEvent(it.message ?: "Couldn't log that one-tap action."))
                }
        }
    }

    suspend fun createRecurringPayment(draft: RecurringDraft): Result<Long> = runCatching {
        val id = repository.addRecurringPayment(
            name = draft.name,
            amountCents = draft.amountCents,
            accountId = draft.accountId,
            categoryId = draft.categoryId,
            note = draft.note,
            intervalCount = draft.intervalCount,
            intervalUnit = draft.intervalUnit,
            firstDueAt = draft.firstDueAt,
        )
        _events.emit(UiEvent("Recurring bill added"))
        id
    }

    suspend fun updateRecurringPayment(payment: RecurringPayment): Result<Unit> = runCatching {
        repository.updateRecurringPayment(payment)
        _events.emit(UiEvent("Recurring bill updated"))
    }

    suspend fun archiveRecurringPayment(payment: RecurringPayment): Result<Unit> = runCatching {
        repository.setRecurringArchived(payment.id, true)
        _events.emit(UiEvent("Recurring bill archived"))
    }

    suspend fun restoreRecurringPayment(payment: RecurringPayment): Result<Unit> = runCatching {
        repository.setRecurringArchived(payment.id, false)
        _events.emit(UiEvent("Recurring bill restored"))
    }

    suspend fun payRecurringPayment(
        payment: RecurringPayment,
        amountCents: Long? = null,
    ): Result<RecurringPaymentResult> = runCatching {
        val result = repository.payRecurring(
            paymentId = payment.id,
            amountCents = amountCents,
        )
        _events.emit(
            UiEvent(
                message = "${payment.name} paid",
                actionLabel = "UNDO",
                followUp = SnackbarFollowUp.UndoRecurringPayment(result),
            ),
        )
        result
    }

    suspend fun skipRecurringPayment(payment: RecurringPayment): Result<Unit> = runCatching {
        repository.skipRecurring(payment.id)
        _events.emit(UiEvent("Skipped one ${payment.intervalUnit.singular}"))
    }

    suspend fun skipMissedRecurringPayment(payment: RecurringPayment): Result<Unit> = runCatching {
        repository.skipMissedRecurring(payment.id)
        _events.emit(UiEvent("Skipped missed cycles"))
    }

    suspend fun createWorkEntry(
        client: String,
        task: String,
        startAt: Long,
        endAt: Long,
        dayRateCents: Long,
        dayMinutes: Int,
    ): Result<Long> = runCatching {
        val id = repository.addWorkEntry(
            client = client,
            task = task,
            startAt = startAt,
            endAt = endAt,
            dayRateCents = dayRateCents,
            dayMinutes = dayMinutes,
        )
        _events.emit(UiEvent("Work entry added"))
        id
    }

    suspend fun updateWorkEntry(entry: WorkEntry): Result<Unit> = runCatching {
        repository.updateWorkEntry(entry)
        _events.emit(UiEvent("Work entry updated"))
    }

    suspend fun deleteWorkEntry(entry: WorkEntry): Result<Unit> = runCatching {
        repository.deleteWorkEntry(entry.id)
        lastDeletedWork = entry
        _events.emit(
            UiEvent(
                message = "Work entry deleted",
                actionLabel = "UNDO",
                followUp = SnackbarFollowUp.UndoWorkDelete,
            ),
        )
    }

    suspend fun receiveWorkSalary(
        accountId: Long,
        note: String,
    ): Result<WorkSalaryResult> = runCatching {
        val result = repository.receiveWorkSalary(accountId, note)
        _events.emit(
            UiEvent(
                message = "Salary received \u00B7 ${Money.formatPeso(result.totalCents)}",
                actionLabel = "UNDO",
                followUp = SnackbarFollowUp.UndoWorkSalary(result.payoutId),
            ),
        )
        result
    }

    suspend fun undoWorkSalary(payoutId: Long): Result<Unit> = runCatching {
        repository.undoWorkSalary(payoutId)
        _events.emit(UiEvent("Salary receipt reversed"))
    }

    fun setWorkDayMinutes(minutes: Int) {
        viewModelScope.launch { repository.setWorkDayMinutes(minutes) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { repository.setThemeMode(mode) }
    }

    fun setBillRemindersEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setBillRemindersEnabled(enabled) }
    }

    fun setBillReminderDays(days: Int) {
        viewModelScope.launch { repository.setBillReminderDays(days) }
    }

    fun setBillReminderTime(hour: Int, minute: Int) {
        viewModelScope.launch { repository.setBillReminderTime(hour, minute) }
    }

    fun notify(message: String) {
        viewModelScope.launch { _events.emit(UiEvent(message)) }
    }

    fun requireEntryDefaults(): Pair<Long?, Long?> = Pair(
        uiState.value.settings.lastAccountId,
        uiState.value.settings.lastCategoryId,
    )

    fun setLastDefaults(accountId: Long, categoryId: Long?) {
        viewModelScope.launch {
            repository.setSetting(SettingsKeys.LAST_ACCOUNT_ID, accountId.toString())
            categoryId?.let { repository.setSetting(SettingsKeys.LAST_CATEGORY_ID, it.toString()) }
        }
    }

    fun transactionTypeForDisplay(entry: LedgerEntry): TransactionType = entry.type

    companion object {
        fun factory(repository: FinanceRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { FinanceViewModel(repository) }
        }
    }
}

/** A generated export ready to be written to the file the owner picks. */
data class ExportDocument(
    val fileName: String,
    val json: String,
)
