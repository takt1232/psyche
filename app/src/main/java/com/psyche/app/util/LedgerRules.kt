package com.psyche.app.util

import com.psyche.app.data.Account
import com.psyche.app.data.LedgerEntry
import com.psyche.app.data.SavingsGoal
import com.psyche.app.data.TransactionType
import java.time.ZoneId
import kotlin.math.absoluteValue

/**
 * The one place that checks the ledger as a whole. A proposed entry is replayed
 * chronologically, so a backdated edit cannot silently overdraw an account or
 * overpay a debt that later entries depend on.
 */
object LedgerRules {

    fun requireValid(
        accounts: List<Account>,
        goals: List<SavingsGoal>,
        entries: List<LedgerEntry>,
        proposed: LedgerEntry? = null,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ) {
        if (proposed != null) {
            require(proposed.occurredAt > 0) { "Choose a valid date." }
            require(proposed.occurredAt <= now) { "Choose today or an earlier date." }
            require(proposed.amountCents != 0L) { "Enter an amount." }
            if (proposed.type == TransactionType.ADJUSTMENT) {
                require(proposed.amountCents.absoluteValue <= Money.MAX_DEBT_CENTS) {
                    "Enter a valid adjustment."
                }
            } else {
                require(proposed.amountCents in 1..Money.MAX_AMOUNT_CENTS) {
                    "Enter an amount between \u20B10.01 and \u20B1999,999.99."
                }
                require(proposed.interestCents in 0..Money.MAX_AMOUNT_CENTS) {
                    "Enter a valid interest amount."
                }
            }
        }
        val violations = check(accounts, goals, entries, zone)
        require(violations.isEmpty()) { violations.first() }
    }

    fun check(
        accounts: List<Account>,
        goals: List<SavingsGoal>,
        entries: List<LedgerEntry>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<String> {
        val accountById = accounts.associateBy { it.id }
        val balances = accounts.associate { it.id to it.openingBalanceCents }.toMutableMap()
        val saved = goals.associate { it.id to 0L }.toMutableMap()
        val violations = mutableListOf<String>()

        entries
            .sortedWith(
                compareBy<LedgerEntry> { it.occurredAt }
                    .thenBy { if (it.id == 0L) Long.MAX_VALUE else it.id },
            )
            .forEach { entry ->
                if (!balances.containsKey(entry.accountId)) {
                    violations += "An entry points at an account that no longer exists."
                    return@forEach
                }
                when (entry.type) {
                    TransactionType.ADJUSTMENT -> {
                        balances[entry.accountId] =
                            (balances[entry.accountId] ?: 0L) + entry.amountCents
                    }

                    TransactionType.EXPENSE -> {
                        balances[entry.accountId] =
                            (balances[entry.accountId] ?: 0L) - entry.amountCents
                    }

                    TransactionType.INCOME -> {
                        balances[entry.accountId] =
                            (balances[entry.accountId] ?: 0L) + entry.amountCents
                    }

                    TransactionType.TRANSFER -> {
                        if (entry.fromGoalId != null) {
                            balances[entry.accountId] =
                                (balances[entry.accountId] ?: 0L) + entry.amountCents
                            saved[entry.fromGoalId] =
                                (saved[entry.fromGoalId] ?: 0L) - entry.amountCents
                        } else {
                            balances[entry.accountId] =
                                (balances[entry.accountId] ?: 0L) -
                                (entry.amountCents + entry.interestCents)
                            entry.transferAccountId?.let { destinationId ->
                                if (balances.containsKey(destinationId)) {
                                    balances[destinationId] =
                                        (balances[destinationId] ?: 0L) + entry.amountCents
                                }
                            }
                            entry.goalId?.let { goalId ->
                                if (saved.containsKey(goalId)) {
                                    saved[goalId] = (saved[goalId] ?: 0L) + entry.amountCents
                                }
                            }
                        }
                    }
                }
                val label = Formats.shortDate(entry.occurredAt, zone)
                accounts.filterNot { it.archived }.forEach { account ->
                    val balance = balances[account.id] ?: return@forEach
                    when {
                        account.type.isLiquid && balance < 0 -> {
                            violations += "This would leave ${account.name} at " +
                                "${Money.formatPeso(balance)} on $label. " +
                                "Add money before that date or choose another account."
                        }

                        account.isCredit && balance < -account.creditLimitCents -> {
                            val over = -balance - account.creditLimitCents
                            violations += "This would exceed the credit limit on " +
                                "${account.name} by ${Money.formatPeso(over)} on $label."
                        }

                        account.type.isLiability && !account.isCredit && balance > 0 -> {
                            violations += "${account.name} would be overpaid by " +
                                "${Money.formatPeso(balance)} on $label."
                        }

                        account.type.isReceivable && balance < 0 -> {
                            violations += "${account.name} would be over-collected by " +
                                "${Money.formatPeso(-balance)} on $label."
                        }
                    }
                }
                goals.filterNot { it.archived }.forEach { goal ->
                    val goalSaved = saved[goal.id] ?: return@forEach
                    when {
                        goalSaved < 0 -> {
                            violations += "${goal.name} would hold a negative amount on $label."
                        }

                        goalSaved > goal.targetCents -> {
                            violations += "${goal.name} would exceed its target by " +
                                "${Money.formatPeso(goalSaved - goal.targetCents)} on $label."
                        }
                    }
                }
            }
        return violations
    }
}
