package com.psyche.app.export

import com.google.common.truth.Truth.assertThat
import com.psyche.app.data.Account
import com.psyche.app.data.AccountType
import com.psyche.app.data.Category
import com.psyche.app.data.DebtTerms
import com.psyche.app.data.EntryRevision
import com.psyche.app.data.EntryRevisionAction
import com.psyche.app.data.EntrySnapshot
import com.psyche.app.data.FinanceSnapshot
import com.psyche.app.data.InterestMethod
import com.psyche.app.data.LedgerEntry
import com.psyche.app.data.RecurringIntervalUnit
import com.psyche.app.data.RecurringPayment
import com.psyche.app.data.SavingsGoal
import com.psyche.app.data.TransactionType
import com.psyche.app.data.WorkEntry
import com.psyche.app.data.WorkPayout
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Test

class FinanceExportTest {

    private val zone: ZoneId = ZoneId.of("Asia/Manila")
    private val january = ExportRange(
        from = LocalDate.of(2026, 1, 1),
        to = LocalDate.of(2026, 1, 31),
        zone = zone,
    )

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()

    private val cash = Account(
        id = 1,
        name = "Cash",
        type = AccountType.CASH,
        openingBalanceCents = 100_000,
        creditLimitCents = 0,
        lastFour = null,
        sortOrder = 0,
        archived = false,
        isDefault = true,
        openingLocked = true,
    )

    private val card = Account(
        id = 2,
        name = "Visa",
        type = AccountType.CREDIT,
        openingBalanceCents = -20_000,
        creditLimitCents = 500_000,
        lastFour = "1234",
        sortOrder = 1,
        archived = false,
        openingLocked = true,
    )

    private val loan = Account(
        id = 3,
        name = "Salary loan",
        type = AccountType.LOAN,
        openingBalanceCents = -50_000,
        creditLimitCents = 0,
        lastFour = null,
        sortOrder = 2,
        archived = false,
        openingLocked = true,
    )

    private val closedAccount = Account(
        id = 4,
        name = "Old wallet",
        type = AccountType.DEBIT_EWALLET,
        openingBalanceCents = 0,
        creditLimitCents = 0,
        lastFour = null,
        sortOrder = 3,
        archived = true,
        openingLocked = true,
    )

    private val food = Category(id = 1, name = "Food", sortOrder = 0, archived = false)
    private val goal = SavingsGoal(id = 1, name = "Buffer", targetCents = 100_000, sortOrder = 0, archived = false)

    private fun entry(
        id: Long,
        type: TransactionType,
        cents: Long,
        occurredAt: Long,
        accountId: Long = 1,
        transferAccountId: Long? = null,
        goalId: Long? = null,
        categoryId: Long? = null,
        description: String = "",
        interestCents: Long = 0,
    ) = LedgerEntry(
        id = id,
        type = type,
        amountCents = cents,
        accountId = accountId,
        categoryId = categoryId,
        transferAccountId = transferAccountId,
        goalId = goalId,
        description = description,
        occurredAt = occurredAt,
        createdAt = occurredAt,
        needsAttention = false,
        interestCents = interestCents,
    )

    private val entries = listOf(
        entry(1, TransactionType.INCOME, 200_000, at(2025, 12, 31)),
        entry(2, TransactionType.EXPENSE, 50_000, at(2026, 1, 1, 0, 0), categoryId = 1),
        entry(3, TransactionType.INCOME, 30_000, at(2026, 1, 15)),
        entry(4, TransactionType.EXPENSE, 10_000, at(2026, 1, 31, 23, 59)),
        entry(5, TransactionType.EXPENSE, 5_000, at(2026, 2, 1, 0, 0)),
        entry(6, TransactionType.TRANSFER, 20_000, at(2026, 1, 20), goalId = 1),
        entry(7, TransactionType.EXPENSE, 15_000, at(2026, 1, 10), accountId = 2),
    )

    private val workEntries = listOf(
        WorkEntry(
            id = 1,
            client = "Studio",
            task = "Edit",
            startAt = at(2026, 1, 10, 9, 0),
            endAt = at(2026, 1, 10, 13, 0),
            dayRateCents = 80_000,
            dayMinutes = 480,
            createdAt = at(2026, 1, 10, 9, 0),
            payoutId = null,
        ),
        WorkEntry(
            id = 2,
            client = "Studio",
            task = "Edit",
            startAt = at(2026, 2, 10, 9, 0),
            endAt = at(2026, 2, 10, 17, 0),
            dayRateCents = 80_000,
            dayMinutes = 480,
            createdAt = at(2026, 2, 10, 9, 0),
            payoutId = 1,
        ),
    )

    private val payout = WorkPayout(
        id = 1,
        paidAt = at(2026, 2, 1),
        totalCents = 80_000,
        accountId = 1,
        ledgerEntryId = null,
        note = "February salary",
        createdAt = at(2026, 2, 1),
    )

    private val bill = RecurringPayment(
        id = 1,
        name = "Internet",
        amountCents = 15_000,
        accountId = 1,
        categoryId = null,
        note = "",
        intervalCount = 1,
        intervalUnit = RecurringIntervalUnit.MONTH,
        firstDueAt = at(2026, 1, 5),
        nextDueAt = at(2026, 2, 5),
        nextOccurrenceIndex = 1,
        lastPaidForDueAt = at(2026, 1, 5),
        lastPaidAt = at(2026, 1, 5),
        sortOrder = 0,
        archived = false,
    )

    private fun snapshot() = FinanceSnapshot(
        accounts = listOf(cash, card, loan, closedAccount),
        categories = listOf(food),
        entries = entries,
        goals = listOf(goal),
        recurringPayments = listOf(bill),
        debtTerms = listOf(
            DebtTerms(
                accountId = 3,
                originalPrincipalCents = 100_000,
                annualRateBps = 1_200,
                interestMethod = InterestMethod.REDUCING,
                termMonths = 12,
                firstDueAt = at(2026, 1, 15),
                paymentsPerYear = 12,
                scheduleStartBalanceCents = 100_000,
                scheduleStartAt = at(2025, 12, 15),
            ),
        ),
        workEntries = workEntries,
        workPayouts = listOf(payout),
    )

    private val revisions = listOf(
        EntryRevision(
            id = 1,
            entryId = 2,
            action = EntryRevisionAction.EDIT,
            reason = "Wrong category",
            changedAt = at(2026, 1, 5),
            before = EntrySnapshot(
                type = TransactionType.EXPENSE,
                amountCents = 60_000,
                interestCents = 0,
                accountId = 1,
                transferAccountId = null,
                goalId = null,
                fromGoalId = null,
                categoryId = null,
                description = "Lunch",
                occurredAt = at(2026, 1, 1),
            ),
            after = null,
        ),
        EntryRevision(
            id = 2,
            entryId = 5,
            action = EntryRevisionAction.DELETE,
            reason = null,
            changedAt = at(2026, 2, 5),
            before = null,
            after = null,
        ),
    )

    private fun build(
        snapshot: FinanceSnapshot = snapshot(),
        range: ExportRange = january,
        generatedAt: Long = at(2026, 2, 10),
    ): String = FinanceExport.build(snapshot, revisions, range, generatedAt)

    private fun root(json: String) = Json.parseToJsonElement(json).jsonObject

    private fun ids(json: String, key: String): List<Long> =
        root(json)[key]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.long }

    @Test
    fun `dated rows respect inclusive local-day boundaries`() {
        val json = build()
        assertThat(ids(json, "entries")).containsExactly(2L, 7L, 3L, 6L, 4L).inOrder()
        assertThat(ids(json, "workEntries")).containsExactly(1L)
        assertThat(ids(json, "workPayouts")).isEmpty()
        assertThat(ids(json, "revisions")).containsExactly(1L)
    }

    @Test
    fun `opening and closing account balances come from the full history`() {
        val accounts = root(build())["accounts"]!!.jsonArray.map { it.jsonObject }
        val cashAtStart = accounts.first { it["id"]!!.jsonPrimitive.long == 1L }["balanceAtStartCents"]!!
            .jsonPrimitive.long
        val cashAtEnd = accounts.first { it["id"]!!.jsonPrimitive.long == 1L }["balanceAtEndCents"]!!
            .jsonPrimitive.long
        val cardAtEnd = accounts.first { it["id"]!!.jsonPrimitive.long == 2L }["balanceAtEndCents"]!!
            .jsonPrimitive.long
        val cardOutstanding = accounts.first { it["id"]!!.jsonPrimitive.long == 2L }["outstandingAtEndCents"]!!
            .jsonPrimitive.long
        val cardAvailable = accounts.first { it["id"]!!.jsonPrimitive.long == 2L }["availableCreditAtEndCents"]!!
            .jsonPrimitive.long

        // Opening includes the 2025 income but none of the January rows.
        assertThat(cashAtStart).isEqualTo(300_000)
        // January: -50,000 +30,000 -10,000 -20,000. The February row is excluded.
        assertThat(cashAtEnd).isEqualTo(250_000)
        assertThat(cardAtEnd).isEqualTo(-35_000)
        assertThat(cardOutstanding).isEqualTo(35_000)
        assertThat(cardAvailable).isEqualTo(465_000)
    }

    @Test
    fun `closing position is computed as of the end of the range`() {
        val position = root(build())["closingState"]!!.jsonObject["position"]!!.jsonObject
        assertThat(position["netCents"]!!.jsonPrimitive.long).isEqualTo(185_000)
        assertThat(position["moneyCents"]!!.jsonPrimitive.long).isEqualTo(270_000)
        assertThat(position["owedCents"]!!.jsonPrimitive.long).isEqualTo(85_000)
        assertThat(position["savingsCents"]!!.jsonPrimitive.long).isEqualTo(20_000)
        assertThat(position["receivableCents"]!!.jsonPrimitive.long).isEqualTo(0)
        assertThat(position["snapshotRef"]!!.jsonPrimitive.content).isNotEmpty()
    }

    @Test
    fun `range summary counts only rows inside the window`() {
        val summary = root(build())["summary"]!!.jsonObject
        assertThat(summary["entryCount"]!!.jsonPrimitive.long).isEqualTo(5)
        assertThat(summary["incomeCents"]!!.jsonPrimitive.long).isEqualTo(30_000)
        assertThat(summary["expenseCents"]!!.jsonPrimitive.long).isEqualTo(75_000)
        assertThat(summary["transferCents"]!!.jsonPrimitive.long).isEqualTo(20_000)
        assertThat(summary["netChangeCents"]!!.jsonPrimitive.long).isEqualTo(-45_000)
        assertThat(summary["work"]!!.jsonObject["earnedCents"]!!.jsonPrimitive.long).isEqualTo(40_000)
        val january = summary["months"]!!.jsonArray.single().jsonObject
        assertThat(january["month"]!!.jsonPrimitive.content).isEqualTo("2026-01")
    }

    @Test
    fun `all definitions are exported even when archived`() {
        val accountIds = ids(build(), "accounts")
        assertThat(accountIds).containsExactly(1L, 2L, 3L, 4L)
        val archived = root(build())["accounts"]!!.jsonArray
            .map { it.jsonObject }
            .single { it["id"]!!.jsonPrimitive.long == 4L }
        assertThat(archived["archived"]!!.jsonPrimitive.content).isEqualTo("true")
        assertThat(ids(build(), "categories")).containsExactly(1L)
        assertThat(ids(build(), "goals")).containsExactly(1L)
        assertThat(root(build())["debtTerms"]!!.jsonArray).hasSize(1)
    }

    @Test
    fun `bill and debt schedules are reduced to LLM-readable fields`() {
        val document = root(build())
        val bill = document["recurringBills"]!!.jsonArray.single().jsonObject
        assertThat(bill["name"]!!.jsonPrimitive.content).isEqualTo("Internet")
        assertThat(bill["cadenceLabel"]!!.jsonPrimitive.content).contains("MONTHLY")
        assertThat(bill["daysUntilNextDue"]!!.jsonPrimitive.long).isEqualTo(5)

        val terms = document["debtTerms"]!!.jsonArray.single().jsonObject
        assertThat(terms["accountId"]!!.jsonPrimitive.long).isEqualTo(3L)
        assertThat(terms["annualRatePercent"]!!.jsonPrimitive.content).isEqualTo("12.0")
        assertThat(terms["installments"]!!.jsonArray).isNotEmpty()
    }

    @Test
    fun `strings are escaped and unicode survives a round trip`() {
        val tricky = "He said \"hi\"\nline two\t\u20B1 café 🍜"
        val document = build(
            snapshot = snapshot().copy(
                entries = listOf(entry(9, TransactionType.EXPENSE, 100, at(2026, 1, 9), description = tricky)),
            ),
        )
        val parsed = root(document)["entries"]!!.jsonArray.single().jsonObject["description"]!!
            .jsonPrimitive.content
        assertThat(parsed).isEqualTo(tricky)
    }

    @Test
    fun `empty data still produces a valid document`() {
        val json = build(snapshot = FinanceSnapshot())
        val document = root(json)
        assertThat(document["schema"]!!.jsonPrimitive.content).isEqualTo(FinanceExport.SCHEMA)
        assertThat(document["entries"]!!.jsonArray).isEmpty()
        assertThat(document["summary"]!!.jsonObject["entryCount"]!!.jsonPrimitive.long).isEqualTo(0)
    }

    @Test
    fun `output is deterministic for the same input`() {
        assertThat(build()).isEqualTo(build())
    }

    @Test
    fun `a reversed range is rejected`() {
        val error = runCatching {
            ExportRange(LocalDate.of(2026, 2, 1), LocalDate.of(2026, 1, 1), zone)
        }.exceptionOrNull()
        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `suggested file name is json`() {
        assertThat(january.suggestedFileName()).isEqualTo("psyche-export-2026-01-01-to-2026-01-31.json")
    }
}
