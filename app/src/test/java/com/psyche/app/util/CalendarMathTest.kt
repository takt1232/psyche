package com.psyche.app.util

import com.google.common.truth.Truth.assertThat
import com.psyche.app.data.LedgerEntry
import com.psyche.app.data.TransactionType
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Test

class CalendarMathTest {

    private val zone = ZoneId.of("Asia/Manila")

    @Test
    fun `monday-first grid pads the first week and keeps every day once`() {
        val month = YearMonth.of(2026, 11)
        val cells = CalendarMath.monthCells(month, DayOfWeek.MONDAY)

        assertThat(cells).hasSize(42)
        assertThat(cells.take(6)).containsExactly(null, null, null, null, null, null)
        assertThat(cells[6]).isEqualTo(LocalDate.of(2026, 11, 1))
        assertThat(cells.filterNotNull()).hasSize(30)
        assertThat(cells.filterNotNull().toSet()).hasSize(30)
    }

    @Test
    fun `a short month still renders at least five rows`() {
        val cells = CalendarMath.monthCells(YearMonth.of(2026, 2))

        assertThat(cells).hasSize(35)
        assertThat(cells.filterNotNull()).hasSize(28)
    }

    @Test
    fun `a month that spans six weeks gets six rows`() {
        val cells = CalendarMath.monthCells(YearMonth.of(2026, 8))

        assertThat(cells).hasSize(42)
        assertThat(cells.filterNotNull()).hasSize(31)
    }

    @Test
    fun `weekday labels follow the week start`() {
        assertThat(CalendarMath.weekdayLabels(DayOfWeek.MONDAY))
            .containsExactly("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")
            .inOrder()
        assertThat(CalendarMath.weekdayLabels(DayOfWeek.SUNDAY))
            .containsExactly("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT")
            .inOrder()
    }

    @Test
    fun `daily spending includes interest and skips transfer principal`() {
        val rows = listOf(
            row(id = 1, type = TransactionType.EXPENSE, amountCents = 12_000),
            row(
                id = 2,
                type = TransactionType.TRANSFER,
                amountCents = 50_000,
                interestCents = 1_500,
            ),
            row(id = 3, type = TransactionType.INCOME, amountCents = 20_000),
        )

        assertThat(CalendarMath.daySpentCents(rows)).isEqualTo(13_500)
        assertThat(CalendarMath.dayIncomeCents(rows)).isEqualTo(20_000)
    }

    @Test
    fun `the default day prefers today when it has rows`() {
        val today = LocalDate.of(2026, 11, 14)
        val rows = listOf(
            row(id = 1, type = TransactionType.EXPENSE, amountCents = 1_000, date = today),
            row(
                id = 2,
                type = TransactionType.EXPENSE,
                amountCents = 2_000,
                date = today.minusDays(3),
            ),
        )

        assertThat(
            CalendarMath.defaultSelectedDate(
                rows = rows,
                month = YearMonth.of(2026, 11),
                today = today,
                zone = zone,
            ),
        ).isEqualTo(today)
    }

    @Test
    fun `the default day falls back to the newest row`() {
        val today = LocalDate.of(2026, 11, 14)
        val newest = LocalDate.of(2026, 11, 9)
        val rows = listOf(
            row(id = 1, type = TransactionType.EXPENSE, amountCents = 1_000, date = newest),
            row(
                id = 2,
                type = TransactionType.EXPENSE,
                amountCents = 2_000,
                date = newest.minusDays(2),
            ),
        )

        assertThat(
            CalendarMath.defaultSelectedDate(
                rows = rows,
                month = YearMonth.of(2026, 11),
                today = today,
                zone = zone,
            ),
        ).isEqualTo(newest)
    }

    @Test
    fun `an empty past month selects its first day`() {
        assertThat(
            CalendarMath.defaultSelectedDate(
                rows = emptyList(),
                month = YearMonth.of(2026, 10),
                today = LocalDate.of(2026, 11, 14),
                zone = zone,
            ),
        ).isEqualTo(LocalDate.of(2026, 10, 1))
    }

    @Test
    fun `rows are grouped by their local date`() {
        val first = LocalDate.of(2026, 11, 14)
        val second = LocalDate.of(2026, 11, 15)
        val rows = listOf(
            row(id = 1, type = TransactionType.EXPENSE, amountCents = 1_000, date = first),
            row(id = 2, type = TransactionType.INCOME, amountCents = 2_000, date = first),
            row(id = 3, type = TransactionType.EXPENSE, amountCents = 3_000, date = second),
        )

        val grouped = CalendarMath.activityByDate(rows, zone)

        assertThat(grouped[first]).hasSize(2)
        assertThat(grouped[second]).hasSize(1)
    }

    private fun row(
        id: Long,
        type: TransactionType,
        amountCents: Long,
        date: LocalDate = LocalDate.of(2026, 11, 14),
        interestCents: Long = 0,
    ): ActivityRow {
        val at = date.atStartOfDay(zone).toInstant().toEpochMilli()
        return ActivityRow(
            entry = LedgerEntry(
                id = id,
                type = type,
                amountCents = amountCents,
                accountId = 1,
                categoryId = null,
                transferAccountId = if (type == TransactionType.TRANSFER) 2 else null,
                goalId = null,
                description = "",
                occurredAt = at,
                createdAt = at,
                needsAttention = false,
                interestCents = interestCents,
            ),
            netAfterCents = null,
            accountName = "Cash",
            categoryName = "Food",
            destinationName = null,
        )
    }
}
