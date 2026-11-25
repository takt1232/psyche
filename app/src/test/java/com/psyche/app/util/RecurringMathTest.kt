package com.psyche.app.util

import com.google.common.truth.Truth.assertThat
import com.psyche.app.data.RecurringIntervalUnit
import com.psyche.app.data.RecurringPayment
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Test

class RecurringMathTest {

    private val zone = ZoneId.of("Asia/Manila")

    private fun bill(
        intervalCount: Int = 1,
        intervalUnit: RecurringIntervalUnit = RecurringIntervalUnit.MONTH,
        firstDue: LocalDate = LocalDate.of(2026, 1, 31),
        nextIndex: Int = 0,
        amountCents: Long = 100_000,
    ): RecurringPayment = RecurringPayment(
        id = 1,
        name = "Test",
        amountCents = amountCents,
        accountId = 1,
        categoryId = null,
        note = "",
        intervalCount = intervalCount,
        intervalUnit = intervalUnit,
        firstDueAt = RecurringMath.startOfDay(firstDue, zone),
        nextDueAt = RecurringMath.startOfDay(
            RecurringMath.occurrence(firstDue, nextIndex, intervalUnit, intervalCount),
            zone,
        ),
        nextOccurrenceIndex = nextIndex,
        lastPaidForDueAt = null,
        lastPaidAt = null,
        sortOrder = 0,
        archived = false,
    )

    @Test
    fun `monthly last day clamps in short months and returns to the anchor`() {
        val anchor = LocalDate.of(2026, 1, 31)

        assertThat(RecurringMath.occurrence(anchor, 1, RecurringIntervalUnit.MONTH, 1))
            .isEqualTo(LocalDate.of(2026, 2, 28))
        assertThat(RecurringMath.occurrence(anchor, 2, RecurringIntervalUnit.MONTH, 1))
            .isEqualTo(LocalDate.of(2026, 3, 31))
        assertThat(RecurringMath.occurrence(anchor, 3, RecurringIntervalUnit.MONTH, 1))
            .isEqualTo(LocalDate.of(2026, 4, 30))
        assertThat(RecurringMath.occurrence(anchor, 4, RecurringIntervalUnit.MONTH, 1))
            .isEqualTo(LocalDate.of(2026, 5, 31))
    }

    @Test
    fun `leap day yearly bills clamp and return on a leap year`() {
        val anchor = LocalDate.of(2024, 2, 29)

        assertThat(RecurringMath.occurrence(anchor, 1, RecurringIntervalUnit.YEAR, 1))
            .isEqualTo(LocalDate.of(2025, 2, 28))
        assertThat(RecurringMath.occurrence(anchor, 4, RecurringIntervalUnit.YEAR, 1))
            .isEqualTo(LocalDate.of(2028, 2, 29))
    }

    @Test
    fun `custom weekly and monthly intervals step from the anchor`() {
        val anchor = LocalDate.of(2026, 11, 2)

        assertThat(RecurringMath.occurrence(anchor, 3, RecurringIntervalUnit.WEEK, 2))
            .isEqualTo(LocalDate.of(2026, 12, 14))
        assertThat(RecurringMath.occurrence(anchor, 2, RecurringIntervalUnit.MONTH, 3))
            .isEqualTo(LocalDate.of(2027, 5, 2))
    }

    @Test
    fun `index on or after finds the next cycle`() {
        val anchor = LocalDate.of(2026, 11, 2)

        val index = RecurringMath.indexOnOrAfter(
            anchor = anchor,
            unit = RecurringIntervalUnit.WEEK,
            count = 1,
            date = LocalDate.of(2026, 11, 10),
        )

        assertThat(index).isEqualTo(2)
        assertThat(RecurringMath.occurrence(anchor, index, RecurringIntervalUnit.WEEK, 1))
            .isEqualTo(LocalDate.of(2026, 11, 16))
    }

    @Test
    fun `status and overdue cycles follow the local date`() {
        val overdue = RecurringMath.summarize(
            payment = bill(
                intervalUnit = RecurringIntervalUnit.WEEK,
                firstDue = LocalDate.of(2026, 11, 2),
            ),
            today = LocalDate.of(2026, 11, 20),
            zone = zone,
        )
        val today = RecurringMath.summarize(
            payment = bill(firstDue = LocalDate.of(2026, 11, 20)),
            today = LocalDate.of(2026, 11, 20),
            zone = zone,
        )
        val soon = RecurringMath.summarize(
            payment = bill(firstDue = LocalDate.of(2026, 11, 27)),
            today = LocalDate.of(2026, 11, 20),
            zone = zone,
        )
        val later = RecurringMath.summarize(
            payment = bill(firstDue = LocalDate.of(2026, 11, 28)),
            today = LocalDate.of(2026, 11, 20),
            zone = zone,
        )

        assertThat(overdue.status).isEqualTo(BillStatus.OVERDUE)
        assertThat(overdue.overdueCycles).isEqualTo(3)
        assertThat(today.status).isEqualTo(BillStatus.DUE_TODAY)
        assertThat(soon.status).isEqualTo(BillStatus.DUE_SOON)
        assertThat(later.status).isEqualTo(BillStatus.UPCOMING)
    }

    @Test
    fun `next future index skips every missed cycle`() {
        val payment = bill(
            intervalUnit = RecurringIntervalUnit.WEEK,
            firstDue = LocalDate.of(2026, 11, 2),
        )

        val index = RecurringMath.nextFutureIndex(
            payment = payment,
            today = LocalDate.of(2026, 11, 20),
            zone = zone,
        )

        assertThat(index).isEqualTo(3)
        assertThat(RecurringMath.occurrence(
            RecurringMath.localDate(payment.firstDueAt, zone),
            index,
            payment.intervalUnit,
            payment.intervalCount,
        )).isEqualTo(LocalDate.of(2026, 11, 23))
    }

    @Test
    fun `monthly equivalent normalises each cadence`() {
        assertThat(
            RecurringMath.monthlyEquivalentCents(
                bill(amountCents = 100_000),
            ),
        ).isEqualTo(100_000)
        assertThat(
            RecurringMath.monthlyEquivalentCents(
                bill(intervalCount = 1, intervalUnit = RecurringIntervalUnit.WEEK, amountCents = 100_000),
            ),
        ).isEqualTo(433_333)
        assertThat(
            RecurringMath.monthlyEquivalentCents(
                bill(intervalCount = 2, intervalUnit = RecurringIntervalUnit.WEEK, amountCents = 100_000),
            ),
        ).isEqualTo(216_667)
        assertThat(
            RecurringMath.monthlyEquivalentCents(
                bill(intervalCount = 1, intervalUnit = RecurringIntervalUnit.YEAR, amountCents = 1_200_000),
            ),
        ).isEqualTo(100_000)
    }

    @Test
    fun `due labels and ordinals are readable`() {
        assertThat(RecurringMath.dueLabel(-2)).isEqualTo("2D OVERDUE")
        assertThat(RecurringMath.dueLabel(0)).isEqualTo("DUE TODAY")
        assertThat(RecurringMath.dueLabel(5)).isEqualTo("DUE IN 5D")
        assertThat(RecurringMath.dueLabel(12)).isEqualTo("IN 12D")
        assertThat(RecurringMath.ordinal(1)).isEqualTo("1st")
        assertThat(RecurringMath.ordinal(2)).isEqualTo("2nd")
        assertThat(RecurringMath.ordinal(3)).isEqualTo("3rd")
        assertThat(RecurringMath.ordinal(11)).isEqualTo("11th")
        assertThat(RecurringMath.ordinal(22)).isEqualTo("22nd")
    }
}

