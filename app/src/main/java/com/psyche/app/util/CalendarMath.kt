package com.psyche.app.util

import com.psyche.app.data.TransactionType
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * Month-grid math for the activity calendar. Keeping this outside Compose makes
 * the week alignment, daily totals, and default selection testable without a UI.
 */
object CalendarMath {
    val weekStart: DayOfWeek = DayOfWeek.MONDAY

    private val weekdayNames = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")

    /** Full Monday-first weeks, padded with nulls. Never fewer than five rows. */
    fun monthCells(
        month: YearMonth,
        weekStart: DayOfWeek = this.weekStart,
    ): List<LocalDate?> {
        val first = month.atDay(1)
        val leading = (first.dayOfWeek.value - weekStart.value + 7) % 7
        val length = month.lengthOfMonth()
        val weeks = ((leading + length + 6) / 7).coerceAtLeast(5)
        return List(weeks * 7) { index ->
            val day = index - leading + 1
            if (day in 1..length) month.atDay(day) else null
        }
    }

    fun weekdayLabels(weekStart: DayOfWeek = this.weekStart): List<String> {
        val start = weekdayNames.indexOf(weekStart.name.take(3))
        return List(7) { offset -> weekdayNames[(start + offset) % 7] }
    }

    fun dateOf(
        occurredAt: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): LocalDate = Instant.ofEpochMilli(occurredAt).atZone(zone).toLocalDate()

    fun activityByDate(
        rows: List<ActivityRow>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Map<LocalDate, List<ActivityRow>> = rows.groupBy { dateOf(it.entry.occurredAt, zone) }

    /** Expenses plus debt interest, matching the board's day header. */
    fun daySpentCents(rows: List<ActivityRow>): Long = rows.sumOf { row ->
        when (row.entry.type) {
            TransactionType.EXPENSE -> row.entry.amountCents
            TransactionType.TRANSFER -> row.entry.interestCents
            TransactionType.INCOME, TransactionType.ADJUSTMENT -> 0L
        }
    }

    fun dayIncomeCents(rows: List<ActivityRow>): Long = rows.sumOf { row ->
        if (row.entry.type == TransactionType.INCOME) row.entry.amountCents else 0L
    }

    /**
     * The most useful day to open: today when it has rows, otherwise the newest
     * row in the month, otherwise today (or the first of the month when viewing
     * a month that does not contain today).
     */
    fun defaultSelectedDate(
        rows: List<ActivityRow>,
        month: YearMonth,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): LocalDate {
        val dates = rows.map { dateOf(it.entry.occurredAt, zone) }
        val todayInMonth = YearMonth.from(today) == month
        return when {
            todayInMonth && dates.any { it == today } -> today
            dates.isNotEmpty() -> dates.max()
            todayInMonth -> today
            else -> month.atDay(1)
        }
    }
}
