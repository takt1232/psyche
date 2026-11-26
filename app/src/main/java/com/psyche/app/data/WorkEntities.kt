package com.psyche.app.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One block of work in the DTR module. Pay is derived from [dayRateCents] and
 * the hours between [startAt] and [endAt]; it is never stored, so edits
 * recalculate automatically. [dayMinutes] is the standard day used when the
 * entry was saved, which keeps old pay stable if the setting changes later.
 */
@Entity(
    tableName = "work_entries",
    indices = [
        Index("startAt"),
        Index("payoutId"),
    ],
)
data class WorkEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val client: String,
    val task: String,
    val startAt: Long,
    val endAt: Long,
    val dayRateCents: Long,
    val dayMinutes: Int,
    val createdAt: Long,
    val payoutId: Long? = null,
)

/**
 * A salary receipt. It groups work entries and links the one finance income
 * entry created when the salary was received.
 */
@Entity(
    tableName = "work_payouts",
    indices = [
        Index("paidAt"),
        Index("accountId"),
    ],
)
data class WorkPayoutEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val paidAt: Long,
    val totalCents: Long,
    val accountId: Long,
    val ledgerEntryId: Long?,
    val note: String,
    val createdAt: Long,
)
