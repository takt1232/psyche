package com.psyche.app.util

import com.psyche.app.data.RecurringIntervalUnit
import com.psyche.app.data.RecurringPayment
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong

enum class BillStatus {
    OVERDUE,
    DUE_TODAY,
    DUE_SOON,
    UPCOMING,
}

data class RecurringSummary(
    val payment: RecurringPayment,
    val nextDueAt: Long,
    val daysUntil: Long,
    val status: BillStatus,
    val overdueCycles: Int,
    val monthlyEquivalentCents: Long,
) {
    val cadenceLabel: String get() = RecurringMath.cadenceLabel(payment)
    val dueLabel: String get() = RecurringMath.dueLabel(daysUntil)
    val isDue: Boolean get() = status != BillStatus.UPCOMING
}

/**
 * Pure date and summary maths for recurring bills. Occurrences are always
 * derived from the original due date plus an index, which keeps a bill on the
 * 31st on the 31st after a short month and keeps a leap-day bill on 29 Feb.
 */
object RecurringMath {
    const val DUE_SOON_DAYS = 7L

    private val phLocale = Locale.forLanguageTag("en-PH")
    private val weekdayFormatter = DateTimeFormatter.ofPattern("EEE", phLocale)
    private val monthDayFormatter = DateTimeFormatter.ofPattern("MMM d", phLocale)

    fun localDate(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()

    fun startOfDay(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Long =
        date.atStartOfDay(zone).toInstant().toEpochMilli()

    fun occurrence(
        anchor: LocalDate,
        index: Int,
        unit: RecurringIntervalUnit,
        count: Int,
    ): LocalDate {
        val periods = index.toLong() * count.coerceAtLeast(1)
        return when (unit) {
            RecurringIntervalUnit.DAY -> anchor.plusDays(periods)
            RecurringIntervalUnit.WEEK -> anchor.plusWeeks(periods)
            RecurringIntervalUnit.MONTH -> anchor.plusMonths(periods)
            RecurringIntervalUnit.YEAR -> anchor.plusYears(periods)
        }
    }

    fun occurrenceAt(
        payment: RecurringPayment,
        index: Int,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long = startOfDay(
        occurrence(
            anchor = localDate(payment.firstDueAt, zone),
            index = index,
            unit = payment.intervalUnit,
            count = payment.intervalCount,
        ),
        zone,
    )

    /** First occurrence index whose date is on or after [date]. */
    fun indexOnOrAfter(
        anchor: LocalDate,
        unit: RecurringIntervalUnit,
        count: Int,
        date: LocalDate,
    ): Int {
        var index = 0
        while (occurrence(anchor, index, unit, count) < date && index < MAX_INDEX) {
            index++
        }
        return index
    }

    fun summarize(
        payment: RecurringPayment,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): RecurringSummary {
        val nextDue = localDate(payment.nextDueAt, zone)
        val days = nextDue.toEpochDay() - today.toEpochDay()
        val status = when {
            days < 0 -> BillStatus.OVERDUE
            days == 0L -> BillStatus.DUE_TODAY
            days <= DUE_SOON_DAYS -> BillStatus.DUE_SOON
            else -> BillStatus.UPCOMING
        }
        return RecurringSummary(
            payment = payment,
            nextDueAt = payment.nextDueAt,
            daysUntil = days,
            status = status,
            overdueCycles = overdueCycles(payment, today, zone),
            monthlyEquivalentCents = monthlyEquivalentCents(payment),
        )
    }

    fun summarizeAll(
        payments: List<RecurringPayment>,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<RecurringSummary> = payments
        .map { summarize(it, today, zone) }
        .sortedWith(
            compareBy<RecurringSummary> { it.nextDueAt }
                .thenBy { it.payment.name.lowercase(Locale.US) },
        )

    fun dueSoon(
        summaries: List<RecurringSummary>,
        days: Long = DUE_SOON_DAYS,
    ): List<RecurringSummary> = summaries
        .filter { it.daysUntil <= days }
        .sortedBy { it.nextDueAt }

    fun overdueCycles(
        payment: RecurringPayment,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Int {
        var index = payment.nextOccurrenceIndex
        var cycles = 0
        while (
            occurrenceAt(payment, index, zone) < startOfDay(today, zone) &&
            cycles < MAX_INDEX
        ) {
            cycles++
            index++
        }
        return cycles
    }

    /** The next index on or after today, used by "skip missed cycles". */
    fun nextFutureIndex(
        payment: RecurringPayment,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Int {
        val anchor = localDate(payment.firstDueAt, zone)
        var index = payment.nextOccurrenceIndex
        while (
            occurrence(anchor, index, payment.intervalUnit, payment.intervalCount) < today &&
            index < MAX_INDEX
        ) {
            index++
        }
        return index
    }

    fun monthlyEquivalentCents(payment: RecurringPayment): Long {
        val count = payment.intervalCount.coerceAtLeast(1).toDouble()
        val perYear = when (payment.intervalUnit) {
            RecurringIntervalUnit.DAY -> 365.25 / count
            RecurringIntervalUnit.WEEK -> 52.0 / count
            RecurringIntervalUnit.MONTH -> 12.0 / count
            RecurringIntervalUnit.YEAR -> 1.0 / count
        }
        return (payment.amountCents.toDouble() * perYear / 12.0).roundToLong()
    }

    fun cadenceLabel(payment: RecurringPayment): String {
        val base = when {
            payment.intervalCount > 1 ->
                "Every ${payment.intervalCount} ${payment.intervalUnit.label.lowercase(Locale.US)}"
            payment.intervalUnit == RecurringIntervalUnit.DAY -> "Daily"
            payment.intervalUnit == RecurringIntervalUnit.WEEK -> "Weekly"
            payment.intervalUnit == RecurringIntervalUnit.MONTH -> "Monthly"
            else -> "Yearly"
        }
        val anchor = localDate(payment.firstDueAt)
        val detail = when (payment.intervalUnit) {
            RecurringIntervalUnit.DAY -> null
            RecurringIntervalUnit.WEEK -> anchor.format(weekdayFormatter)
            RecurringIntervalUnit.MONTH -> ordinal(anchor.dayOfMonth)
            RecurringIntervalUnit.YEAR -> anchor.format(monthDayFormatter)
        }
        return listOfNotNull(base, detail)
            .joinToString(" \u00B7 ")
            .uppercase(Locale.US)
    }

    fun dueLabel(daysUntil: Long): String = when {
        daysUntil < 0 -> "${-daysUntil}D OVERDUE"
        daysUntil == 0L -> "DUE TODAY"
        daysUntil <= DUE_SOON_DAYS -> "DUE IN ${daysUntil}D"
        else -> "IN ${daysUntil}D"
    }

    fun ordinal(day: Int): String {
        val suffix = when {
            day % 100 in 11..13 -> "th"
            day % 10 == 1 -> "st"
            day % 10 == 2 -> "nd"
            day % 10 == 3 -> "rd"
            else -> "th"
        }
        return "$day$suffix"
    }

    fun intervalLimits(unit: RecurringIntervalUnit): IntRange = when (unit) {
        RecurringIntervalUnit.DAY -> 1..365
        RecurringIntervalUnit.WEEK -> 1..52
        RecurringIntervalUnit.MONTH -> 1..120
        RecurringIntervalUnit.YEAR -> 1..50
    }

    private const val MAX_INDEX = 10_000
}
