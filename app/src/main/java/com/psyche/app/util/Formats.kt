package com.psyche.app.util

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Formats {
    private val locale = Locale("en", "PH")
    private val monthYearFormatter = DateTimeFormatter.ofPattern("MMM yyyy", locale)
    private val monthFormatter = DateTimeFormatter.ofPattern("MMMM", locale)
    private val monthShortFormatter = DateTimeFormatter.ofPattern("MMM", locale)
    private val dayFormatter = DateTimeFormatter.ofPattern("d MMM", locale)
    private val dayYearFormatter = DateTimeFormatter.ofPattern("d MMM yy", locale)
    private val fullDayFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", locale)
    private val weekdayDayFormatter = DateTimeFormatter.ofPattern("EEE, d MMM", locale)
    private val timeFormatter = DateTimeFormatter.ofPattern("h:mm a", locale)
    private val clockFormatter = DateTimeFormatter.ofPattern("h:mm", locale)
    private val periodFormatter = DateTimeFormatter.ofPattern("a", locale)
    private val referenceDateFormatter = DateTimeFormatter.ofPattern("yyMMdd", locale)

    fun monthUpper(month: YearMonth): String =
        month.format(monthFormatter).uppercase(locale)

    fun monthYear(month: YearMonth): String =
        month.format(monthYearFormatter).uppercase(locale)

    fun monthShort(month: YearMonth): String =
        month.format(monthShortFormatter).uppercase(locale)

    fun weekdayDate(instant: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(instant).atZone(zone).format(weekdayDayFormatter).uppercase(locale)

    fun weekdayDate(date: LocalDate): String =
        date.format(weekdayDayFormatter).uppercase(locale)

    /** A DTR time range; marks a shift that crosses midnight. */
    fun timeRange(
        startAt: Long,
        endAt: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val start = Instant.ofEpochMilli(startAt).atZone(zone)
        val end = Instant.ofEpochMilli(endAt).atZone(zone)
        val nextDay = if (end.toLocalDate().isAfter(start.toLocalDate())) " (+1D)" else ""
        return "${start.format(timeFormatter)} \u2013 ${end.format(timeFormatter)}$nextDay"
    }

    /** Compact worked duration such as 4H or 4H 30M. */
    fun duration(minutes: Int): String {
        val safe = minutes.coerceAtLeast(0)
        val hours = safe / 60
        val remainder = safe % 60
        return when {
            hours == 0 -> "${remainder}M"
            remainder == 0 -> "${hours}H"
            else -> "${hours}H ${remainder}M"
        }
    }

    /** Decimal hours for summary cells, dropping a trailing .0. */
    fun decimalHours(minutes: Int): String {
        val hours = minutes.coerceAtLeast(0) / 60.0
        val value = String.format(Locale.US, "%.1f", hours)
        return (if (value.endsWith(".0")) value.dropLast(2) else value) + "H"
    }

    fun monthTitle(month: YearMonth): String {
        val name = month.format(monthFormatter)
        return "$name ${month.year}"
    }

    fun shortDate(instant: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        shortDate(Instant.ofEpochMilli(instant).atZone(zone).toLocalDate())

    fun shortDate(date: LocalDate): String =
        date.format(dayFormatter).uppercase(locale)

    /** Compact date with the year, for long schedules. */
    fun shortDateWithYear(
        instant: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String = Instant.ofEpochMilli(instant)
        .atZone(zone)
        .format(dayYearFormatter)
        .uppercase(locale)

    fun shortDateWithYear(date: LocalDate): String =
        date.format(dayYearFormatter).uppercase(locale)

    fun fullDate(instant: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(instant).atZone(zone).format(fullDayFormatter)

    fun fullDate(date: LocalDate): String = date.format(fullDayFormatter)

    fun time(instant: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(instant).atZone(zone).format(timeFormatter)

    /** Clock face only, for the narrow time column. Pair with [timePeriod]. */
    fun clock(instant: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(instant).atZone(zone).format(clockFormatter)

    fun timePeriod(instant: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(instant).atZone(zone).format(periodFormatter)

    fun entryCount(count: Int): String = "$count ${if (count == 1) "ENTRY" else "ENTRIES"}"

    fun dayLabel(
        instant: Long,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val date = Instant.ofEpochMilli(instant).atZone(zone).toLocalDate()
        return when (date) {
            today -> "TODAY"
            today.minusDays(1) -> "YESTERDAY"
            else -> date.format(dayFormatter).uppercase(locale)
        }
    }

    fun snapshotReference(date: LocalDate): String =
        "PSYCHE-NET-${date.format(referenceDateFormatter)}"

    fun monthKey(month: YearMonth): String = month.toString()

    fun parseMonth(value: String): YearMonth? = runCatching { YearMonth.parse(value) }.getOrNull()
}
