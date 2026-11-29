package com.psyche.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: String,
    val openingBalanceCents: Long,
    val creditLimitCents: Long,
    val lastFour: String?,
    val sortOrder: Int,
    val archived: Boolean,
    @ColumnInfo(defaultValue = "0") val isDefault: Boolean = false,
    @ColumnInfo(defaultValue = "0") val openingLocked: Boolean = false,
)

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sortOrder: Int,
    val archived: Boolean,
)

@Entity(
    tableName = "ledger_entries",
    indices = [
        Index("occurredAt"),
        Index("accountId"),
        Index("categoryId"),
        Index("goalId"),
        Index("fromGoalId"),
        Index("recurringPaymentId"),
    ],
)
data class LedgerEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val amountCents: Long,
    val accountId: Long,
    val categoryId: Long?,
    val transferAccountId: Long?,
    val goalId: Long?,
    val description: String,
    val occurredAt: Long,
    val createdAt: Long,
    val needsAttention: Boolean,
    @ColumnInfo(defaultValue = "0") val interestCents: Long = 0,
    val recurringPaymentId: Long? = null,
    /** Set when a goal releases money back into an account. */
    val fromGoalId: Long? = null,
    /** The bill cycle this payment covered, so a reversal can restore it. */
    val recurringDueAt: Long? = null,
)

/**
 * Append-only history for edits, deletes, and restores. A revision keeps the
 * before/after money fields so a corrected record can never disappear.
 */
@Entity(
    tableName = "entry_revisions",
    indices = [
        Index("entryId"),
        Index("changedAt"),
    ],
)
data class EntryRevisionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val entryId: Long,
    val action: String,
    val reason: String?,
    val changedAt: Long,
    val beforeType: String?,
    val beforeAmountCents: Long?,
    val beforeInterestCents: Long?,
    val beforeAccountId: Long?,
    val beforeTransferAccountId: Long?,
    val beforeGoalId: Long?,
    val beforeFromGoalId: Long?,
    val beforeCategoryId: Long?,
    val beforeDescription: String?,
    val beforeOccurredAt: Long?,
    val afterType: String?,
    val afterAmountCents: Long?,
    val afterInterestCents: Long?,
    val afterAccountId: Long?,
    val afterTransferAccountId: Long?,
    val afterGoalId: Long?,
    val afterFromGoalId: Long?,
    val afterCategoryId: Long?,
    val afterDescription: String?,
    val afterOccurredAt: Long?,
)

/**
 * One schedule row per debt account. The outstanding balance is still derived
 * from the account and ledger; this table only holds the terms used to project
 * the amortization.
 */
@Entity(tableName = "debt_terms")
data class DebtTermsEntity(
    @PrimaryKey val accountId: Long,
    val originalPrincipalCents: Long,
    val annualRateBps: Int,
    val interestMethod: String,
    val termMonths: Int,
    val firstDueAt: Long,
    val paymentsPerYear: Int,
    val scheduleStartBalanceCents: Long,
    val scheduleStartAt: Long,
    val counterparty: String?,
    @ColumnInfo(defaultValue = "0") val downPaymentCents: Long = 0,
    @ColumnInfo(defaultValue = "1") val intervalCount: Int = 1,
    @ColumnInfo(defaultValue = "month") val intervalUnit: String = "month",
)

@Entity(tableName = "savings_goals")
data class GoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val targetCents: Long,
    val sortOrder: Int,
    val archived: Boolean,
)

@Entity(tableName = "quick_transactions")
data class QuickTransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val type: String,
    val amountCents: Long,
    val accountId: Long,
    val categoryId: Long?,
    val note: String,
    val sortOrder: Int,
    val archived: Boolean,
)

/**
 * A repeating bill or subscription. This is only a template: paying it writes a
 * normal ledger expense. [nextOccurrenceIndex] is always measured from
 * [firstDueAt], so a monthly 31st never drifts to the 28th after February.
 */
@Entity(
    tableName = "recurring_payments",
    indices = [
        Index("accountId"),
        Index("categoryId"),
    ],
)
data class RecurringPaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val amountCents: Long,
    val accountId: Long,
    val categoryId: Long?,
    val note: String,
    val intervalCount: Int,
    val intervalUnit: String,
    val firstDueAt: Long,
    val nextDueAt: Long,
    val nextOccurrenceIndex: Int,
    val lastPaidForDueAt: Long?,
    val lastPaidAt: Long?,
    val sortOrder: Int,
    val archived: Boolean,
)

@Entity(tableName = "app_settings")
data class SettingEntity(
    @PrimaryKey val key: String,
    val value: String,
)
