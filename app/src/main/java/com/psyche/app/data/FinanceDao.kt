package com.psyche.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
abstract class FinanceDao {

    @Query("SELECT * FROM accounts ORDER BY archived ASC, sortOrder ASC, id ASC")
    abstract fun observeAccounts(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM categories ORDER BY archived ASC, sortOrder ASC, id ASC")
    abstract fun observeCategories(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM ledger_entries ORDER BY occurredAt DESC, id DESC")
    abstract fun observeEntries(): Flow<List<LedgerEntryEntity>>

    @Query("SELECT * FROM savings_goals ORDER BY archived ASC, sortOrder ASC, id ASC")
    abstract fun observeGoals(): Flow<List<GoalEntity>>

    @Query("SELECT * FROM quick_transactions ORDER BY archived ASC, sortOrder ASC, id ASC")
    abstract fun observeQuickTransactions(): Flow<List<QuickTransactionEntity>>

    @Query("SELECT * FROM recurring_payments ORDER BY archived ASC, sortOrder ASC, id ASC")
    abstract fun observeRecurringPayments(): Flow<List<RecurringPaymentEntity>>

    @Query("SELECT * FROM debt_terms")
    abstract fun observeDebtTerms(): Flow<List<DebtTermsEntity>>

    @Query("SELECT * FROM app_settings")
    abstract fun observeSettings(): Flow<List<SettingEntity>>

    @Query("SELECT * FROM app_settings")
    abstract suspend fun allSettings(): List<SettingEntity>

    @Query("SELECT * FROM accounts")
    abstract suspend fun allAccounts(): List<AccountEntity>

    @Query("SELECT * FROM ledger_entries")
    abstract suspend fun allEntries(): List<LedgerEntryEntity>

    @Query("SELECT * FROM categories")
    abstract suspend fun allCategories(): List<CategoryEntity>

    @Query("SELECT * FROM savings_goals")
    abstract suspend fun allGoals(): List<GoalEntity>

    @Query("SELECT * FROM quick_transactions")
    abstract suspend fun allQuickTransactions(): List<QuickTransactionEntity>

    @Query("SELECT * FROM recurring_payments")
    abstract suspend fun allRecurringPayments(): List<RecurringPaymentEntity>

    @Query("SELECT * FROM recurring_payments WHERE accountId = :accountId AND archived = 0")
    abstract suspend fun activeRecurringPaymentsForAccount(accountId: Long): List<RecurringPaymentEntity>

    @Query("SELECT * FROM recurring_payments WHERE id = :id")
    abstract suspend fun recurringPaymentFor(id: Long): RecurringPaymentEntity?

    @Query("SELECT * FROM debt_terms")
    abstract suspend fun allDebtTerms(): List<DebtTermsEntity>

    @Query("SELECT * FROM entry_revisions ORDER BY changedAt ASC, id ASC")
    abstract suspend fun allRevisions(): List<EntryRevisionEntity>

    @Query("SELECT * FROM debt_terms WHERE accountId = :accountId")
    abstract suspend fun debtTermsFor(accountId: Long): DebtTermsEntity?

    @Query("SELECT * FROM ledger_entries WHERE id = :id")
    abstract suspend fun entryFor(id: Long): LedgerEntryEntity?

    @Query(
        "SELECT * FROM ledger_entries WHERE recurringPaymentId = :paymentId " +
            "ORDER BY createdAt DESC, id DESC",
    )
    abstract suspend fun entriesForRecurringPayment(paymentId: Long): List<LedgerEntryEntity>

    @Query("UPDATE accounts SET openingLocked = 1 WHERE id IN (:ids)")
    abstract suspend fun markOpeningLocked(ids: List<Long>)

    @Insert
    abstract suspend fun insertRevision(revision: EntryRevisionEntity): Long

    @Query(
        "SELECT * FROM entry_revisions WHERE entryId = :entryId " +
            "ORDER BY changedAt DESC, id DESC",
    )
    abstract fun observeRevisions(entryId: Long): Flow<List<EntryRevisionEntity>>

    @Query(
        "SELECT * FROM entry_revisions WHERE entryId = :entryId " +
            "ORDER BY changedAt DESC, id DESC",
    )
    abstract suspend fun revisionsFor(entryId: Long): List<EntryRevisionEntity>

    @Query(
        "SELECT * FROM entry_revisions ORDER BY changedAt DESC, id DESC LIMIT :limit",
    )
    abstract fun observeRecentRevisions(limit: Int): Flow<List<EntryRevisionEntity>>

    @Query(
        "SELECT * FROM entry_revisions ORDER BY changedAt DESC, id DESC LIMIT :limit",
    )
    abstract suspend fun recentRevisions(limit: Int): List<EntryRevisionEntity>

    @Query("SELECT * FROM quick_transactions WHERE accountId = :accountId AND archived = 0")
    abstract suspend fun activeQuickTransactionsForAccount(accountId: Long): List<QuickTransactionEntity>

    @Upsert
    abstract suspend fun upsertAccount(account: AccountEntity): Long

    @Upsert
    abstract suspend fun upsertQuickTransaction(quickTransaction: QuickTransactionEntity): Long

    @Upsert
    abstract suspend fun upsertRecurringPayment(payment: RecurringPaymentEntity): Long

    @Upsert
    abstract suspend fun upsertCategory(category: CategoryEntity): Long

    @Upsert
    abstract suspend fun upsertGoal(goal: GoalEntity): Long

    @Upsert
    abstract suspend fun upsertDebtTerms(terms: DebtTermsEntity)

    @Query("DELETE FROM debt_terms WHERE accountId = :accountId")
    abstract suspend fun deleteDebtTerms(accountId: Long)

    @Upsert
    abstract suspend fun upsertSetting(setting: SettingEntity)

    @Insert
    abstract suspend fun insertEntry(entry: LedgerEntryEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun restoreEntry(entry: LedgerEntryEntity): Long

    @Update
    abstract suspend fun updateEntry(entry: LedgerEntryEntity)

    @Query("DELETE FROM ledger_entries WHERE id = :id")
    abstract suspend fun deleteEntry(id: Long)

    @Query("UPDATE ledger_entries SET needsAttention = 0")
    abstract suspend fun clearHighlights()

    @Query("UPDATE ledger_entries SET needsAttention = 0 WHERE id = :id")
    abstract suspend fun clearHighlight(id: Long)

    @Transaction
    open suspend fun insertLightingEntry(entry: LedgerEntryEntity): Long {
        clearHighlights()
        return insertEntry(entry.copy(needsAttention = true))
    }
}
