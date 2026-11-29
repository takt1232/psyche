package com.psyche.app.data

import androidx.room.RoomDatabase
import androidx.room.withTransaction
import com.psyche.app.export.ExportRange
import com.psyche.app.export.FinanceExport
import com.psyche.app.util.AccountBalance
import com.psyche.app.util.DebtMath
import com.psyche.app.util.LedgerMath
import com.psyche.app.util.LedgerRules
import com.psyche.app.util.Money
import com.psyche.app.util.RecurringMath
import com.psyche.app.util.WorkMath
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private data class LedgerPart(
    val accounts: List<AccountEntity>,
    val categories: List<CategoryEntity>,
    val entries: List<LedgerEntryEntity>,
    val debtTerms: List<DebtTermsEntity>,
    val settings: Map<String, String>,
)

class FinanceRepository(
    private val dao: FinanceDao,
    private val database: RoomDatabase? = null,
    private val now: () -> Long = System::currentTimeMillis,
    private val workDao: WorkDao? = null,
) {

    /** Serialises balance-checked writes so two fast widget taps cannot overdraw. */
    private val writeMutex = Mutex()

    private suspend fun <T> inTransaction(block: suspend () -> T): T =
        if (database == null) block() else database.withTransaction { block() }

    val snapshot: Flow<FinanceSnapshot> = combine(
        combine(
            dao.observeAccounts(),
            dao.observeCategories(),
            dao.observeEntries(),
            dao.observeDebtTerms(),
            dao.observeSettings(),
        ) { accounts, categories, entries, debtTerms, settings ->
            LedgerPart(
                accounts = accounts,
                categories = categories,
                entries = entries,
                debtTerms = debtTerms,
                settings = settings.associate { it.key to it.value },
            )
        },
        combine(
            dao.observeGoals(),
            dao.observeQuickTransactions(),
            dao.observeRecurringPayments(),
        ) { goals, quickTransactions, recurringPayments ->
            Triple(goals, quickTransactions, recurringPayments)
        },
        combine(
            workDao?.observeWorkEntries() ?: flowOf(emptyList<WorkEntryEntity>()),
            workDao?.observeWorkPayouts() ?: flowOf(emptyList<WorkPayoutEntity>()),
        ) { workEntries, workPayouts ->
            workEntries to workPayouts
        },
    ) { ledger, extras, work ->
        FinanceSnapshot(
            accounts = ledger.accounts.map { it.toDomain() },
            categories = ledger.categories.map { it.toDomain() },
            entries = ledger.entries.map { it.toDomain() },
            goals = extras.first.map { it.toDomain() },
            quickTransactions = extras.second.map { it.toDomain() },
            recurringPayments = extras.third.map { it.toDomain() },
            debtTerms = ledger.debtTerms.map { it.toDomain() },
            settings = FinanceSettings.from(ledger.settings),
            workEntries = work.first.map { it.toDomain() },
            workPayouts = work.second.map { it.toDomain() },
        )
    }

    suspend fun addExpense(
        amountCents: Long,
        accountId: Long,
        categoryId: Long?,
        description: String,
        occurredAt: Long = now(),
        lightRow: Boolean = true,
    ): Long = writeMutex.withLock {
        inTransaction {
            addExpenseLocked(
                amountCents = amountCents,
                accountId = accountId,
                categoryId = categoryId,
                description = description,
                occurredAt = occurredAt,
                lightRow = lightRow,
            )
        }
    }

    private suspend fun addExpenseLocked(
        amountCents: Long,
        accountId: Long,
        categoryId: Long?,
        description: String,
        occurredAt: Long,
        lightRow: Boolean,
        recurringPaymentId: Long? = null,
        recurringDueAt: Long? = null,
    ): Long {
        val source = accountBalanceFor(accountId)
        require(!source.account.archived) { "This account is closed. Choose an active account." }
        require(!source.account.type.isReceivable) {
            "Money owed to you cannot fund an expense."
        }
        require(!source.account.isScheduledDebt) {
            "Scheduled debts cannot fund everyday expenses."
        }
        require(amountCents <= source.availableToSpendCents) {
            availableMessage(source, source.availableToSpendCents)
        }
        return addEntry(
            type = TransactionType.EXPENSE,
            amountCents = amountCents,
            accountId = accountId,
            categoryId = categoryId,
            transferAccountId = null,
            goalId = null,
            description = description,
            occurredAt = occurredAt,
            lightRow = lightRow,
            recurringPaymentId = recurringPaymentId,
            recurringDueAt = recurringDueAt,
        )
    }

    suspend fun addIncome(
        amountCents: Long,
        accountId: Long,
        description: String,
        occurredAt: Long = now(),
        lightRow: Boolean = true,
    ): Long = writeMutex.withLock {
        inTransaction {
            addIncomeLocked(
                amountCents = amountCents,
                accountId = accountId,
                description = description,
                occurredAt = occurredAt,
                lightRow = lightRow,
            )
        }
    }

    private suspend fun addIncomeLocked(
        amountCents: Long,
        accountId: Long,
        description: String,
        occurredAt: Long,
        lightRow: Boolean,
    ): Long {
        val destination = accountBalanceFor(accountId)
        require(!destination.account.archived) { "This account is closed. Choose an active account." }
        require(destination.account.type.isLiquid) {
            "Income must land in a cash or bank account. Use Reconcile for a card credit or refund."
        }
        return addEntry(
            type = TransactionType.INCOME,
            amountCents = amountCents,
            accountId = accountId,
            categoryId = null,
            transferAccountId = null,
            goalId = null,
            description = description,
            occurredAt = occurredAt,
            lightRow = lightRow,
        )
    }

    suspend fun addTransfer(
        amountCents: Long,
        fromAccountId: Long,
        toAccountId: Long?,
        goalId: Long?,
        description: String,
        occurredAt: Long = now(),
        lightRow: Boolean = true,
    ): Long = writeMutex.withLock {
        inTransaction {
        require((toAccountId == null) != (goalId == null)) {
            "A transfer needs one destination."
        }
        require(toAccountId == null || toAccountId != fromAccountId) {
            "Choose two different accounts."
        }
        val source = accountBalanceFor(fromAccountId)
        require(!source.account.archived) { "This account is closed. Choose an active account." }
        require(source.account.type.canFundTransfers) {
            "Choose a cash, bank, or receivable account."
        }
        require(amountCents <= source.availableToMoveCents) {
            availableMessage(source, source.availableToMoveCents)
        }
        if (goalId != null) {
            require(source.account.type.isLiquid) {
                "Contribute to a goal from cash or a bank account."
            }
            require(dao.allGoals().any { it.id == goalId && !it.archived }) {
                "Choose an active savings goal."
            }
            val remaining = goalRemaining(goalId)
            require(amountCents <= remaining) {
                "This goal only needs ${Money.formatPeso(remaining)} more. Raise the target to save more."
            }
        }
        if (toAccountId != null) {
            val destination = accountBalanceFor(toAccountId)
            require(!destination.account.archived) {
                "This account is closed. Choose an active account."
            }
            require(!(source.account.isLiability && destination.account.isLiability)) {
                "Choose a cash or bank account to receive a drawdown."
            }
            require(!(source.account.isLiability && destination.account.type.isReceivable)) {
                "Money from a debt cannot fund money you lend."
            }
            require(!(source.account.type.isReceivable && destination.account.isLiability)) {
                "Collect the money before using it to pay a debt."
            }
            if (destination.account.isLiability) {
                require(destination.outstandingCents > 0) {
                    "This debt has no outstanding balance to pay."
                }
                require(amountCents <= destination.outstandingCents) {
                    "Only ${Money.formatPeso(destination.outstandingCents)} is outstanding on ${destination.account.name}."
                }
            }
            if (source.account.type.isReceivable) {
                require(destination.account.type.isLiquid) {
                    "Collecting must land in cash or a bank account."
                }
            }
        }
        addEntry(
            type = TransactionType.TRANSFER,
            amountCents = amountCents,
            accountId = fromAccountId,
            categoryId = null,
            transferAccountId = toAccountId,
            goalId = goalId,
            description = description,
            occurredAt = occurredAt,
            lightRow = lightRow,
        )
        }
    }

    /** Moves saved money out of a goal and back into a cash or bank account. */
    suspend fun releaseGoalToAccount(
        goalId: Long,
        toAccountId: Long,
        amountCents: Long,
        description: String = "",
        occurredAt: Long = now(),
        lightRow: Boolean = true,
        closeGoal: Boolean = false,
    ): Long = writeMutex.withLock {
        inTransaction {
            val goal = dao.allGoals().firstOrNull { it.id == goalId && !it.archived }
                ?: error("Choose an active savings goal.")
            val destination = accountBalanceFor(toAccountId)
            require(!destination.account.archived) {
                "This account is closed. Choose an active account."
            }
            require(destination.account.type.isLiquid) {
                "Release goal money into cash or a bank account."
            }
            val saved = LedgerMath.goalProgress(
                listOf(goal.toDomain()),
                dao.allEntries().map { it.toDomain() },
            ).firstOrNull()?.savedCents ?: 0L
            require(amountCents in 1..saved) {
                "This goal holds ${Money.formatPeso(saved)}. Enter an amount up to that."
            }
            val id = addEntry(
                type = TransactionType.TRANSFER,
                amountCents = amountCents,
                accountId = toAccountId,
                categoryId = null,
                transferAccountId = null,
                goalId = null,
                description = description.ifBlank { "Released from ${goal.name}" },
                occurredAt = occurredAt,
                lightRow = lightRow,
                fromGoalId = goalId,
            )
            if (closeGoal) {
                require(amountCents == saved) {
                    "Return the whole ${Money.formatPeso(saved)} before closing the goal."
                }
                dao.upsertGoal(goal.copy(archived = true))
            }
            id
        }
    }

    suspend fun contributeToGoal(
        amountCents: Long,
        accountId: Long,
        goalId: Long,
        description: String,
        occurredAt: Long = now(),
        lightRow: Boolean = true,
    ): Long {
        val goal = dao.allGoals().firstOrNull { it.id == goalId } ?: error("Savings goal not found.")
        return addTransfer(
            amountCents = amountCents,
            fromAccountId = accountId,
            toAccountId = null,
            goalId = goalId,
            description = description.ifBlank { "To ${goal.name}" },
            occurredAt = occurredAt,
            lightRow = lightRow,
        )
    }

    /**
     * Records a debt payment split into principal and interest. The principal is
     * a transfer, the interest is an expense, and only the interest moves the
     * net position. An interest-only payment is stored as an expense.
     */
    suspend fun addDebtPayment(
        debtAccountId: Long,
        fromAccountId: Long,
        principalCents: Long,
        interestCents: Long,
        description: String,
        occurredAt: Long = now(),
        lightRow: Boolean = true,
    ): Long = writeMutex.withLock {
        inTransaction {
        val debt = accountBalanceFor(debtAccountId)
        require(debt.account.isLiability) { "Choose a debt to pay." }
        require(debt.outstandingCents > 0) { "This debt has no outstanding balance." }
        require(principalCents in 0..debt.outstandingCents) {
            "Only ${Money.formatPeso(debt.outstandingCents)} is outstanding on ${debt.account.name}."
        }
        require(interestCents in 0..Money.MAX_AMOUNT_CENTS) { "Enter a valid interest amount." }
        val total = principalCents + interestCents
        require(total in 1..Money.MAX_AMOUNT_CENTS) {
            "Enter an amount between \u20B10.01 and \u20B1999,999.99."
        }
        val source = accountBalanceFor(fromAccountId)
        require(!source.account.archived) { "This account is closed. Choose an active account." }
        require(source.account.type.isLiquid) {
            "A debt payment must come from cash or a bank account."
        }
        require(total <= source.availableToMoveCents) {
            availableMessage(source, source.availableToMoveCents)
        }
        if (principalCents > 0) {
            addEntry(
                type = TransactionType.TRANSFER,
                amountCents = principalCents,
                accountId = fromAccountId,
                categoryId = null,
                transferAccountId = debtAccountId,
                goalId = null,
                description = description,
                occurredAt = occurredAt,
                lightRow = lightRow,
                interestCents = interestCents,
            )
        } else {
            addEntry(
                type = TransactionType.EXPENSE,
                amountCents = interestCents,
                accountId = fromAccountId,
                categoryId = null,
                transferAccountId = null,
                goalId = null,
                description = description,
                occurredAt = occurredAt,
                lightRow = lightRow,
            )
        }
        }
    }

    /**
     * Creates a debt or receivable. The origin decides how the opening balance
     * enters the ledger so a purchase, a cash borrowing, and an existing balance
     * never double count.
     */
    suspend fun addDebt(
        name: String,
        type: AccountType,
        amountCents: Long,
        originalPrincipalCents: Long,
        scheduleStartBalanceCents: Long = 0L,
        downPaymentCents: Long = 0L,
        annualRateBps: Int,
        interestMethod: InterestMethod,
        termMonths: Int,
        firstDueAt: Long,
        intervalCount: Int = 1,
        intervalUnit: RecurringIntervalUnit = RecurringIntervalUnit.MONTH,
        counterparty: String?,
        origin: DebtOrigin,
        fundingAccountId: Long?,
        existingAccountId: Long? = null,
        categoryId: Long?,
        description: String = "",
        occurredAt: Long = now(),
    ): Long = writeMutex.withLock {
        inTransaction {
        require(type.isLiability || type.isReceivable) { "Choose a debt type." }
        require(type != AccountType.CREDIT) { "Add credit cards from Accounts." }
        val clean = name.trim()
        require(clean.isNotEmpty()) { "Name the debt." }
        require(amountCents in 1..Money.MAX_DEBT_CENTS) {
            "Enter a debt amount up to \u20B1999,999,999.99."
        }
        require(originalPrincipalCents in 0..Money.MAX_DEBT_CENTS) {
            "Enter an original principal up to \u20B1999,999,999.99."
        }
        require(scheduleStartBalanceCents in 0..Money.MAX_DEBT_CENTS) {
            "Enter a schedule amount up to \u20B1999,999,999.99."
        }
        require(downPaymentCents in 0..Money.MAX_DEBT_CENTS) {
            "Enter a downpayment up to \u20B1999,999,999.99."
        }
        require(annualRateBps in 0..100_000) { "Enter a valid annual rate." }
        val scheduled = termMonths > 0
        if (scheduled) {
            require(termMonths in 1..600) { "Enter between 1 and 600 payments." }
            require(firstDueAt > 0) { "Choose the first due date." }
            require(intervalCount in RecurringMath.intervalLimits(intervalUnit)) {
                "Enter a valid repeat interval."
            }
        }
        if (type.hasSchedule) {
            require(scheduled) { "Enter the number of payments." }
        }
        require(occurredAt > 0) { "Choose a valid date." }
        when (origin) {
            DebtOrigin.PURCHASE -> require(type == AccountType.BNPL) {
                "Only an installment uses a new purchase."
            }

            DebtOrigin.BORROWED -> require(type.isLiability && !type.isReceivable) {
                "Only a debt can be borrowed."
            }

            DebtOrigin.LENT -> require(type.isReceivable) {
                "Choose money owed to you to record a loan you gave."
            }

            DebtOrigin.IN_PROGRESS -> require(type.hasSchedule) {
                "Only a loan or installment can be already in progress."
            }

            DebtOrigin.EXISTING -> Unit
        }
        if (origin != DebtOrigin.EXISTING && origin != DebtOrigin.IN_PROGRESS) {
            require(fundingAccountId != null || origin == DebtOrigin.PURCHASE) {
                "Choose the account for the money."
            }
        }
        val existingBalance = existingAccountId?.let { accountBalanceFor(it) }
        if (existingBalance != null) {
            require(existingBalance.account.isLiability && !existingBalance.account.isScheduledDebt) {
                "Choose an active credit or informal-debt account to convert."
            }
            require(existingBalance.outstandingCents > 0) {
                "This account has no outstanding balance to convert."
            }
            require(origin == DebtOrigin.IN_PROGRESS || origin == DebtOrigin.EXISTING) {
                "Only an existing balance can use an existing account."
            }
            if (existingBalance.account.isCredit) {
                require(dao.activeQuickTransactionsForAccount(existingBalance.account.id).isEmpty()) {
                    "This card is used by a one-tap action. Archive or edit that action first."
                }
            }
        }
        val effectiveAmount = existingBalance?.outstandingCents ?: amountCents
        if (existingBalance != null && origin == DebtOrigin.IN_PROGRESS) {
            require(amountCents == existingBalance.outstandingCents) {
                "The selected account balance is ${Money.formatPeso(existingBalance.outstandingCents)}, " +
                    "but the plan calculates ${Money.formatPeso(amountCents)}. " +
                    "Adjust the payments made or use a new account."
            }
        }
        val scheduleStart = scheduleStartBalanceCents.takeIf { it > 0 } ?: effectiveAmount
        require(scheduleStart >= effectiveAmount) {
            "The financed amount must be at least the remaining balance."
        }
        if (origin == DebtOrigin.IN_PROGRESS) {
            require(scheduleStart > effectiveAmount) {
                "An in-progress plan needs a financed amount above the remaining balance."
            }
        }
        val fundingBalance = when (origin) {
            DebtOrigin.BORROWED -> {
                val destination = accountBalanceFor(requireNotNull(fundingAccountId))
                require(destination.account.type.isLiquid) {
                    "Loan proceeds must land in cash or a bank account."
                }
                destination
            }

            DebtOrigin.LENT -> {
                val source = accountBalanceFor(requireNotNull(fundingAccountId))
                require(source.account.type.isLiquid) {
                    "Money you lend must come from cash or a bank account."
                }
                require(amountCents <= source.availableToMoveCents) {
                    availableMessage(source, source.availableToMoveCents)
                }
                source
            }

            DebtOrigin.PURCHASE, DebtOrigin.EXISTING, DebtOrigin.IN_PROGRESS -> null
        }

        val accountId = if (existingBalance != null) {
            dao.upsertAccount(
                existingBalance.account.copy(
                    name = clean,
                    type = type,
                    creditLimitCents = 0,
                    lastFour = null,
                    archived = false,
                    isDefault = false,
                    openingLocked = true,
                ).toEntity(),
            )
            existingBalance.account.id
        } else {
            val opening = when {
                origin == DebtOrigin.EXISTING && type.isLiability -> -effectiveAmount
                origin == DebtOrigin.EXISTING && type.isReceivable -> effectiveAmount
                origin == DebtOrigin.IN_PROGRESS -> -effectiveAmount
                else -> 0L
            }
            val all = dao.allAccounts()
            dao.upsertAccount(
                AccountEntity(
                    name = clean,
                    type = type.storage,
                    openingBalanceCents = opening,
                    creditLimitCents = 0,
                    lastFour = null,
                    sortOrder = (all.maxOfOrNull { it.sortOrder } ?: -1) + 1,
                    archived = false,
                    openingLocked = true,
                ),
            )
        }
        if (type.isLiability || type.isReceivable) {
            val withInterest = scheduled && !type.isReceivable
            dao.upsertDebtTerms(
                DebtTermsEntity(
                    accountId = accountId,
                    originalPrincipalCents = originalPrincipalCents.takeIf { it > 0 } ?: scheduleStart,
                    annualRateBps = if (withInterest && interestMethod != InterestMethod.ZERO) {
                        annualRateBps
                    } else {
                        0
                    },
                    interestMethod = if (withInterest) {
                        interestMethod.storage
                    } else {
                        InterestMethod.ZERO.storage
                    },
                    termMonths = if (scheduled) termMonths else 0,
                    firstDueAt = if (scheduled) firstDueAt else 0,
                    paymentsPerYear = DebtMath.periodsPerYear(
                        intervalUnit,
                        intervalCount.coerceAtLeast(1),
                    ).toInt().coerceAtLeast(1),
                    scheduleStartBalanceCents = scheduleStart,
                    scheduleStartAt = occurredAt,
                    counterparty = counterparty?.trim()?.takeIf { it.isNotBlank() },
                    downPaymentCents = downPaymentCents,
                    intervalCount = if (scheduled) intervalCount else 1,
                    intervalUnit = if (scheduled) intervalUnit.storage else RecurringIntervalUnit.MONTH.storage,
                ),
            )
        }

        val note = description.trim().ifBlank { clean }
        when (origin) {
            DebtOrigin.PURCHASE -> {
                dao.insertLightingEntry(
                    LedgerEntryEntity(
                        type = TransactionType.EXPENSE.storage,
                        amountCents = effectiveAmount,
                        accountId = accountId,
                        categoryId = categoryId,
                        transferAccountId = null,
                        goalId = null,
                        description = note,
                        occurredAt = occurredAt,
                        createdAt = now(),
                        needsAttention = true,
                    ),
                )
                lockAccounts(listOf(accountId))
            }

            DebtOrigin.BORROWED -> {
                val destinationId = requireNotNull(fundingBalance).account.id
                dao.insertLightingEntry(
                    LedgerEntryEntity(
                        type = TransactionType.TRANSFER.storage,
                        amountCents = effectiveAmount,
                        accountId = accountId,
                        categoryId = null,
                        transferAccountId = destinationId,
                        goalId = null,
                        description = note,
                        occurredAt = occurredAt,
                        createdAt = now(),
                        needsAttention = true,
                    ),
                )
                lockAccounts(listOf(accountId, destinationId))
            }

            DebtOrigin.LENT -> {
                val sourceId = requireNotNull(fundingBalance).account.id
                dao.insertLightingEntry(
                    LedgerEntryEntity(
                        type = TransactionType.TRANSFER.storage,
                        amountCents = effectiveAmount,
                        accountId = sourceId,
                        categoryId = null,
                        transferAccountId = accountId,
                        goalId = null,
                        description = note,
                        occurredAt = occurredAt,
                        createdAt = now(),
                        needsAttention = true,
                    ),
                )
                lockAccounts(listOf(sourceId, accountId))
            }

            DebtOrigin.EXISTING, DebtOrigin.IN_PROGRESS -> lockAccounts(listOf(accountId))
        }
        accountId
        }
    }

    suspend fun updateDebt(account: Account, terms: DebtTerms?) = writeMutex.withLock {
        inTransaction {
            val existing = dao.allAccounts().firstOrNull { it.id == account.id }
                ?: error("This debt no longer exists.")
            require(account.type == AccountType.fromStorage(existing.type)) {
                "A debt's type cannot change. Add a new debt instead."
            }
            require(account.openingBalanceCents == existing.openingBalanceCents) {
                "A debt's opening balance cannot be edited. Use a payment or write-off."
            }
            val clean = account.name.trim()
            require(clean.isNotEmpty()) { "Name the debt." }
            require(account.type.isLiability || account.type.isReceivable) { "Choose a debt account." }
            require(!account.isDefault) { "A debt cannot be the default account." }
            val balance = accountBalanceFor(account.id)
            val outstanding = if (balance.account.isLiability) {
                balance.outstandingCents
            } else {
                balance.balanceCents.coerceAtLeast(0L)
            }
            dao.upsertAccount(
                account.copy(
                    name = clean,
                    creditLimitCents = 0,
                    lastFour = null,
                    isDefault = false,
                    openingLocked = existing.openingLocked,
                ).toEntity(),
            )
            if (terms != null) {
                require(terms.termMonths in 0..600) { "Enter between 0 and 600 payments." }
                require(terms.annualRateBps in 0..100_000) { "Enter a valid annual rate." }
                require(terms.downPaymentCents >= 0) { "Enter a valid downpayment." }
                require(terms.intervalCount in RecurringMath.intervalLimits(terms.intervalUnit)) {
                    "Enter a valid repeat interval."
                }
                require(terms.originalPrincipalCents >= outstanding) {
                    "The original principal cannot be below the current balance."
                }
                if (terms.termMonths > 0) {
                    require(terms.firstDueAt > 0) { "Choose the first due date." }
                    if (outstanding > 0) {
                        require(terms.scheduleStartBalanceCents >= outstanding) {
                            "The schedule amount cannot be below the current balance."
                        }
                    }
                }
                val normalized = if (terms.termMonths == 0) {
                    terms.copy(
                        firstDueAt = 0,
                        intervalCount = 1,
                        intervalUnit = RecurringIntervalUnit.MONTH,
                    )
                } else if (account.type.isReceivable) {
                    terms.copy(
                        accountId = account.id,
                        annualRateBps = 0,
                        interestMethod = InterestMethod.ZERO,
                    )
                } else {
                    terms.copy(accountId = account.id)
                }
                dao.upsertDebtTerms(normalized.toEntity())
            }
        }
    }

    private fun availableMessage(balance: AccountBalance, availableCents: Long): String =
        if (balance.account.isCredit) {
            "Only ${Money.formatPeso(availableCents)} of credit is available on ${balance.account.name}."
        } else {
            "Only ${Money.formatPeso(availableCents)} is available in ${balance.account.name}."
        }

    private suspend fun addEntry(
        type: TransactionType,
        amountCents: Long,
        accountId: Long,
        categoryId: Long?,
        transferAccountId: Long?,
        goalId: Long?,
        description: String,
        occurredAt: Long,
        lightRow: Boolean,
        interestCents: Long = 0,
        recurringPaymentId: Long? = null,
        fromGoalId: Long? = null,
        recurringDueAt: Long? = null,
    ): Long {
        require(accountId > 0) { "Choose an account." }
        require(occurredAt > 0) { "Choose a valid date." }
        if (type == TransactionType.ADJUSTMENT) {
            require(amountCents != 0L) { "Enter an adjustment amount." }
            require(kotlin.math.abs(amountCents) <= Money.MAX_DEBT_CENTS) {
                "Enter a valid adjustment."
            }
            require(categoryId == null) { "An adjustment has no category." }
            require(transferAccountId == null) { "An adjustment has no destination." }
            require(goalId == null) { "An adjustment has no goal." }
            require(fromGoalId == null) { "An adjustment has no goal source." }
            require(interestCents == 0L) { "An adjustment has no interest." }
            require(recurringPaymentId == null) { "An adjustment is not a bill payment." }
        } else {
            require(amountCents in 1..Money.MAX_AMOUNT_CENTS) {
                "Enter an amount between \u20B10.01 and \u20B1999,999.99."
            }
            require(interestCents in 0..Money.MAX_AMOUNT_CENTS) {
                "Enter a valid interest amount."
            }
        }
        if (type == TransactionType.TRANSFER) {
            if (fromGoalId != null) {
                require(transferAccountId == null) { "A goal release lands in one account." }
                require(goalId == null) { "A goal release has no goal destination." }
                require(interestCents == 0L) { "A goal release cannot carry interest." }
            } else {
                require((transferAccountId == null) != (goalId == null)) {
                    "A transfer needs one destination."
                }
            }
        } else {
            require(transferAccountId == null) { "Only a transfer has a destination." }
            require(goalId == null) { "Only a transfer goes to a goal." }
            require(fromGoalId == null) { "Only a transfer comes from a goal." }
            require(interestCents == 0L) { "Only a debt payment carries interest." }
        }
        val entry = LedgerEntryEntity(
            type = type.storage,
            amountCents = amountCents,
            accountId = accountId,
            categoryId = categoryId,
            transferAccountId = transferAccountId,
            goalId = goalId,
            description = description.trim(),
            occurredAt = occurredAt,
            createdAt = now(),
            needsAttention = lightRow,
            interestCents = interestCents,
            recurringPaymentId = recurringPaymentId,
            fromGoalId = fromGoalId,
            recurringDueAt = recurringDueAt,
        )
        validateLedger(entry)
        val id = if (lightRow) dao.insertLightingEntry(entry) else dao.insertEntry(entry)
        lockAccounts(
            listOfNotNull(
                accountId,
                transferAccountId,
            ),
        )
        setSetting(SettingsKeys.LAST_ACCOUNT_ID, accountId.toString())
        categoryId?.let { setSetting(SettingsKeys.LAST_CATEGORY_ID, it.toString()) }
        return id
    }

    suspend fun updateEntry(
        entry: LedgerEntry,
        reason: String? = null,
    ) = writeMutex.withLock {
        inTransaction {
            val existingEntity = dao.entryFor(entry.id)
                ?: error("This entry no longer exists.")
            val existing = existingEntity.toDomain()
            require(entry.type == existing.type) {
                "An entry's type cannot change. Delete it and record the correct entry."
            }
            requireEditReason(existing, reason)
            val candidate = entry.copy(
                createdAt = existing.createdAt,
                recurringPaymentId = existing.recurringPaymentId,
                recurringDueAt = existing.recurringDueAt,
            )
            if (existing.recurringPaymentId != null) {
                require(candidate.occurredAt == existing.occurredAt) {
                    "A bill payment's date cannot change. Reverse it from the bill and pay again."
                }
            }
            val updated = if (candidate.type == TransactionType.ADJUSTMENT) {
                requireAdjustmentUnchanged(existing, candidate)
                candidate.copy(needsAttention = false)
            } else {
                validateUpdatedEntry(existing, candidate)
                candidate.copy(needsAttention = false)
            }
            require(updated.occurredAt > 0) { "Choose a valid date." }
            require(updated.occurredAt <= now()) { "Choose today or an earlier date." }
            validateLedger(updated.toEntity(), replacingEntryId = existing.id)
            if (contentChanged(existing, updated)) {
                dao.insertRevision(
                    revisionEntity(
                        entryId = existing.id,
                        action = EntryRevisionAction.EDIT,
                        reason = reason,
                        before = existing.toSnapshot(),
                        after = updated.toSnapshot(),
                    ),
                )
            }
            dao.updateEntry(updated.toEntity())
            lockAccounts(listOfNotNull(updated.accountId, updated.transferAccountId))
        }
    }

    /** Shared money-shape checks for an edited entry. */
    private suspend fun validateUpdatedEntry(existing: LedgerEntry, entry: LedgerEntry) {
        require(entry.accountId > 0) { "Choose an account." }
        if (entry.type == TransactionType.TRANSFER) {
            if (entry.fromGoalId != null) {
                require(entry.transferAccountId == null) { "A goal release lands in one account." }
                require(entry.goalId == null) { "A goal release has no goal destination." }
                require(entry.interestCents == 0L) { "A goal release cannot carry interest." }
                val destination = accountBalanceFor(entry.accountId, excludingEntryId = entry.id)
                require(!destination.account.archived) {
                    "This account is closed. Choose an active account."
                }
                require(destination.account.type.isLiquid) {
                    "Release goal money into cash or a bank account."
                }
                val goal = dao.allGoals().firstOrNull { it.id == entry.fromGoalId && !it.archived }
                    ?: error("Choose an active savings goal.")
                val saved = goalSaved(goal.id, excludingEntryId = entry.id)
                require(entry.amountCents <= saved) {
                    "This goal holds ${Money.formatPeso(saved)}. Enter an amount up to that."
                }
                return
            }
            require((entry.transferAccountId == null) xor (entry.goalId == null)) {
                "A transfer needs one destination."
            }
            require(entry.transferAccountId == null || entry.transferAccountId != entry.accountId) {
                "Choose two different accounts."
            }
            require(entry.goalId == null || entry.interestCents == 0L) {
                "A goal transfer cannot carry interest."
            }
            require(entry.interestCents == 0L || entry.transferAccountId != null) {
                "Interest only applies to a debt payment."
            }
            entry.transferAccountId?.takeIf { entry.interestCents > 0 }?.let { destinationId ->
                val destination = accountBalanceFor(destinationId, excludingEntryId = entry.id)
                require(destination.account.isLiability) {
                    "Interest only applies to a debt payment."
                }
            }
            val source = accountBalanceFor(entry.accountId, excludingEntryId = entry.id)
            require(!source.account.archived) {
                "This account is closed. Choose an active account."
            }
            val total = entry.amountCents + entry.interestCents
            if (source.account.isLiability) {
                require(!source.account.isCredit) {
                    "A credit card cannot be the source of a transfer."
                }
                val destinationId = entry.transferAccountId
                    ?: error("A drawdown needs a destination account.")
                val destination = accountBalanceFor(destinationId, excludingEntryId = entry.id)
                require(destination.account.type.isLiquid) {
                    "A drawdown must land in cash or a bank account."
                }
            } else {
                require(total <= source.availableToMoveCents) {
                    availableMessage(source, source.availableToMoveCents)
                }
            }
            entry.goalId?.let { goalId ->
                require(source.account.type.isLiquid) {
                    "Contribute to a goal from cash or a bank account."
                }
                require(dao.allGoals().any { it.id == goalId && !it.archived }) {
                    "Choose an active savings goal."
                }
                val remaining = goalRemaining(goalId, excludingEntryId = entry.id)
                require(entry.amountCents <= remaining) {
                    "This goal only needs ${Money.formatPeso(remaining)} more. Raise the target to save more."
                }
            }
            entry.transferAccountId?.let { destinationId ->
                val destination = accountBalanceFor(destinationId, excludingEntryId = entry.id)
                require(!destination.account.archived) {
                    "This account is closed. Choose an active account."
                }
                require(!(source.account.isLiability && destination.account.isLiability)) {
                    "Choose a cash or bank account to receive a drawdown."
                }
                if (destination.account.isLiability) {
                    require(destination.outstandingCents > 0) {
                        "This debt has no outstanding balance to pay."
                    }
                    require(entry.amountCents <= destination.outstandingCents) {
                        "Only ${Money.formatPeso(destination.outstandingCents)} is outstanding on ${destination.account.name}."
                    }
                }
                if (source.account.type.isReceivable) {
                    require(destination.account.type.isLiquid) {
                        "Collecting must land in cash or a bank account."
                    }
                }
            }
        } else {
            require(entry.categoryId == null || entry.type == TransactionType.EXPENSE) {
                "Only expenses use a category."
            }
            require(entry.interestCents == 0L) {
                "Only a debt payment carries interest."
            }
            require(entry.transferAccountId == null) { "Only a transfer has a destination." }
            require(entry.goalId == null) { "Only a transfer goes to a goal." }
            require(entry.fromGoalId == null) { "Only a transfer comes from a goal." }
            if (entry.type == TransactionType.EXPENSE) {
                val source = accountBalanceFor(entry.accountId, excludingEntryId = entry.id)
                require(!source.account.archived) {
                    "This account is closed. Choose an active account."
                }
                require(!source.account.type.isReceivable) {
                    "Money owed to you cannot fund an expense."
                }
                require(!source.account.isScheduledDebt) {
                    "Scheduled debts cannot fund everyday expenses."
                }
                require(entry.amountCents <= source.availableToSpendCents) {
                    availableMessage(source, source.availableToSpendCents)
                }
            }
            if (entry.type == TransactionType.INCOME) {
                val destination = accountBalanceFor(entry.accountId, excludingEntryId = entry.id)
                require(!destination.account.archived) {
                    "This account is closed. Choose an active account."
                }
                require(destination.account.type.isLiquid) {
                    "Income must land in a cash or bank account. Use Reconcile for a card credit or refund."
                }
            }
        }
    }

    private fun requireAdjustmentUnchanged(existing: LedgerEntry, updated: LedgerEntry) {
        val changed = existing.copy(description = updated.description, needsAttention = updated.needsAttention)
        require(changed == updated) {
            "An adjustment's amount, account, and date cannot be edited. Delete it and reconcile again."
        }
    }

    private fun requireEditReason(existing: LedgerEntry, reason: String?) {
        if (now() - existing.createdAt > ENTRY_EDIT_WINDOW_MS && reason.isNullOrBlank()) {
            throw IllegalArgumentException(
                "This entry is more than 24 hours old. Choose a reason before changing it.",
            )
        }
    }

    suspend fun deleteEntry(id: Long, reason: String? = null) = writeMutex.withLock {
        inTransaction {
            val existing = dao.entryFor(id)?.toDomain()
                ?: error("This entry no longer exists.")
            require(existing.recurringPaymentId == null) {
                "Reverse this bill payment from the Bills tab so the schedule stays correct."
            }
            requireEditReason(existing, reason)
            dao.insertRevision(
                revisionEntity(
                    entryId = existing.id,
                    action = EntryRevisionAction.DELETE,
                    reason = reason,
                    before = existing.toSnapshot(),
                    after = null,
                ),
            )
            dao.deleteEntry(id)
        }
    }

    suspend fun restoreEntry(entry: LedgerEntry) = writeMutex.withLock {
        inTransaction {
            validateLedger(entry.toEntity())
            dao.restoreEntry(entry.toEntity())
            dao.insertRevision(
                revisionEntity(
                    entryId = entry.id,
                    action = EntryRevisionAction.RESTORE,
                    reason = null,
                    before = null,
                    after = entry.toSnapshot(),
                ),
            )
            lockAccounts(listOfNotNull(entry.accountId, entry.transferAccountId))
        }
    }

    suspend fun revisionsFor(entryId: Long): List<EntryRevision> =
        dao.revisionsFor(entryId).map { it.toDomain() }

    suspend fun recentRevisions(limit: Int = 50): List<EntryRevision> =
        dao.recentRevisions(limit.coerceIn(1, 200)).map { it.toDomain() }

    /**
     * Produces the complete, LLM-friendly JSON export for [from]..[to].
     * Dated rows are filtered; definitions and settings are included in full.
     */
    suspend fun exportJson(
        from: LocalDate,
        to: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String = inTransaction {
        val work = workDao
        FinanceExport.build(
            snapshot = FinanceSnapshot(
                accounts = dao.allAccounts().map { it.toDomain() },
                categories = dao.allCategories().map { it.toDomain() },
                entries = dao.allEntries().map { it.toDomain() },
                goals = dao.allGoals().map { it.toDomain() },
                quickTransactions = dao.allQuickTransactions().map { it.toDomain() },
                recurringPayments = dao.allRecurringPayments().map { it.toDomain() },
                debtTerms = dao.allDebtTerms().map { it.toDomain() },
                settings = FinanceSettings.from(
                    dao.allSettings().associate { it.key to it.value },
                ),
                workEntries = work?.allWorkEntries()?.map { it.toDomain() }.orEmpty(),
                workPayouts = work?.allWorkPayouts()?.map { it.toDomain() }.orEmpty(),
            ),
            revisions = dao.allRevisions().map { it.toDomain() },
            range = ExportRange(from, to, zone),
            generatedAt = now(),
        )
    }

    private fun revisionEntity(
        entryId: Long,
        action: EntryRevisionAction,
        reason: String?,
        before: EntrySnapshot?,
        after: EntrySnapshot?,
    ): EntryRevisionEntity = EntryRevisionEntity(
        entryId = entryId,
        action = action.storage,
        reason = reason?.trim()?.takeIf { it.isNotBlank() },
        changedAt = now(),
        beforeType = before?.type?.storage,
        beforeAmountCents = before?.amountCents,
        beforeInterestCents = before?.interestCents,
        beforeAccountId = before?.accountId,
        beforeTransferAccountId = before?.transferAccountId,
        beforeGoalId = before?.goalId,
        beforeFromGoalId = before?.fromGoalId,
        beforeCategoryId = before?.categoryId,
        beforeDescription = before?.description,
        beforeOccurredAt = before?.occurredAt,
        afterType = after?.type?.storage,
        afterAmountCents = after?.amountCents,
        afterInterestCents = after?.interestCents,
        afterAccountId = after?.accountId,
        afterTransferAccountId = after?.transferAccountId,
        afterGoalId = after?.goalId,
        afterFromGoalId = after?.fromGoalId,
        afterCategoryId = after?.categoryId,
        afterDescription = after?.description,
        afterOccurredAt = after?.occurredAt,
    )

    private fun contentChanged(before: LedgerEntry, after: LedgerEntry): Boolean =
        before.type != after.type ||
            before.amountCents != after.amountCents ||
            before.interestCents != after.interestCents ||
            before.accountId != after.accountId ||
            before.transferAccountId != after.transferAccountId ||
            before.goalId != after.goalId ||
            before.fromGoalId != after.fromGoalId ||
            before.categoryId != after.categoryId ||
            before.description != after.description ||
            before.occurredAt != after.occurredAt

    suspend fun clearHighlight(id: Long) {
        dao.clearHighlight(id)
    }

    suspend fun clearAllHighlights() {
        dao.clearHighlights()
    }

    private suspend fun lockAccounts(ids: Collection<Long>) {
        val distinct = ids.filter { it > 0L }.distinct()
        if (distinct.isNotEmpty()) dao.markOpeningLocked(distinct)
    }

    private suspend fun validateLedger(
        proposed: LedgerEntryEntity?,
        replacingEntryId: Long? = null,
    ) {
        if (proposed?.type == TransactionType.ADJUSTMENT.storage) return
        val accounts = dao.allAccounts().map { it.toDomain() }
        val goals = dao.allGoals().map { it.toDomain() }
        val entries = dao.allEntries()
            .map { it.toDomain() }
            .filterNot { replacingEntryId != null && it.id == replacingEntryId }
        val proposedDomain = proposed?.toDomain()
        LedgerRules.requireValid(
            accounts = accounts,
            goals = goals,
            entries = entries + listOfNotNull(proposedDomain),
            proposed = proposedDomain,
            now = now(),
        )
    }

    private suspend fun accountBalanceFor(
        accountId: Long,
        excludingEntryId: Long? = null,
    ): AccountBalance {
        val accounts = dao.allAccounts().map { it.toDomain() }
        val entries = dao.allEntries()
            .map { it.toDomain() }
            .filterNot { excludingEntryId != null && it.id == excludingEntryId }
        return LedgerMath.accountBalances(accounts, entries)
            .firstOrNull { it.account.id == accountId }
            ?: error("Account not found.")
    }

    private suspend fun goalSaved(
        goalId: Long,
        excludingEntryId: Long? = null,
    ): Long {
        val goal = dao.allGoals().firstOrNull { it.id == goalId }?.toDomain()
            ?: error("Savings goal not found.")
        val entries = dao.allEntries()
            .map { it.toDomain() }
            .filterNot { excludingEntryId != null && it.id == excludingEntryId }
        return LedgerMath.goalProgress(listOf(goal), entries)
            .firstOrNull()
            ?.savedCents
            ?: 0L
    }

    private suspend fun goalRemaining(
        goalId: Long,
        excludingEntryId: Long? = null,
    ): Long {
        val goal = dao.allGoals().firstOrNull { it.id == goalId }?.toDomain()
            ?: error("Savings goal not found.")
        val saved = goalSaved(goalId, excludingEntryId)
        return (goal.targetCents - saved).coerceAtLeast(0)
    }

    suspend fun addCategory(name: String): Long {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "Name the category." }
        val existing = dao.allCategories()
        require(existing.none { it.name.equals(clean, ignoreCase = true) }) {
            "A category with that name already exists."
        }
        return dao.upsertCategory(
            CategoryEntity(
                name = clean,
                sortOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1,
                archived = false,
            ),
        )
    }

    suspend fun updateCategory(category: Category) {
        val clean = category.name.trim()
        require(clean.isNotEmpty()) { "Name the category." }
        val existing = dao.allCategories()
        require(existing.none { it.id != category.id && it.name.equals(clean, ignoreCase = true) }) {
            "A category with that name already exists."
        }
        dao.upsertCategory(category.copy(name = clean).toEntity())
    }

    suspend fun setCategoryArchived(id: Long, archived: Boolean) {
        val current = dao.allCategories().firstOrNull { it.id == id } ?: return
        dao.upsertCategory(current.copy(archived = archived))
    }

    suspend fun addAccount(
        name: String,
        type: AccountType,
        openingBalanceCents: Long,
        creditLimitCents: Long,
        lastFour: String?,
    ): Long {
        val clean = name.trim()
        val cleanLastFour = lastFour?.takeIf { it.isNotBlank() }?.takeLast(4)
        require(clean.isNotEmpty()) { "Name the account." }
        require(type == AccountType.CASH || type == AccountType.DEBIT_EWALLET || type == AccountType.CREDIT) {
            "Add loans, installments, informal debt, and receivables from the Debts tab."
        }
        require(
            if (type == AccountType.CREDIT) {
                openingBalanceCents in -Money.MAX_AMOUNT_CENTS..Money.MAX_AMOUNT_CENTS
            } else {
                openingBalanceCents in 0..Money.MAX_AMOUNT_CENTS
            },
        ) {
            "Enter an opening balance up to \u20B1999,999.99."
        }
        require(
            if (type == AccountType.CREDIT) {
                creditLimitCents in 1..Money.MAX_AMOUNT_CENTS
            } else {
                creditLimitCents == 0L
            },
        ) {
            "Enter a credit limit up to \u20B1999,999.99."
        }
        require(cleanLastFour == null || (cleanLastFour.length == 4 && cleanLastFour.all(Char::isDigit))) {
            "Enter the last four card digits, or leave it blank."
        }
        val all = dao.allAccounts()
        return dao.upsertAccount(
            AccountEntity(
                name = clean,
                type = type.storage,
                openingBalanceCents = openingBalanceCents,
                creditLimitCents = if (type == AccountType.CREDIT) creditLimitCents else 0,
                lastFour = cleanLastFour,
                sortOrder = (all.maxOfOrNull { it.sortOrder } ?: -1) + 1,
                archived = false,
                openingLocked = true,
            ),
        )
    }

    suspend fun updateAccount(account: Account) = writeMutex.withLock {
        inTransaction {
            val current = dao.allAccounts().firstOrNull { it.id == account.id }?.toDomain()
                ?: error("This account no longer exists.")
            require(
                current.type == AccountType.CASH ||
                    current.type == AccountType.DEBIT_EWALLET ||
                    current.type == AccountType.CREDIT,
            ) {
                "Edit loans, installments, informal debt, and receivables from the Debts tab."
            }
            require(account.type == current.type) {
                "An account's type cannot change. Close it and add the correct account instead."
            }
            require(!current.isDefault || !account.archived) {
                "The default Cash account cannot be archived."
            }
            val clean = account.name.trim()
            val cleanLastFour = account.lastFour?.takeIf { it.isNotBlank() }?.takeLast(4)
            require(clean.isNotEmpty()) { "Name the account." }
            require(cleanLastFour == null || (cleanLastFour.length == 4 && cleanLastFour.all(Char::isDigit))) {
                "Enter the last four card digits, or leave it blank."
            }
            val opening = if (current.openingLocked) {
                require(account.openingBalanceCents == current.openingBalanceCents) {
                    "The opening balance is locked. Use Reconcile balance to correct it."
                }
                current.openingBalanceCents
            } else {
                require(
                    if (current.type == AccountType.CREDIT) {
                        account.openingBalanceCents in -Money.MAX_AMOUNT_CENTS..Money.MAX_AMOUNT_CENTS
                    } else {
                        account.openingBalanceCents in 0..Money.MAX_AMOUNT_CENTS
                    },
                ) {
                    "Enter an opening balance up to \u20B1999,999.99."
                }
                account.openingBalanceCents
            }
            val limit = if (current.type == AccountType.CREDIT) {
                val balance = accountBalanceFor(current.id)
                val outstanding = balance.outstandingCents
                require(account.creditLimitCents in 1..Money.MAX_AMOUNT_CENTS) {
                    "Enter a credit limit up to \u20B1999,999.99."
                }
                require(account.creditLimitCents >= outstanding) {
                    "The credit limit cannot be below the ${Money.formatPeso(outstanding)} outstanding."
                }
                account.creditLimitCents
            } else {
                0L
            }
            dao.upsertAccount(
                current.copy(
                    name = clean,
                    openingBalanceCents = opening,
                    creditLimitCents = limit,
                    lastFour = cleanLastFour,
                    openingLocked = true,
                ).toEntity(),
            )
        }
    }

    suspend fun setAccountArchived(id: Long, archived: Boolean) = writeMutex.withLock {
        inTransaction {
            val current = dao.allAccounts().firstOrNull { it.id == id } ?: return@inTransaction
            require(!current.isDefault || !archived) {
                "The default Cash account cannot be archived."
            }
            if (archived) {
                val balance = accountBalanceFor(id)
                require(balance.balanceCents == 0L) {
                    when {
                        balance.account.isLiability && balance.outstandingCents > 0 ->
                            "Settle this debt or write off the remaining " +
                                "${Money.formatPeso(balance.outstandingCents)} first."

                        balance.account.isLiability ->
                            "This card holds a ${Money.formatPeso(balance.balanceCents)} prepaid credit. " +
                                "Use it or reconcile it to zero first."

                        balance.account.type.isReceivable ->
                            "Collect the remaining ${Money.formatPeso(balance.balanceCents)} " +
                                "or write it off first."

                        else ->
                            "Move the remaining ${Money.formatPeso(balance.balanceCents)} out of " +
                                "${balance.account.name} first."
                    }
                }
                require(dao.activeQuickTransactionsForAccount(id).isEmpty()) {
                    "This account is used by a one-tap action. Archive or edit that action first."
                }
                require(dao.activeRecurringPaymentsForAccount(id).isEmpty()) {
                    "This account is used by a recurring bill. Archive or edit that bill first."
                }
            }
            dao.upsertAccount(current.copy(archived = archived))
        }
    }

    /**
     * Records a signed correction so the calculated balance matches reality.
     * The adjustment is a normal, visible row; the opening anchor never moves.
     */
    suspend fun reconcileAccount(
        accountId: Long,
        actualBalanceCents: Long,
        reason: String,
        note: String = "",
        occurredAt: Long = now(),
    ): Long = writeMutex.withLock {
        inTransaction {
            require(reason.isNotBlank()) { "Choose a reason for the correction." }
            val current = accountBalanceFor(accountId)
            require(!current.account.archived) {
                "This account is closed. Restore it before reconciling."
            }
            if (current.account.type.isLiability && !current.account.isCredit) {
                require(actualBalanceCents <= 0L) {
                    "A debt cannot be overpaid. Enter the remaining balance or zero."
                }
            }
            if (current.account.type.isReceivable) {
                require(actualBalanceCents >= 0L) {
                    "A receivable cannot be over-collected. Enter the amount still owed."
                }
            }
            val delta = actualBalanceCents - current.balanceCents
            require(delta != 0L) { "The balance already matches." }
            addEntry(
                type = TransactionType.ADJUSTMENT,
                amountCents = delta,
                accountId = accountId,
                categoryId = null,
                transferAccountId = null,
                goalId = null,
                description = listOf(reason.trim(), note.trim())
                    .filter { it.isNotBlank() }
                    .joinToString(" \u00B7 "),
                occurredAt = occurredAt,
                lightRow = true,
            )
        }
    }

    /**
     * Clears an uncollectible balance and closes the account in one honest move.
     * A liability write-off raises net; a receivable write-off leaves net alone.
     */
    suspend fun writeOffAccount(
        accountId: Long,
        reason: String,
        note: String = "",
    ) = writeMutex.withLock {
        inTransaction {
            require(reason.isNotBlank()) { "Choose a reason for the write-off." }
            val current = accountBalanceFor(accountId)
            require(current.account.isLiability || current.account.type.isReceivable) {
                "Only a debt or receivable can be written off."
            }
            require(current.balanceCents != 0L) { "There is nothing to write off." }
            val delta = -current.balanceCents
            addEntry(
                type = TransactionType.ADJUSTMENT,
                amountCents = delta,
                accountId = accountId,
                categoryId = null,
                transferAccountId = null,
                goalId = null,
                description = listOf("Write-off", reason.trim(), note.trim())
                    .filter { it.isNotBlank() }
                    .joinToString(" \u00B7 "),
                occurredAt = now(),
                lightRow = true,
            )
            val updated = dao.allAccounts().firstOrNull { it.id == accountId } ?: return@inTransaction
            dao.upsertAccount(updated.copy(archived = true))
        }
    }

    suspend fun addGoal(name: String, targetCents: Long): Long {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "Name the goal." }
        require(targetCents in 1..Money.MAX_AMOUNT_CENTS) {
            "Enter a target up to \u20B1999,999.99."
        }
        val all = dao.allGoals()
        return dao.upsertGoal(
            GoalEntity(
                name = clean,
                targetCents = targetCents,
                sortOrder = (all.maxOfOrNull { it.sortOrder } ?: -1) + 1,
                archived = false,
            ),
        )
    }

    suspend fun updateGoal(goal: SavingsGoal) {
        require(goal.targetCents in 1..Money.MAX_AMOUNT_CENTS) {
            "Enter a target up to \u20B1999,999.99."
        }
        dao.upsertGoal(goal.copy(name = goal.name.trim()).toEntity())
    }

    suspend fun setGoalArchived(id: Long, archived: Boolean) = writeMutex.withLock {
        inTransaction {
            val current = dao.allGoals().firstOrNull { it.id == id } ?: return@inTransaction
            if (archived) {
                val saved = goalSaved(id)
                require(saved == 0L) {
                    "Move the ${Money.formatPeso(saved)} saved in ${current.name} back to an account first."
                }
            }
            dao.upsertGoal(current.copy(archived = archived))
        }
    }

    suspend fun addQuickTransaction(
        label: String,
        type: TransactionType,
        amountCents: Long,
        accountId: Long,
        categoryId: Long?,
        note: String,
    ): Long {
        validateQuickTransaction(type, amountCents, accountId, categoryId, label)
        val all = dao.allQuickTransactions()
        require(all.count { !it.archived } < MAX_QUICK_ACTIONS) {
            "The widget has four slots. Archive one action first."
        }
        return dao.upsertQuickTransaction(
            QuickTransactionEntity(
                label = label.trim(),
                type = type.storage,
                amountCents = amountCents,
                accountId = accountId,
                categoryId = categoryId?.takeIf { type == TransactionType.EXPENSE },
                note = note.trim().take(80),
                sortOrder = (all.maxOfOrNull { it.sortOrder } ?: -1) + 1,
                archived = false,
            ),
        )
    }

    suspend fun updateQuickTransaction(quick: QuickTransaction) {
        require(quick.id > 0) { "Choose a one-tap action." }
        validateQuickTransaction(
            type = quick.type,
            amountCents = quick.amountCents,
            accountId = quick.accountId,
            categoryId = quick.categoryId,
            label = quick.label,
        )
        val all = dao.allQuickTransactions()
        val activeOthers = all.count { !it.archived && it.id != quick.id }
        if (!quick.archived) {
            require(activeOthers < MAX_QUICK_ACTIONS) {
                "The widget has four slots. Archive one action first."
            }
        }
        dao.upsertQuickTransaction(
            quick.copy(
                label = quick.label.trim(),
                categoryId = quick.categoryId?.takeIf { quick.type == TransactionType.EXPENSE },
                note = quick.note.trim().take(80),
            ).toEntity(),
        )
    }

    suspend fun setQuickTransactionArchived(id: Long, archived: Boolean) {
        val current = dao.allQuickTransactions().firstOrNull { it.id == id } ?: return
        if (!archived) {
            val activeOthers = dao.allQuickTransactions()
                .count { !it.archived && it.id != id }
            require(activeOthers < MAX_QUICK_ACTIONS) {
                "The widget has four slots. Archive one action first."
            }
        }
        dao.upsertQuickTransaction(current.copy(archived = archived))
    }

    suspend fun runQuickTransaction(id: Long): QuickLogResult {
        val quick = dao.allQuickTransactions()
            .firstOrNull { it.id == id && !it.archived }
            ?.toDomain()
            ?: error("This one-tap action is no longer available.")
        val account = dao.allAccounts().firstOrNull { it.id == quick.accountId && !it.archived }
            ?: error("The account for ${quick.label} is archived. Edit the action first.")
        val description = quick.note.ifBlank { quick.label }
        val entryId = when (quick.type) {
            TransactionType.EXPENSE -> addExpense(
                amountCents = quick.amountCents,
                accountId = account.id,
                categoryId = quick.categoryId,
                description = description,
                occurredAt = now(),
                lightRow = true,
            )

            TransactionType.INCOME -> addIncome(
                amountCents = quick.amountCents,
                accountId = account.id,
                description = description,
                occurredAt = now(),
                lightRow = true,
            )

            TransactionType.TRANSFER -> error("One-tap actions are expenses or income.")
            TransactionType.ADJUSTMENT -> error("One-tap actions are expenses or income.")
        }
        return QuickLogResult(
            entryId = entryId,
            label = quick.label,
            amountCents = quick.amountCents,
            type = quick.type,
        )
    }

    suspend fun addRecurringPayment(
        name: String,
        amountCents: Long,
        accountId: Long,
        categoryId: Long?,
        note: String,
        intervalCount: Int,
        intervalUnit: RecurringIntervalUnit,
        firstDueAt: Long,
    ): Long {
        validateRecurring(
            name = name,
            amountCents = amountCents,
            accountId = accountId,
            categoryId = categoryId,
            note = note,
            intervalCount = intervalCount,
            intervalUnit = intervalUnit,
            firstDueAt = firstDueAt,
        )
        val first = normalizeBillDate(firstDueAt)
        val all = dao.allRecurringPayments()
        return dao.upsertRecurringPayment(
            RecurringPaymentEntity(
                name = name.trim(),
                amountCents = amountCents,
                accountId = accountId,
                categoryId = categoryId,
                note = note.trim().take(80),
                intervalCount = intervalCount,
                intervalUnit = intervalUnit.storage,
                firstDueAt = first,
                nextDueAt = first,
                nextOccurrenceIndex = 0,
                lastPaidForDueAt = null,
                lastPaidAt = null,
                sortOrder = (all.maxOfOrNull { it.sortOrder } ?: -1) + 1,
                archived = false,
            ),
        )
    }

    suspend fun updateRecurringPayment(payment: RecurringPayment) {
        require(payment.id > 0) { "Choose a recurring bill." }
        validateRecurring(
            name = payment.name,
            amountCents = payment.amountCents,
            accountId = payment.accountId,
            categoryId = payment.categoryId,
            note = payment.note,
            intervalCount = payment.intervalCount,
            intervalUnit = payment.intervalUnit,
            firstDueAt = payment.firstDueAt,
        )
        val current = dao.recurringPaymentFor(payment.id)?.toDomain()
            ?: error("This recurring bill no longer exists.")
        val first = normalizeBillDate(payment.firstDueAt)
        val scheduleChanged = current.firstDueAt != first ||
            current.intervalCount != payment.intervalCount ||
            current.intervalUnit != payment.intervalUnit
        val updated = if (scheduleChanged) {
            val anchor = RecurringMath.localDate(first)
            val index = RecurringMath.indexOnOrAfter(
                anchor = anchor,
                unit = payment.intervalUnit,
                count = payment.intervalCount,
                date = RecurringMath.localDate(now()),
            )
            payment.copy(
                name = payment.name.trim(),
                note = payment.note.trim().take(80),
                firstDueAt = first,
                nextDueAt = RecurringMath.occurrenceAt(
                    payment.copy(firstDueAt = first),
                    index,
                ),
                nextOccurrenceIndex = index,
                lastPaidForDueAt = current.lastPaidForDueAt,
                lastPaidAt = current.lastPaidAt,
            )
        } else {
            payment.copy(
                name = payment.name.trim(),
                note = payment.note.trim().take(80),
                firstDueAt = current.firstDueAt,
                nextDueAt = current.nextDueAt,
                nextOccurrenceIndex = current.nextOccurrenceIndex,
                lastPaidForDueAt = current.lastPaidForDueAt,
                lastPaidAt = current.lastPaidAt,
                sortOrder = current.sortOrder,
            )
        }
        dao.upsertRecurringPayment(updated.toEntity())
    }

    suspend fun setRecurringArchived(id: Long, archived: Boolean) {
        val current = dao.recurringPaymentFor(id)?.toDomain() ?: return
        dao.upsertRecurringPayment(current.copy(archived = archived).toEntity())
    }

    /** Logs the bill's expense and advances exactly one occurrence. */
    suspend fun payRecurring(
        paymentId: Long,
        amountCents: Long? = null,
        occurredAt: Long = now(),
        lightRow: Boolean = true,
    ): RecurringPaymentResult = writeMutex.withLock {
        inTransaction {
        val current = dao.recurringPaymentFor(paymentId)?.toDomain()
            ?: error("This recurring bill no longer exists.")
        require(!current.archived) { "Restore this bill before paying it." }
        require(current.lastPaidForDueAt != current.nextDueAt) {
            "This occurrence is already paid."
        }
        val account = requireNotNull(
            dao.allAccounts().firstOrNull { it.id == current.accountId && !it.archived },
        ) {
            "The source account is archived. Edit this bill and choose another account."
        }
        val type = AccountType.fromStorage(account.type)
        require(type.isLiquid || type == AccountType.CREDIT) {
            "Choose an active cash, bank, or card account."
        }
        val paid = amountCents ?: current.amountCents
        require(paid in 1..Money.MAX_AMOUNT_CENTS) {
            "Enter an amount between \u20B10.01 and \u20B1999,999.99."
        }
        val entryId = addExpenseLocked(
            amountCents = paid,
            accountId = current.accountId,
            categoryId = current.categoryId,
            description = if (current.note.isBlank()) {
                current.name
            } else {
                "${current.name} \u00B7 ${current.note}"
            },
            occurredAt = occurredAt,
            lightRow = lightRow,
            recurringPaymentId = current.id,
            recurringDueAt = current.nextDueAt,
        )
        val nextIndex = current.nextOccurrenceIndex + 1
        dao.upsertRecurringPayment(
            current.copy(
                nextDueAt = RecurringMath.occurrenceAt(current, nextIndex),
                nextOccurrenceIndex = nextIndex,
                lastPaidForDueAt = current.nextDueAt,
                lastPaidAt = occurredAt,
            ).toEntity(),
        )
        RecurringPaymentResult(
            entryId = entryId,
            schedule = current,
            previousNextOccurrenceIndex = current.nextOccurrenceIndex,
            previousNextDueAt = current.nextDueAt,
            previousLastPaidForDueAt = current.lastPaidForDueAt,
            previousLastPaidAt = current.lastPaidAt,
        )
        }
    }

    suspend fun undoRecurringPayment(result: RecurringPaymentResult) = writeMutex.withLock {
        inTransaction {
            val deleted = dao.entryFor(result.entryId)?.toDomain()
            dao.deleteEntry(result.entryId)
            if (deleted != null) {
                dao.insertRevision(
                    revisionEntity(
                        entryId = deleted.id,
                        action = EntryRevisionAction.DELETE,
                        reason = "Undo bill payment",
                        before = deleted.toSnapshot(),
                        after = null,
                    ),
                )
            }
            val current = dao.recurringPaymentFor(result.schedule.id)?.toDomain() ?: return@inTransaction
            dao.upsertRecurringPayment(
                current.copy(
                    nextOccurrenceIndex = result.previousNextOccurrenceIndex,
                    nextDueAt = result.previousNextDueAt,
                    lastPaidForDueAt = result.previousLastPaidForDueAt,
                    lastPaidAt = result.previousLastPaidAt,
                ).toEntity(),
            )
        }
    }

    /** Reverses the most recent payment for a bill and restores its cycle. */
    suspend fun reverseLatestBillPayment(paymentId: Long, reason: String? = null) = writeMutex.withLock {
        inTransaction {
            val bill = dao.recurringPaymentFor(paymentId)?.toDomain()
                ?: error("This recurring bill no longer exists.")
            val entries = dao.entriesForRecurringPayment(paymentId)
                .map { it.toDomain() }
            val latest = entries.maxWithOrNull(
                compareBy<LedgerEntry> { it.createdAt }.thenBy { it.id },
            ) ?: error("This bill has no payment to reverse.")
            if (bill.lastPaidAt != latest.occurredAt) {
                error("Only the most recent bill payment can be reversed.")
            }
            val dueAt = latest.recurringDueAt
                ?: error("This payment predates the bill history. Adjust the bill schedule manually.")
            require(bill.lastPaidForDueAt == dueAt) {
                "Only the most recent bill payment can be reversed."
            }
            val index = recurringIndexFor(bill, dueAt)
            dao.insertRevision(
                revisionEntity(
                    entryId = latest.id,
                    action = EntryRevisionAction.DELETE,
                    reason = reason ?: "Bill payment reversed",
                    before = latest.toSnapshot(),
                    after = null,
                ),
            )
            dao.deleteEntry(latest.id)
            dao.upsertRecurringPayment(
                bill.copy(
                    nextDueAt = dueAt,
                    nextOccurrenceIndex = index,
                    lastPaidForDueAt = null,
                    lastPaidAt = null,
                ).toEntity(),
            )
        }
    }

    private fun recurringIndexFor(bill: RecurringPayment, dueAt: Long): Int {
        var index = 0
        while (index < 10_000 && RecurringMath.occurrenceAt(bill, index) < dueAt) {
            index++
        }
        return index
    }

    suspend fun skipRecurring(paymentId: Long): RecurringPayment = writeMutex.withLock {
        val current = dao.recurringPaymentFor(paymentId)?.toDomain()
            ?: error("This recurring bill no longer exists.")
        require(!current.archived) { "Restore this bill before skipping it." }
        val nextIndex = current.nextOccurrenceIndex + 1
        val updated = current.copy(
            nextDueAt = RecurringMath.occurrenceAt(current, nextIndex),
            nextOccurrenceIndex = nextIndex,
        )
        dao.upsertRecurringPayment(updated.toEntity())
        updated
    }

    /** Advances past every occurrence before today without logging money. */
    suspend fun skipMissedRecurring(paymentId: Long): RecurringPayment = writeMutex.withLock {
        val current = dao.recurringPaymentFor(paymentId)?.toDomain()
            ?: error("This recurring bill no longer exists.")
        require(!current.archived) { "Restore this bill before skipping it." }
        val nextIndex = RecurringMath.nextFutureIndex(current)
        val updated = current.copy(
            nextDueAt = RecurringMath.occurrenceAt(current, nextIndex),
            nextOccurrenceIndex = nextIndex,
        )
        dao.upsertRecurringPayment(updated.toEntity())
        updated
    }

    private suspend fun validateRecurring(
        name: String,
        amountCents: Long,
        accountId: Long,
        categoryId: Long?,
        note: String,
        intervalCount: Int,
        intervalUnit: RecurringIntervalUnit,
        firstDueAt: Long,
    ) {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "Name the recurring bill." }
        require(clean.length <= 40) { "Keep the bill name under 40 characters." }
        require(amountCents in 1..Money.MAX_AMOUNT_CENTS) {
            "Enter an amount between \u20B10.01 and \u20B1999,999.99."
        }
        require(intervalCount in RecurringMath.intervalLimits(intervalUnit)) {
            "Choose a valid repeat interval."
        }
        require(firstDueAt > 0) { "Choose the next due date." }
        require(note.trim().length <= 80) { "Keep the note under 80 characters." }
        require(dao.allAccounts().any { account ->
            account.id == accountId &&
                !account.archived &&
                (
                    AccountType.fromStorage(account.type).isLiquid ||
                        AccountType.fromStorage(account.type) == AccountType.CREDIT
                    )
        }) {
            "Choose an active cash, bank, or card account."
        }
        if (categoryId != null) {
            require(dao.allCategories().any { it.id == categoryId }) {
                "Choose a category from the list."
            }
        }
    }

    private fun normalizeBillDate(epochMillis: Long): Long {
        val zone = ZoneId.systemDefault()
        return RecurringMath.startOfDay(
            Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate(),
            zone,
        )
    }

    private suspend fun validateQuickTransaction(
        type: TransactionType,
        amountCents: Long,
        accountId: Long,
        categoryId: Long?,
        label: String,
    ) {
        require(type == TransactionType.EXPENSE || type == TransactionType.INCOME) {
            "One-tap actions are expenses or income."
        }
        val clean = label.trim()
        require(clean.isNotEmpty()) { "Name the one-tap action." }
        require(clean.length <= 24) { "Keep the one-tap label under 24 characters." }
        require(amountCents in 1..Money.MAX_AMOUNT_CENTS) {
            "Enter an amount between \u20B10.01 and \u20B1999,999.99."
        }
        require(dao.allAccounts().any { account ->
            val accountType = AccountType.fromStorage(account.type)
            account.id == accountId &&
                !account.archived &&
                if (type == TransactionType.INCOME) {
                    accountType.isLiquid
                } else {
                    accountType.isLiquid || accountType == AccountType.CREDIT
                }
        }) {
            if (type == TransactionType.INCOME) {
                "Income must land in an active cash or bank account."
            } else {
                "Choose an active cash, bank, or card account."
            }
        }
        if (categoryId != null) {
            require(type == TransactionType.EXPENSE) { "Only expenses use a category." }
            require(dao.allCategories().any { it.id == categoryId }) {
                "Choose a category from the list."
            }
        }
    }

    suspend fun setSetting(key: String, value: String) {
        dao.upsertSetting(SettingEntity(key, value))
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        setSetting(SettingsKeys.THEME_MODE, mode.storage)
    }

    suspend fun setBillRemindersEnabled(enabled: Boolean) {
        setSetting(SettingsKeys.BILL_REMINDERS_ENABLED, enabled.toString())
    }

    suspend fun setBillReminderDays(days: Int) {
        setSetting(SettingsKeys.BILL_REMINDER_DAYS, days.coerceIn(0, 30).toString())
    }

    suspend fun setBillReminderTime(hour: Int, minute: Int) {
        setSetting(SettingsKeys.BILL_REMINDER_HOUR, hour.coerceIn(0, 23).toString())
        setSetting(SettingsKeys.BILL_REMINDER_MINUTE, minute.coerceIn(0, 59).toString())
    }

    // ---- Work log (DTR) ----

    suspend fun addWorkEntry(
        client: String,
        task: String,
        startAt: Long,
        endAt: Long,
        dayRateCents: Long,
        dayMinutes: Int = WorkMath.DEFAULT_DAY_MINUTES,
    ): Long = writeMutex.withLock {
        val work = requireWorkDao()
        inTransaction {
            validateWorkEntry(client, task, startAt, endAt, dayRateCents, dayMinutes)
            val id = work.insertWorkEntry(
                WorkEntryEntity(
                    client = client.trim(),
                    task = task.trim(),
                    startAt = startAt,
                    endAt = endAt,
                    dayRateCents = dayRateCents,
                    dayMinutes = dayMinutes,
                    createdAt = now(),
                ),
            )
            setSetting(SettingsKeys.WORK_LAST_DAY_RATE_CENTS, dayRateCents.toString())
            id
        }
    }

    suspend fun updateWorkEntry(entry: WorkEntry) = writeMutex.withLock {
        val work = requireWorkDao()
        inTransaction {
            val existing = work.workEntryFor(entry.id)?.toDomain()
                ?: error("This work entry no longer exists.")
            require(existing.payoutId == null) {
                "This entry is already paid. Undo the salary receipt before changing it."
            }
            validateWorkEntry(
                client = entry.client,
                task = entry.task,
                startAt = entry.startAt,
                endAt = entry.endAt,
                dayRateCents = entry.dayRateCents,
                dayMinutes = entry.dayMinutes,
            )
            work.updateWorkEntry(
                entry.copy(
                    client = entry.client.trim(),
                    task = entry.task.trim(),
                    createdAt = existing.createdAt,
                    payoutId = null,
                ).toEntity(),
            )
            setSetting(SettingsKeys.WORK_LAST_DAY_RATE_CENTS, entry.dayRateCents.toString())
        }
    }

    suspend fun deleteWorkEntry(id: Long) = writeMutex.withLock {
        val work = requireWorkDao()
        inTransaction {
            val existing = work.workEntryFor(id)?.toDomain()
                ?: error("This work entry no longer exists.")
            require(existing.payoutId == null) {
                "This entry is already paid. Undo the salary receipt before deleting it."
            }
            work.deleteWorkEntry(id)
        }
    }

    suspend fun restoreWorkEntry(entry: WorkEntry) = writeMutex.withLock {
        val work = requireWorkDao()
        inTransaction {
            require(entry.payoutId == null) {
                "A paid entry cannot be restored as unpaid."
            }
            validateWorkEntry(
                client = entry.client,
                task = entry.task,
                startAt = entry.startAt,
                endAt = entry.endAt,
                dayRateCents = entry.dayRateCents,
                dayMinutes = entry.dayMinutes,
            )
            work.restoreWorkEntry(entry.toEntity())
        }
    }

    suspend fun setWorkDayMinutes(minutes: Int) {
        setSetting(
            SettingsKeys.WORK_DAY_MINUTES,
            minutes.coerceIn(60, WorkMath.MINUTES_PER_DAY).toString(),
        )
    }

    /**
     * Marks every unpaid work entry up to today as paid and posts one finance
     * income entry. The work rows, payout receipt, and income move together in
     * one transaction, so a failure can never mark work paid without the money.
     */
    suspend fun receiveWorkSalary(
        accountId: Long,
        note: String = "DTR salary",
    ): WorkSalaryResult = writeMutex.withLock {
        val work = requireWorkDao()
        inTransaction {
            val paidAt = now()
            val zone = ZoneId.systemDefault()
            val endOfToday = Instant.ofEpochMilli(paidAt)
                .atZone(zone)
                .toLocalDate()
                .plusDays(1)
                .atStartOfDay(zone)
                .toInstant()
                .toEpochMilli()
            val unpaid = work.unpaidEntriesUpTo(endOfToday).map { it.toDomain() }
            require(unpaid.isNotEmpty()) { "There is no unpaid work to receive." }
            val totalCents = unpaid.sumOf { WorkMath.earnedCents(it) }
            require(totalCents > 0L) { "The unpaid work has no earnings yet." }
            val cleanNote = note.trim().ifBlank { "DTR salary" }
            val incomeEntryId = addIncomeLocked(
                amountCents = totalCents,
                accountId = accountId,
                description = cleanNote,
                occurredAt = paidAt,
                lightRow = true,
            )
            val payoutId = work.insertWorkPayout(
                WorkPayoutEntity(
                    paidAt = paidAt,
                    totalCents = totalCents,
                    accountId = accountId,
                    ledgerEntryId = incomeEntryId,
                    note = cleanNote,
                    createdAt = paidAt,
                ),
            )
            work.markPaid(unpaid.map { it.id }, payoutId)
            WorkSalaryResult(
                payoutId = payoutId,
                incomeEntryId = incomeEntryId,
                totalCents = totalCents,
                entryCount = unpaid.size,
            )
        }
    }

    suspend fun undoWorkSalary(payoutId: Long) = writeMutex.withLock {
        val work = requireWorkDao()
        inTransaction {
            val payout = work.workPayoutFor(payoutId)?.toDomain()
                ?: error("This salary receipt no longer exists.")
            payout.ledgerEntryId?.let { entryId ->
                val entity = dao.entryFor(entryId)
                if (entity != null) {
                    val entry = entity.toDomain()
                    require(entry.type == TransactionType.INCOME) {
                        "The linked finance entry is not income. Reverse it from Activity instead."
                    }
                    dao.insertRevision(
                        revisionEntity(
                            entryId = entryId,
                            action = EntryRevisionAction.DELETE,
                            reason = "Work salary reversed",
                            before = entry.toSnapshot(),
                            after = null,
                        ),
                    )
                    dao.deleteEntry(entryId)
                }
            }
            work.clearPayout(payoutId)
            work.deleteWorkPayout(payoutId)
        }
    }

    private fun validateWorkEntry(
        client: String,
        task: String,
        startAt: Long,
        endAt: Long,
        dayRateCents: Long,
        dayMinutes: Int,
    ) {
        require(task.isNotBlank()) { "Describe what you did." }
        require(client.length <= 80) { "Keep the client name under 80 characters." }
        require(startAt > 0L) { "Choose a valid date and start time." }
        require(endAt > startAt) { "The end time must be after the start time." }
        require(WorkMath.durationMinutes(startAt, endAt) in 1..WorkMath.MINUTES_PER_DAY) {
            "A work entry must be between 1 minute and 24 hours."
        }
        require(dayRateCents in 1..Money.MAX_AMOUNT_CENTS) {
            "Enter a day rate between \u20B10.01 and \u20B1999,999.99."
        }
        require(dayMinutes in 60..WorkMath.MINUTES_PER_DAY) {
            "Choose a standard day between 1 and 24 hours."
        }
    }

    private fun requireWorkDao(): WorkDao =
        workDao ?: error("The work log is not available.")

    companion object {
        const val ENTRY_EDIT_WINDOW_MS = 24L * 60L * 60L * 1000L
    }

}
