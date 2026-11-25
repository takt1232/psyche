package com.psyche.app.data

import com.google.common.truth.Truth.assertThat
import com.psyche.app.util.RecurringMath
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Test

class FinanceRepositoryRecurringTest {

    private val dao = mockk<FinanceDao>(relaxed = true)
    private val zone = ZoneId.systemDefault()
    private val inserted = mutableListOf<LedgerEntryEntity>()
    private var storedBill: RecurringPaymentEntity? = null

    private val cash = AccountEntity(
        id = 1,
        name = "Cash",
        type = "cash",
        openingBalanceCents = 100_000,
        creditLimitCents = 0,
        lastFour = null,
        sortOrder = 0,
        archived = false,
        isDefault = true,
    )

    private val category = CategoryEntity(
        id = 3,
        name = "Subscriptions",
        sortOrder = 0,
        archived = false,
    )

    private fun bill(
        id: Long = 5,
        amountCents: Long = 54_900,
        firstDue: LocalDate = LocalDate.of(2026, 1, 15),
        nextIndex: Int = 0,
        lastPaidForDueAt: Long? = null,
        lastPaidAt: Long? = null,
    ): RecurringPaymentEntity {
        val first = RecurringMath.startOfDay(firstDue, zone)
        return RecurringPaymentEntity(
            id = id,
            name = "Netflix",
            amountCents = amountCents,
            accountId = 1,
            categoryId = 3,
            note = "Family plan",
            intervalCount = 1,
            intervalUnit = RecurringIntervalUnit.MONTH.storage,
            firstDueAt = first,
            nextDueAt = RecurringMath.startOfDay(
                RecurringMath.occurrence(firstDue, nextIndex, RecurringIntervalUnit.MONTH, 1),
                zone,
            ),
            nextOccurrenceIndex = nextIndex,
            lastPaidForDueAt = lastPaidForDueAt,
            lastPaidAt = lastPaidAt,
            sortOrder = 0,
            archived = false,
        )
    }

    private fun repository(
        accounts: List<AccountEntity> = listOf(cash),
        recurring: RecurringPaymentEntity = bill(),
    ): FinanceRepository {
        storedBill = recurring
        every { dao.observeAccounts() } returns flowOf(accounts)
        every { dao.observeCategories() } returns flowOf(listOf(category))
        every { dao.observeEntries() } returns flowOf(emptyList())
        every { dao.observeSettings() } returns flowOf(emptyList())
        every { dao.observeGoals() } returns flowOf(emptyList())
        every { dao.observeQuickTransactions() } returns flowOf(emptyList())
        every { dao.observeRecurringPayments() } returns flowOf(listOf(recurring))
        every { dao.observeDebtTerms() } returns flowOf(emptyList())
        coEvery { dao.allAccounts() } returns accounts
        coEvery { dao.allCategories() } returns listOf(category)
        coEvery { dao.allRecurringPayments() } returns listOf(recurring)
        coEvery { dao.recurringPaymentFor(any()) } answers { storedBill }
        coEvery { dao.upsertRecurringPayment(any()) } answers {
            storedBill = firstArg<RecurringPaymentEntity>()
            storedBill?.id ?: 0L
        }
        coEvery { dao.upsertSetting(any()) } returns Unit
        coEvery { dao.deleteEntry(any()) } returns Unit
        coEvery { dao.entriesForRecurringPayment(any()) } answers {
            val billId = firstArg<Long>()
            inserted.filter { it.recurringPaymentId == billId }
        }
        coEvery { dao.insertLightingEntry(any()) } answers {
            inserted += firstArg<LedgerEntryEntity>().copy(id = 42L)
            42L
        }
        return FinanceRepository(dao, now = { 1_000L })
    }

    @Test
    fun `adding a monthly bill starts at the chosen due date`() = runTest {
        val repository = repository()

        repository.addRecurringPayment(
            name = "Rent",
            amountCents = 1_500_000,
            accountId = 1,
            categoryId = 3,
            note = "",
            intervalCount = 1,
            intervalUnit = RecurringIntervalUnit.MONTH,
            firstDueAt = RecurringMath.startOfDay(LocalDate.of(2026, 12, 1), zone),
        )

        val saved = storedBill
        assertThat(saved).isNotNull()
        assertThat(saved!!.nextOccurrenceIndex).isEqualTo(0)
        assertThat(saved.nextDueAt).isEqualTo(saved.firstDueAt)
        assertThat(saved.intervalUnit).isEqualTo("month")
    }

    @Test
    fun `paying a bill logs a linked expense and advances one cycle`() = runTest {
        val current = bill(nextIndex = 2)
        val repository = repository(recurring = current)

        val result = repository.payRecurring(5)

        val entry = inserted.single()
        assertThat(entry.type).isEqualTo("expense")
        assertThat(entry.amountCents).isEqualTo(54_900)
        assertThat(entry.accountId).isEqualTo(1)
        assertThat(entry.categoryId).isEqualTo(3)
        assertThat(entry.description).isEqualTo("Netflix \u00B7 Family plan")
        assertThat(entry.recurringPaymentId).isEqualTo(5)
        assertThat(entry.recurringDueAt).isEqualTo(current.nextDueAt)
        assertThat(result.entryId).isEqualTo(42L)

        val updated = storedBill!!
        assertThat(updated.nextOccurrenceIndex).isEqualTo(3)
        assertThat(updated.lastPaidForDueAt).isEqualTo(current.nextDueAt)
        assertThat(updated.lastPaidAt).isEqualTo(1_000L)
        assertThat(updated.nextDueAt).isEqualTo(
            RecurringMath.startOfDay(LocalDate.of(2026, 4, 15), zone),
        )
    }

    @Test
    fun `the same due occurrence cannot be paid twice`() = runTest {
        val current = bill(lastPaidForDueAt = bill().nextDueAt)
        val repository = repository(recurring = current)

        val error = runCatching { repository.payRecurring(5) }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasMessageThat().contains("already paid")
        assertThat(inserted).isEmpty()
    }

    @Test
    fun `undo removes the expense and restores the due date`() = runTest {
        val repository = repository(recurring = bill(nextIndex = 2))

        val result = repository.payRecurring(5)
        repository.undoRecurringPayment(result)

        coVerify { dao.deleteEntry(42L) }
        val restored = storedBill!!
        assertThat(restored.nextOccurrenceIndex).isEqualTo(2)
        assertThat(restored.nextDueAt).isEqualTo(result.previousNextDueAt)
        assertThat(restored.lastPaidForDueAt).isNull()
        assertThat(restored.lastPaidAt).isNull()
    }

    @Test
    fun `reversing the latest bill payment restores the cycle`() = runTest {
        val repository = repository(recurring = bill(nextIndex = 2))

        repository.payRecurring(5)
        repository.reverseLatestBillPayment(5)

        coVerify { dao.deleteEntry(42L) }
        val restored = storedBill!!
        assertThat(restored.nextOccurrenceIndex).isEqualTo(2)
        assertThat(restored.nextDueAt).isEqualTo(
            RecurringMath.startOfDay(LocalDate.of(2026, 3, 15), zone),
        )
        assertThat(restored.lastPaidForDueAt).isNull()
        assertThat(restored.lastPaidAt).isNull()
    }

    @Test
    fun `skipping advances without writing an expense`() = runTest {
        val current = bill(nextIndex = 0)
        val repository = repository(recurring = current)

        val updated = repository.skipRecurring(5)

        assertThat(updated.nextOccurrenceIndex).isEqualTo(1)
        assertThat(updated.nextDueAt).isEqualTo(
            RecurringMath.startOfDay(LocalDate.of(2026, 2, 15), zone),
        )
        assertThat(inserted).isEmpty()
    }

    @Test
    fun `skipping missed cycles moves past today`() = runTest {
        val current = bill(firstDue = LocalDate.of(2025, 1, 15))
        val repository = repository(recurring = current)
        val expectedIndex = RecurringMath.nextFutureIndex(current.toDomain())

        repository.skipMissedRecurring(5)

        assertThat(storedBill!!.nextOccurrenceIndex).isEqualTo(expectedIndex)
        assertThat(
            RecurringMath.localDate(storedBill!!.nextDueAt, zone),
        ).isAtLeast(LocalDate.now())
        assertThat(inserted).isEmpty()
    }

    @Test
    fun `changing the amount keeps the existing due date`() = runTest {
        val current = bill(nextIndex = 4)
        val repository = repository(recurring = current)

        repository.updateRecurringPayment(
            current.toDomain().copy(name = "Netflix Premium", amountCents = 74_900),
        )

        val updated = storedBill!!
        assertThat(updated.name).isEqualTo("Netflix Premium")
        assertThat(updated.amountCents).isEqualTo(74_900)
        assertThat(updated.nextOccurrenceIndex).isEqualTo(4)
        assertThat(updated.nextDueAt).isEqualTo(current.nextDueAt)
    }

    @Test
    fun `an archived source account is rejected when paying`() = runTest {
        val repository = repository(
            accounts = listOf(cash.copy(archived = true)),
            recurring = bill(),
        )

        val error = runCatching { repository.payRecurring(5) }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasMessageThat().contains("archived")
        assertThat(inserted).isEmpty()
    }

    @Test
    fun `an account used by an active bill cannot be archived`() = runTest {
        val repository = repository(
            accounts = listOf(cash.copy(openingBalanceCents = 0, isDefault = false)),
        )
        coEvery { dao.activeQuickTransactionsForAccount(1) } returns emptyList()
        coEvery { dao.activeRecurringPaymentsForAccount(1) } returns listOf(bill())

        val error = runCatching {
            repository.setAccountArchived(1, archived = true)
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasMessageThat().contains("recurring bill")
    }

    @Test
    fun `archiving a bill keeps it out of the active list`() = runTest {
        val repository = repository()

        repository.setRecurringArchived(5, archived = true)

        assertThat(storedBill!!.archived).isTrue()
    }
}
