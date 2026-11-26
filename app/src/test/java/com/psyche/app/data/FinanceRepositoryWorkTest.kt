package com.psyche.app.data

import com.google.common.truth.Truth.assertThat
import com.psyche.app.util.WorkMath
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Test

class FinanceRepositoryWorkTest {

    private val dao = mockk<FinanceDao>(relaxed = true)
    private val workDao = mockk<WorkDao>(relaxed = true)
    private val zone = ZoneId.of("Asia/Manila")
    private val day = LocalDate.of(2026, 11, 16)

    private val ledgerEntries = mutableListOf<LedgerEntryEntity>()
    private val revisions = mutableListOf<EntryRevisionEntity>()
    private val workEntries = mutableListOf<WorkEntryEntity>()
    private val payouts = mutableListOf<WorkPayoutEntity>()

    private var nextWorkId = 1L
    private var nextPayoutId = 1L
    private var nextLedgerId = 100L
    private var now = at(18)

    private val cash = AccountEntity(
        id = 1,
        name = "Cash",
        type = "cash",
        openingBalanceCents = 0,
        creditLimitCents = 0,
        lastFour = null,
        sortOrder = 0,
        archived = false,
        isDefault = true,
    )

    private fun at(hour: Int, minute: Int = 0, date: LocalDate = day): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun repository(): FinanceRepository {
        every { dao.observeAccounts() } returns flowOf(listOf(cash))
        every { dao.observeCategories() } returns flowOf(emptyList())
        every { dao.observeEntries() } returns flowOf(ledgerEntries)
        every { dao.observeSettings() } returns flowOf(emptyList())
        every { dao.observeGoals() } returns flowOf(emptyList())
        every { dao.observeQuickTransactions() } returns flowOf(emptyList())
        every { dao.observeRecurringPayments() } returns flowOf(emptyList())
        every { dao.observeDebtTerms() } returns flowOf(emptyList())
        every { workDao.observeWorkEntries() } returns flowOf(workEntries)
        every { workDao.observeWorkPayouts() } returns flowOf(payouts)

        coEvery { dao.allAccounts() } returns listOf(cash)
        coEvery { dao.allEntries() } answers { ledgerEntries.toList() }
        coEvery { dao.allGoals() } returns emptyList()
        coEvery { dao.allCategories() } returns emptyList()
        coEvery { dao.upsertSetting(any()) } returns Unit
        coEvery { dao.markOpeningLocked(any()) } returns Unit
        coEvery { dao.insertLightingEntry(any()) } answers {
            val saved = firstArg<LedgerEntryEntity>().copy(id = nextLedgerId++)
            ledgerEntries += saved
            saved.id
        }
        coEvery { dao.insertEntry(any()) } answers {
            val saved = firstArg<LedgerEntryEntity>().copy(id = nextLedgerId++)
            ledgerEntries += saved
            saved.id
        }
        coEvery { dao.insertRevision(any()) } answers {
            revisions += firstArg<EntryRevisionEntity>()
            1L
        }
        coEvery { dao.entryFor(any()) } answers {
            val id = firstArg<Long>()
            ledgerEntries.firstOrNull { it.id == id }
        }
        coEvery { dao.deleteEntry(any()) } answers {
            val id = firstArg<Long>()
            ledgerEntries.removeAll { it.id == id }
            Unit
        }

        coEvery { workDao.unpaidEntriesUpTo(any()) } answers {
            val cutoff = firstArg<Long>()
            workEntries
                .filter { it.payoutId == null && it.startAt <= cutoff }
                .sortedBy { it.startAt }
        }
        coEvery { workDao.workEntryFor(any()) } answers {
            val id = firstArg<Long>()
            workEntries.firstOrNull { it.id == id }
        }
        coEvery { workDao.insertWorkEntry(any()) } answers {
            val saved = firstArg<WorkEntryEntity>().copy(id = nextWorkId++)
            workEntries += saved
            saved.id
        }
        coEvery { workDao.restoreWorkEntry(any()) } answers {
            val saved = firstArg<WorkEntryEntity>()
            workEntries.removeAll { it.id == saved.id }
            workEntries += saved
            saved.id
        }
        coEvery { workDao.updateWorkEntry(any()) } answers {
            val saved = firstArg<WorkEntryEntity>()
            val index = workEntries.indexOfFirst { it.id == saved.id }
            if (index >= 0) workEntries[index] = saved
            Unit
        }
        coEvery { workDao.deleteWorkEntry(any()) } answers {
            val id = firstArg<Long>()
            workEntries.removeAll { it.id == id }
            Unit
        }
        coEvery { workDao.insertWorkPayout(any()) } answers {
            val saved = firstArg<WorkPayoutEntity>().copy(id = nextPayoutId++)
            payouts += saved
            saved.id
        }
        coEvery { workDao.workPayoutFor(any()) } answers {
            val id = firstArg<Long>()
            payouts.firstOrNull { it.id == id }
        }
        coEvery { workDao.entriesForPayout(any()) } answers {
            val id = firstArg<Long>()
            workEntries.filter { it.payoutId == id }
        }
        coEvery { workDao.markPaid(any(), any()) } answers {
            val ids = firstArg<List<Long>>()
            val payoutId = secondArg<Long>()
            for (index in workEntries.indices) {
                if (workEntries[index].id in ids) {
                    workEntries[index] = workEntries[index].copy(payoutId = payoutId)
                }
            }
            Unit
        }
        coEvery { workDao.clearPayout(any()) } answers {
            val payoutId = firstArg<Long>()
            for (index in workEntries.indices) {
                if (workEntries[index].payoutId == payoutId) {
                    workEntries[index] = workEntries[index].copy(payoutId = null)
                }
            }
            Unit
        }
        coEvery { workDao.deleteWorkPayout(any()) } answers {
            val id = firstArg<Long>()
            payouts.removeAll { it.id == id }
            Unit
        }

        return FinanceRepository(dao, now = { now }, workDao = workDao)
    }

    private suspend fun addTwoShifts(repository: FinanceRepository) {
        repository.addWorkEntry(
            client = "Acme",
            task = "Update Client",
            startAt = at(8),
            endAt = at(12),
            dayRateCents = 54_000,
            dayMinutes = 8 * 60,
        )
        repository.addWorkEntry(
            client = "Acme",
            task = "Update Client",
            startAt = at(13),
            endAt = at(17),
            dayRateCents = 54_000,
            dayMinutes = 8 * 60,
        )
    }

    @Test
    fun `a 4 hour shift at a 540 day rate earns 270`() = runTest {
        val repository = repository()

        val id = repository.addWorkEntry(
            client = "Acme",
            task = "Update Client",
            startAt = at(8),
            endAt = at(12),
            dayRateCents = 54_000,
            dayMinutes = 8 * 60,
        )

        assertThat(id).isEqualTo(1L)
        val saved = workEntries.single()
        assertThat(saved.client).isEqualTo("Acme")
        assertThat(saved.task).isEqualTo("Update Client")
        assertThat(saved.payoutId).isNull()
        assertThat(WorkMath.earnedCents(saved.toDomain())).isEqualTo(27_000)
    }

    @Test
    fun `receiving salary logs one income entry and marks both shifts paid`() = runTest {
        val repository = repository()
        addTwoShifts(repository)

        val result = repository.receiveWorkSalary(accountId = 1, note = "DTR salary")

        assertThat(result.totalCents).isEqualTo(54_000)
        assertThat(result.entryCount).isEqualTo(2)
        assertThat(ledgerEntries).hasSize(1)
        val income = ledgerEntries.single()
        assertThat(income.type).isEqualTo("income")
        assertThat(income.amountCents).isEqualTo(54_000)
        assertThat(income.accountId).isEqualTo(1L)
        assertThat(result.incomeEntryId).isEqualTo(income.id)
        assertThat(workEntries.map { it.payoutId })
            .containsExactly(result.payoutId, result.payoutId)
        assertThat(payouts.single().totalCents).isEqualTo(54_000)
        assertThat(payouts.single().ledgerEntryId).isEqualTo(income.id)
    }

    @Test
    fun `undoing salary removes income and returns the shifts to unpaid`() = runTest {
        val repository = repository()
        addTwoShifts(repository)
        val result = repository.receiveWorkSalary(accountId = 1, note = "DTR salary")

        repository.undoWorkSalary(result.payoutId)

        assertThat(ledgerEntries).isEmpty()
        assertThat(payouts).isEmpty()
        assertThat(workEntries.all { it.payoutId == null }).isTrue()
        assertThat(revisions).hasSize(1)
        assertThat(revisions.single().action).isEqualTo(EntryRevisionAction.DELETE.storage)
        assertThat(revisions.single().reason).isEqualTo("Work salary reversed")
    }

    @Test
    fun `a paid shift cannot be edited`() = runTest {
        val repository = repository()
        addTwoShifts(repository)
        repository.receiveWorkSalary(accountId = 1, note = "DTR salary")
        val paid = workEntries.first().toDomain()

        val failure = runCatching {
            repository.updateWorkEntry(paid.copy(task = "Changed"))
        }.exceptionOrNull()

        assertThat(failure).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(failure?.message).contains("already paid")
    }

    @Test
    fun `deleting and restoring an unpaid shift preserves its pay`() = runTest {
        val repository = repository()
        val id = repository.addWorkEntry(
            client = "",
            task = "Update Client",
            startAt = at(8),
            endAt = at(12),
            dayRateCents = 54_000,
            dayMinutes = 8 * 60,
        )
        val saved = workEntries.single().toDomain()

        repository.deleteWorkEntry(id)
        assertThat(workEntries).isEmpty()

        repository.restoreWorkEntry(saved)
        assertThat(workEntries).hasSize(1)
        assertThat(WorkMath.earnedCents(workEntries.single().toDomain())).isEqualTo(27_000)
    }

    @Test
    fun `receiving salary without unpaid work fails`() = runTest {
        val repository = repository()

        val failure = runCatching {
            repository.receiveWorkSalary(accountId = 1, note = "DTR salary")
        }.exceptionOrNull()

        assertThat(failure).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(failure?.message).contains("no unpaid work")
        assertThat(ledgerEntries).isEmpty()
    }
}
