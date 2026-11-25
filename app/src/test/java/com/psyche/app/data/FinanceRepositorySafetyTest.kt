package com.psyche.app.data

import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Test

class FinanceRepositorySafetyTest {

    private val dao = mockk<FinanceDao>(relaxed = true)
    private val inserted = mutableListOf<LedgerEntryEntity>()
    private val revisions = mutableListOf<EntryRevisionEntity>()
    private val accounts = mutableListOf<AccountEntity>()
    private val goals = mutableListOf<GoalEntity>()
    private var now = 1_000L

    private val cash = AccountEntity(
        id = 1,
        name = "Cash",
        type = "cash",
        openingBalanceCents = 100_000,
        creditLimitCents = 0,
        lastFour = null,
        sortOrder = 0,
        archived = false,
        isDefault = false,
    )

    private val card = AccountEntity(
        id = 2,
        name = "Card",
        type = "credit",
        openingBalanceCents = 0,
        creditLimitCents = 50_000,
        lastFour = null,
        sortOrder = 1,
        archived = false,
    )

    private val loan = AccountEntity(
        id = 3,
        name = "Loan",
        type = "loan",
        openingBalanceCents = -50_000,
        creditLimitCents = 0,
        lastFour = null,
        sortOrder = 2,
        archived = false,
        openingLocked = true,
    )

    private fun repository(
        accounts: List<AccountEntity> = listOf(cash),
        goals: List<GoalEntity> = emptyList(),
        entries: List<LedgerEntryEntity> = emptyList(),
    ): FinanceRepository {
        this.accounts.clear()
        this.accounts += accounts
        this.goals.clear()
        this.goals += goals
        every { dao.observeAccounts() } returns flowOf(accounts)
        every { dao.observeCategories() } returns flowOf(emptyList())
        every { dao.observeEntries() } returns flowOf(entries)
        every { dao.observeSettings() } returns flowOf(emptyList())
        every { dao.observeGoals() } returns flowOf(goals)
        every { dao.observeQuickTransactions() } returns flowOf(emptyList())
        every { dao.observeRecurringPayments() } returns flowOf(emptyList())
        every { dao.observeDebtTerms() } returns flowOf(emptyList())
        coEvery { dao.allAccounts() } answers { accounts.toList() }
        coEvery { dao.allGoals() } answers { goals.toList() }
        coEvery { dao.allCategories() } returns emptyList()
        coEvery { dao.allEntries() } answers { entries.toList() }
        coEvery { dao.upsertSetting(any()) } returns Unit
        coEvery { dao.upsertAccount(any()) } answers {
            val entity = firstArg<AccountEntity>()
            for (index in this@FinanceRepositorySafetyTest.accounts.indices) {
                if (this@FinanceRepositorySafetyTest.accounts[index].id == entity.id) {
                    this@FinanceRepositorySafetyTest.accounts[index] = entity
                }
            }
            entity.id
        }
        coEvery { dao.upsertGoal(any()) } answers {
            val entity = firstArg<GoalEntity>()
            for (index in this@FinanceRepositorySafetyTest.goals.indices) {
                if (this@FinanceRepositorySafetyTest.goals[index].id == entity.id) {
                    this@FinanceRepositorySafetyTest.goals[index] = entity
                }
            }
            entity.id
        }
        coEvery { dao.insertLightingEntry(any()) } answers {
            inserted += firstArg<LedgerEntryEntity>()
            42L
        }
        coEvery { dao.insertEntry(any()) } answers {
            inserted += firstArg<LedgerEntryEntity>()
            42L
        }
        coEvery { dao.insertRevision(any()) } answers {
            revisions += firstArg<EntryRevisionEntity>()
            7L
        }
        return FinanceRepository(dao, now = { now })
    }

    @Test
    fun `an opening balance cannot change after it is locked`() = runTest {
        val locked = cash.copy(openingLocked = true)
        val repository = repository(accounts = listOf(locked))

        val error = runCatching {
            repository.updateAccount(
                locked.toDomain().copy(name = "Wallet", openingBalanceCents = 200_000),
            )
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasMessageThat().contains("locked")
        coVerify(exactly = 0) { dao.upsertAccount(any()) }
    }

    @Test
    fun `an account type cannot change after creation`() = runTest {
        val repository = repository(accounts = listOf(cash))

        val error = runCatching {
            repository.updateAccount(cash.toDomain().copy(type = AccountType.CREDIT))
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasMessageThat().contains("type cannot change")
    }

    @Test
    fun `a funded goal cannot be archived`() = runTest {
        val goal = GoalEntity(
            id = 10,
            name = "Buffer",
            targetCents = 100_000,
            sortOrder = 0,
            archived = false,
        )
        val contribution = LedgerEntryEntity(
            id = 1,
            type = "transfer",
            amountCents = 20_000,
            accountId = 1,
            categoryId = null,
            transferAccountId = null,
            goalId = 10,
            description = "To Buffer",
            occurredAt = 500L,
            createdAt = 500L,
            needsAttention = false,
        )
        val repository = repository(
            accounts = listOf(cash),
            goals = listOf(goal),
            entries = listOf(contribution),
        )

        val error = runCatching {
            repository.setGoalArchived(10, archived = true)
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasMessageThat().contains("Move the")
    }

    @Test
    fun `an income one-tap action cannot use a card`() = runTest {
        val repository = repository(accounts = listOf(cash, card))

        val error = runCatching {
            repository.addQuickTransaction(
                label = "Refund",
                type = TransactionType.INCOME,
                amountCents = 1_000,
                accountId = 2,
                categoryId = null,
                note = "",
            )
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasMessageThat().contains("cash or bank")
    }

    @Test
    fun `a bill payment date cannot be edited`() = runTest {
        val billEntry = LedgerEntryEntity(
            id = 11,
            type = "expense",
            amountCents = 2_000,
            accountId = 1,
            categoryId = null,
            transferAccountId = null,
            goalId = null,
            description = "Netflix",
            occurredAt = 1_000L,
            createdAt = 1_000L,
            needsAttention = false,
            recurringPaymentId = 5,
            recurringDueAt = 500L,
        )
        coEvery { dao.entryFor(11) } returns billEntry
        val repository = repository(entries = listOf(billEntry))

        val error = runCatching {
            repository.updateEntry(
                billEntry.toDomain().copy(occurredAt = 900L),
            )
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasMessageThat().contains("date cannot change")
    }

    @Test
    fun `setting an unlocked opening locks it`() = runTest {
        val repository = repository(accounts = listOf(cash.copy(openingLocked = false)))

        repository.updateAccount(
            cash.toDomain().copy(openingBalanceCents = 90_000),
        )

        assertThat(accounts.single().openingBalanceCents).isEqualTo(90_000)
        assertThat(accounts.single().openingLocked).isTrue()
    }

    @Test
    fun `a new account is locked from creation`() = runTest {
        val repository = repository()

        repository.addAccount(
            name = "Wallet",
            type = AccountType.CASH,
            openingBalanceCents = 25_000,
            creditLimitCents = 0,
            lastFour = null,
        )

        // The mock upsert appends only when the id already exists; inspect the
        // entity passed to the DAO instead.
        coVerify {
            dao.upsertAccount(
                match {
                    it.name == "Wallet" &&
                        it.openingBalanceCents == 25_000L &&
                        it.openingLocked
                },
            )
        }
    }

    @Test
    fun `reconcile posts the difference as a signed adjustment`() = runTest {
        val repository = repository()

        repository.reconcileAccount(
            accountId = 1,
            actualBalanceCents = 90_000,
            reason = "Cash count",
        )

        val entry = inserted.single()
        assertThat(entry.type).isEqualTo("adjustment")
        assertThat(entry.amountCents).isEqualTo(-10_000)
        assertThat(entry.description).contains("Cash count")
        coVerify { dao.markOpeningLocked(listOf(1L)) }
    }

    @Test
    fun `income cannot land on a credit card`() = runTest {
        val repository = repository(accounts = listOf(cash, card))

        val error = runCatching {
            repository.addIncome(
                amountCents = 10_000,
                accountId = 2,
                description = "Refund",
            )
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasMessageThat().contains("cash or bank")
        assertThat(inserted).isEmpty()
    }

    @Test
    fun `a non-zero account cannot be archived`() = runTest {
        val repository = repository()

        val error = runCatching {
            repository.setAccountArchived(1, archived = true)
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasMessageThat().contains("Move the remaining")
        coVerify(exactly = 0) { dao.upsertAccount(any()) }
    }

    @Test
    fun `editing an old entry requires a reason and writes a revision`() = runTest {
        now = 1_000L + FinanceRepository.ENTRY_EDIT_WINDOW_MS + 1L
        val old = LedgerEntryEntity(
            id = 9,
            type = "expense",
            amountCents = 1_000,
            accountId = 1,
            categoryId = null,
            transferAccountId = null,
            goalId = null,
            description = "Lunch",
            occurredAt = 1_000L,
            createdAt = 1_000L,
            needsAttention = false,
        )
        coEvery { dao.entryFor(9) } returns old
        val repository = repository(entries = listOf(old))

        val withoutReason = runCatching {
            repository.updateEntry(old.toDomain().copy(description = "Dinner"))
        }.exceptionOrNull()

        assertThat(withoutReason).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(withoutReason).hasMessageThat().contains("24 hours")

        repository.updateEntry(
            old.toDomain().copy(description = "Dinner"),
            reason = "Wrong amount",
        )

        assertThat(revisions.single().reason).isEqualTo("Wrong amount")
        coVerify { dao.updateEntry(any()) }
    }

    @Test
    fun `a bill payment cannot be deleted from the generic entry path`() = runTest {
        val billEntry = LedgerEntryEntity(
            id = 11,
            type = "expense",
            amountCents = 2_000,
            accountId = 1,
            categoryId = null,
            transferAccountId = null,
            goalId = null,
            description = "Netflix",
            occurredAt = 1_000L,
            createdAt = 1_000L,
            needsAttention = false,
            recurringPaymentId = 5,
            recurringDueAt = 500L,
        )
        coEvery { dao.entryFor(11) } returns billEntry
        val repository = repository(entries = listOf(billEntry))

        val error = runCatching {
            repository.deleteEntry(11)
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasMessageThat().contains("Bills tab")
        coVerify(exactly = 0) { dao.deleteEntry(11) }
    }

    @Test
    fun `writing off a debt records an adjustment and closes the account`() = runTest {
        val repository = repository(accounts = listOf(loan))

        repository.writeOffAccount(3, "Forgiven")

        val entry = inserted.single()
        assertThat(entry.type).isEqualTo("adjustment")
        assertThat(entry.amountCents).isEqualTo(50_000)
        assertThat(accounts.single().archived).isTrue()
    }

    @Test
    fun `releasing a funded goal is a transfer and closes it`() = runTest {
        val goal = GoalEntity(
            id = 10,
            name = "Buffer",
            targetCents = 100_000,
            sortOrder = 0,
            archived = false,
        )
        val contribution = LedgerEntryEntity(
            id = 1,
            type = "transfer",
            amountCents = 50_000,
            accountId = 1,
            categoryId = null,
            transferAccountId = null,
            goalId = 10,
            description = "To Buffer",
            occurredAt = 500L,
            createdAt = 500L,
            needsAttention = false,
        )
        val repository = repository(
            accounts = listOf(cash),
            goals = listOf(goal),
            entries = listOf(contribution),
        )

        repository.releaseGoalToAccount(
            goalId = 10,
            toAccountId = 1,
            amountCents = 50_000,
            closeGoal = true,
        )

        val entry = inserted.last()
        assertThat(entry.type).isEqualTo("transfer")
        assertThat(entry.fromGoalId).isEqualTo(10)
        assertThat(entry.accountId).isEqualTo(1)
        assertThat(goals.single().archived).isTrue()
    }

    @Test
    fun `a credit card can carry a prepaid balance without an overpay violation`() = runTest {
        val prepaid = card.copy(openingBalanceCents = 5_000)
        val repository = repository(accounts = listOf(prepaid))

        repository.addExpense(
            amountCents = 1_000,
            accountId = 2,
            categoryId = null,
            description = "Coffee",
        )

        assertThat(inserted.single().amountCents).isEqualTo(1_000)
    }
}
