package com.psyche.app.util

import com.google.common.truth.Truth.assertThat
import com.psyche.app.data.WorkEntry
import com.psyche.app.data.WorkPayout
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Test

class WorkMathTest {

    private val zone = ZoneId.of("Asia/Manila")
    private val nov16 = LocalDate.of(2026, 11, 16)

    private fun at(date: LocalDate, hour: Int, minute: Int = 0): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun entry(
        id: Long = 1,
        client: String = "Client",
        task: String = "Update Client",
        date: LocalDate = nov16,
        startHour: Int = 8,
        endHour: Int = 12,
        dayRateCents: Long = 54_000,
        dayMinutes: Int = 8 * 60,
        payoutId: Long? = null,
    ): WorkEntry = WorkEntry(
        id = id,
        client = client,
        task = task,
        startAt = at(date, startHour),
        endAt = at(date, endHour),
        dayRateCents = dayRateCents,
        dayMinutes = dayMinutes,
        createdAt = 0L,
        payoutId = payoutId,
    )

    @Test
    fun `540 day rate over 8 hours gives 67 pesos 50 per hour`() {
        assertThat(WorkMath.hourlyRateCents(54_000, 8 * 60)).isEqualTo(6_750)
    }

    @Test
    fun `a 4 hour shift earns half the 540 day rate`() {
        val worked = entry()

        assertThat(WorkMath.durationMinutes(worked)).isEqualTo(4 * 60)
        assertThat(WorkMath.earnedCents(worked)).isEqualTo(27_000)
    }

    @Test
    fun `two 4 hour shifts total one 540 day`() {
        val morning = entry(id = 1, startHour = 8, endHour = 12)
        val afternoon = entry(id = 2, startHour = 13, endHour = 17)

        val summary = WorkMath.summarizeMonth(
            entries = listOf(morning, afternoon),
            month = YearMonth.of(2026, 11),
            zone = zone,
        )

        assertThat(summary.days).hasSize(1)
        assertThat(summary.days.single().earnedCents).isEqualTo(54_000)
        assertThat(summary.days.single().durationMinutes).isEqualTo(8 * 60)
        assertThat(summary.earnedCents).isEqualTo(54_000)
        assertThat(summary.durationMinutes).isEqualTo(8 * 60)
    }

    @Test
    fun `a 2 hour shift with a different day rate prorates separately`() {
        val worked = entry(
            startHour = 9,
            endHour = 11,
            dayRateCents = 100_000,
        )

        assertThat(WorkMath.earnedCents(worked)).isEqualTo(25_000)
    }

    @Test
    fun `pay rounds half up to the nearest centavo`() {
        assertThat(
            WorkMath.earnedCents(
                dayRateCents = 333,
                durationMinutes = 240,
                dayMinutes = 480,
            ),
        ).isEqualTo(167)
    }

    @Test
    fun `an overnight shift counts the next day`() {
        val start = at(nov16, 22)
        val end = at(nov16.plusDays(1), 2)

        assertThat(WorkMath.durationMinutes(start, end)).isEqualTo(4 * 60)
    }

    @Test
    fun `unpaid summary excludes paid and future work`() {
        val pastUnpaid = entry(id = 1, date = nov16.minusDays(1))
        val paid = entry(id = 2, date = nov16.minusDays(1), payoutId = 9)
        val today = entry(id = 3, date = nov16)
        val future = entry(id = 4, date = nov16.plusDays(1))

        val unpaid = WorkMath.summarizeUnpaid(
            entries = listOf(pastUnpaid, paid, today, future),
            today = nov16,
            zone = zone,
        )

        assertThat(unpaid.entryCount).isEqualTo(2)
        assertThat(unpaid.totalCents).isEqualTo(54_000)
        assertThat(unpaid.oldestStartAt).isEqualTo(pastUnpaid.startAt)
        assertThat(unpaid.newestStartAt).isEqualTo(today.startAt)
    }

    @Test
    fun `month summary keeps paid and unpaid money separate`() {
        val unpaid = entry(id = 1)
        val paid = entry(id = 2, startHour = 13, endHour = 17, payoutId = 4)

        val summary = WorkMath.summarizeMonth(
            entries = listOf(unpaid, paid),
            month = YearMonth.of(2026, 11),
            zone = zone,
        )

        assertThat(summary.earnedCents).isEqualTo(54_000)
        assertThat(summary.paidCents).isEqualTo(27_000)
        assertThat(summary.entryCount).isEqualTo(2)
    }

    @Test
    fun `payouts are filtered to the selected month`() {
        val november = WorkPayout(
            id = 1,
            paidAt = at(nov16, 18),
            totalCents = 54_000,
            accountId = 1,
            ledgerEntryId = 7,
            note = "DTR salary",
            createdAt = 0,
        )
        val october = november.copy(
            id = 2,
            paidAt = at(nov16.minusMonths(1), 18),
        )

        val payouts = WorkMath.payoutsInMonth(
            payouts = listOf(november, october),
            month = YearMonth.of(2026, 11),
            zone = zone,
        )

        assertThat(payouts.map { it.id }).containsExactly(1L)
    }
}
