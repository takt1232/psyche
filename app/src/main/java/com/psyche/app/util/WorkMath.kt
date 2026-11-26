package com.psyche.app.util

import com.psyche.app.data.WorkEntry
import com.psyche.app.data.WorkPayout
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

data class WorkDaySummary(
    val date: LocalDate,
    val entries: List<WorkEntry>,
    val earnedCents: Long,
    val durationMinutes: Int,
)

data class WorkMonthSummary(
    val month: YearMonth,
    val days: List<WorkDaySummary>,
    val earnedCents: Long,
    val durationMinutes: Int,
    val paidCents: Long,
) {
    val entryCount: Int get() = days.sumOf { it.entries.size }
}

data class WorkUnpaidSummary(
    val entries: List<WorkEntry>,
    val totalCents: Long,
) {
    val entryCount: Int get() = entries.size
    val oldestStartAt: Long? get() = entries.minOfOrNull { it.startAt }
    val newestStartAt: Long? get() = entries.maxOfOrNull { it.startAt }
}

/**
 * Pure DTR math. A day rate is prorated across the standard day stored on the
 * entry: ₱540 over 8 hours is ₱67.50/hour, so a 4-hour block earns ₱270.
 */
object WorkMath {
    const val MINUTES_PER_DAY = 24 * 60
    const val DEFAULT_DAY_MINUTES = 8 * 60

    fun durationMinutes(entry: WorkEntry): Int =
        durationMinutes(entry.startAt, entry.endAt)

    fun durationMinutes(startAt: Long, endAt: Long): Int =
        ((endAt - startAt).coerceAtLeast(0L) / 60_000L).toInt()

    fun earnedCents(entry: WorkEntry): Long =
        earnedCents(
            dayRateCents = entry.dayRateCents,
            durationMinutes = durationMinutes(entry),
            dayMinutes = entry.dayMinutes,
        )

    fun earnedCents(dayRateCents: Long, durationMinutes: Int, dayMinutes: Int): Long {
        if (dayRateCents <= 0L || durationMinutes <= 0 || dayMinutes <= 0) return 0L
        return (dayRateCents * durationMinutes + dayMinutes / 2) / dayMinutes
    }

    fun hourlyRateCents(dayRateCents: Long, dayMinutes: Int): Long =
        if (dayRateCents <= 0L || dayMinutes <= 0) {
            0L
        } else {
            (dayRateCents * 60 + dayMinutes / 2) / dayMinutes
        }

    fun dateOf(entry: WorkEntry, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        Instant.ofEpochMilli(entry.startAt).atZone(zone).toLocalDate()

    fun summarizeMonth(
        entries: List<WorkEntry>,
        month: YearMonth,
        zone: ZoneId = ZoneId.systemDefault(),
    ): WorkMonthSummary {
        val inMonth = entries.filter { YearMonth.from(dateOf(it, zone)) == month }
        val groups = inMonth
            .groupBy { dateOf(it, zone) }
            .entries
            .sortedByDescending { it.key }
            .map { (date, dayEntries) ->
                val sorted = dayEntries.sortedBy { it.startAt }
                WorkDaySummary(
                    date = date,
                    entries = sorted,
                    earnedCents = sorted.sumOf { earnedCents(it) },
                    durationMinutes = sorted.sumOf { durationMinutes(it) },
                )
            }
        return WorkMonthSummary(
            month = month,
            days = groups,
            earnedCents = groups.sumOf { it.earnedCents },
            durationMinutes = groups.sumOf { it.durationMinutes },
            paidCents = inMonth.filter { it.isPaid }.sumOf { earnedCents(it) },
        )
    }

    fun summarizeUnpaid(
        entries: List<WorkEntry>,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): WorkUnpaidSummary {
        val unpaid = entries
            .filter { !it.isPaid && !dateOf(it, zone).isAfter(today) }
            .sortedBy { it.startAt }
        return WorkUnpaidSummary(
            entries = unpaid,
            totalCents = unpaid.sumOf { earnedCents(it) },
        )
    }

    fun payoutsInMonth(
        payouts: List<WorkPayout>,
        month: YearMonth,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<WorkPayout> = payouts
        .filter {
            YearMonth.from(
                Instant.ofEpochMilli(it.paidAt).atZone(zone).toLocalDate(),
            ) == month
        }
        .sortedByDescending { it.paidAt }

    fun entriesForPayout(entries: List<WorkEntry>, payoutId: Long): List<WorkEntry> =
        entries.filter { it.payoutId == payoutId }.sortedBy { it.startAt }
}
