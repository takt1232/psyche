package com.psyche.app.util

import com.google.common.truth.Truth.assertThat
import com.psyche.app.data.Account
import com.psyche.app.data.AccountType
import com.psyche.app.data.LedgerEntry
import com.psyche.app.data.SavingsGoal
import com.psyche.app.data.TransactionType
import org.junit.Test

class LedgerRulesTest {

    private val cash = Account(
        id = 1,
        name = "Cash",
        type = AccountType.CASH,
        openingBalanceCents = 100_000,
        creditLimitCents = 0,
        lastFour = null,
        sortOrder = 0,
        archived = false,
    )

    private val card = Account(
        id = 2,
        name = "Card",
        type = AccountType.CREDIT,
        openingBalanceCents = 0,
        creditLimitCents = 10_000,
        lastFour = null,
        sortOrder = 1,
        archived = false,
    )

    private val loan = Account(
        id = 3,
        name = "Loan",
        type = AccountType.LOAN,
        openingBalanceCents = -50_000,
        creditLimitCents = 0,
        lastFour = null,
        sortOrder = 2,
        archived = false,
    )

    private fun entry(
        id: Long,
        type: TransactionType,
        amountCents: Long,
        accountId: Long,
        occurredAt: Long,
        transferAccountId: Long? = null,
        goalId: Long? = null,
    ) = LedgerEntry(
        id = id,
        type = type,
        amountCents = amountCents,
        accountId = accountId,
        categoryId = null,
        transferAccountId = transferAccountId,
        goalId = goalId,
        description = "",
        occurredAt = occurredAt,
        createdAt = occurredAt,
        needsAttention = false,
    )

    @Test
    fun `a later expense cannot make cash negative even when today has enough`() {
        val entries = listOf(
            entry(1, TransactionType.EXPENSE, 80_000, 1, 1_000L),
            entry(2, TransactionType.EXPENSE, 30_000, 1, 2_000L),
        )

        val violations = LedgerRules.check(
            accounts = listOf(cash),
            goals = emptyList(),
            entries = entries,
        )

        assertThat(violations).isNotEmpty()
        assertThat(violations.first()).contains("Cash")
        assertThat(violations.first()).contains("100")
    }

    @Test
    fun `a card charge above its limit is rejected`() {
        val entries = listOf(
            entry(1, TransactionType.EXPENSE, 12_000, 2, 1_000L),
        )

        val violations = LedgerRules.check(
            accounts = listOf(card),
            goals = emptyList(),
            entries = entries,
        )

        assertThat(violations).isNotEmpty()
        assertThat(violations.first()).contains("credit limit")
    }

    @Test
    fun `a loan cannot be overpaid`() {
        val entries = listOf(
            entry(
                id = 1,
                type = TransactionType.TRANSFER,
                amountCents = 60_000,
                accountId = 1,
                occurredAt = 1_000L,
                transferAccountId = 3,
            ),
        )

        val violations = LedgerRules.check(
            accounts = listOf(cash, loan),
            goals = emptyList(),
            entries = entries,
        )

        assertThat(violations).isNotEmpty()
        assertThat(violations.first()).contains("overpaid")
    }

    @Test
    fun `a goal cannot be overfunded`() {
        val goal = SavingsGoal(
            id = 10,
            name = "Buffer",
            targetCents = 10_000,
            sortOrder = 0,
            archived = false,
        )
        val entries = listOf(
            entry(
                id = 1,
                type = TransactionType.TRANSFER,
                amountCents = 12_000,
                accountId = 1,
                occurredAt = 1_000L,
                goalId = 10,
            ),
        )

        val violations = LedgerRules.check(
            accounts = listOf(cash),
            goals = listOf(goal),
            entries = entries,
        )

        assertThat(violations).isNotEmpty()
        assertThat(violations.first()).contains("exceed its target")
    }

    @Test
    fun `a prepaid credit card is not treated as an overpaid debt`() {
        val prepaid = card.copy(openingBalanceCents = 5_000)

        val violations = LedgerRules.check(
            accounts = listOf(prepaid),
            goals = emptyList(),
            entries = emptyList(),
        )

        assertThat(violations).isEmpty()
    }

    @Test
    fun `a future date is rejected`() {
        val proposed = entry(0, TransactionType.EXPENSE, 1_000, 1, 5_000L)

        val error = runCatching {
            LedgerRules.requireValid(
                accounts = listOf(cash),
                goals = emptyList(),
                entries = emptyList(),
                proposed = proposed,
                now = 4_000L,
            )
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasMessageThat().contains("earlier date")
    }
}
