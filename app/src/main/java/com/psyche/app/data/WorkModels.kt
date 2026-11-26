package com.psyche.app.data

data class WorkEntry(
    val id: Long,
    val client: String,
    val task: String,
    val startAt: Long,
    val endAt: Long,
    val dayRateCents: Long,
    val dayMinutes: Int,
    val createdAt: Long,
    val payoutId: Long?,
) {
    val isPaid: Boolean get() = payoutId != null
}

data class WorkPayout(
    val id: Long,
    val paidAt: Long,
    val totalCents: Long,
    val accountId: Long,
    val ledgerEntryId: Long?,
    val note: String,
    val createdAt: Long,
)

/** Enough information for the salary snackbar undo to reverse the receipt. */
data class WorkSalaryResult(
    val payoutId: Long,
    val incomeEntryId: Long,
    val totalCents: Long,
    val entryCount: Int,
)

fun WorkEntryEntity.toDomain() = WorkEntry(
    id = id,
    client = client,
    task = task,
    startAt = startAt,
    endAt = endAt,
    dayRateCents = dayRateCents,
    dayMinutes = dayMinutes,
    createdAt = createdAt,
    payoutId = payoutId,
)

fun WorkPayoutEntity.toDomain() = WorkPayout(
    id = id,
    paidAt = paidAt,
    totalCents = totalCents,
    accountId = accountId,
    ledgerEntryId = ledgerEntryId,
    note = note,
    createdAt = createdAt,
)

fun WorkEntry.toEntity() = WorkEntryEntity(
    id = id,
    client = client,
    task = task,
    startAt = startAt,
    endAt = endAt,
    dayRateCents = dayRateCents,
    dayMinutes = dayMinutes,
    createdAt = createdAt,
    payoutId = payoutId,
)
