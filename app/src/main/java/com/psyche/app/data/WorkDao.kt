package com.psyche.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
abstract class WorkDao {

    @Query("SELECT * FROM work_entries ORDER BY startAt DESC, id DESC")
    abstract fun observeWorkEntries(): Flow<List<WorkEntryEntity>>

    @Query("SELECT * FROM work_payouts ORDER BY paidAt DESC, id DESC")
    abstract fun observeWorkPayouts(): Flow<List<WorkPayoutEntity>>

    @Query("SELECT * FROM work_entries")
    abstract suspend fun allWorkEntries(): List<WorkEntryEntity>

    @Query("SELECT * FROM work_payouts")
    abstract suspend fun allWorkPayouts(): List<WorkPayoutEntity>

    @Query(
        "SELECT * FROM work_entries WHERE payoutId IS NULL AND startAt <= :cutoff " +
            "ORDER BY startAt ASC, id ASC",
    )
    abstract suspend fun unpaidEntriesUpTo(cutoff: Long): List<WorkEntryEntity>

    @Query("SELECT * FROM work_entries WHERE id = :id")
    abstract suspend fun workEntryFor(id: Long): WorkEntryEntity?

    @Query("SELECT * FROM work_payouts WHERE id = :id")
    abstract suspend fun workPayoutFor(id: Long): WorkPayoutEntity?

    @Query(
        "SELECT * FROM work_entries WHERE payoutId = :payoutId " +
            "ORDER BY startAt ASC, id ASC",
    )
    abstract suspend fun entriesForPayout(payoutId: Long): List<WorkEntryEntity>

    @Insert
    abstract suspend fun insertWorkEntry(entry: WorkEntryEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun restoreWorkEntry(entry: WorkEntryEntity): Long

    @Update
    abstract suspend fun updateWorkEntry(entry: WorkEntryEntity)

    @Query("DELETE FROM work_entries WHERE id = :id")
    abstract suspend fun deleteWorkEntry(id: Long)

    @Insert
    abstract suspend fun insertWorkPayout(payout: WorkPayoutEntity): Long

    @Query("DELETE FROM work_payouts WHERE id = :id")
    abstract suspend fun deleteWorkPayout(id: Long)

    @Query("UPDATE work_entries SET payoutId = :payoutId WHERE id IN (:ids)")
    abstract suspend fun markPaid(ids: List<Long>, payoutId: Long)

    @Query("UPDATE work_entries SET payoutId = NULL WHERE payoutId = :payoutId")
    abstract suspend fun clearPayout(payoutId: Long)
}
