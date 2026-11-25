package com.umar.tailly.ui.common

import android.content.Context
import com.umar.tailly.R
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAccessor
import java.util.Locale

/** How every screen writes days and times (as in Figma). Always English, whatever the phone's language. */
object DateText {

    private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val dayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    private val weekdayDayMonth = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
    private val clock = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

    /** "30 Nov". */
    fun short(date: TemporalAccessor): String = dayMonth.format(date)

    /** "30 Nov 2025". */
    fun long(date: LocalDate): String = date.format(dayMonthYear)

    /** "30 Nov" this year, "30 Nov 2025" otherwise. */
    fun shortOrLong(date: LocalDate, today: LocalDate = LocalDate.now()): String =
        if (date.year == today.year) short(date) else long(date)

    /** "Fri 13 Nov". */
    fun weekday(date: LocalDate): String = date.format(weekdayDayMonth)

    /** 21:30 (minutes after midnight) → "9:30 PM". */
    fun time(minutes: Int): String = time(LocalTime.of((minutes / 60) % 24, minutes % 60))

    /** "9:30 PM". */
    fun time(time: TemporalAccessor): String = clock.format(time)

    /**
     * "Today", "Yesterday" (unless [withYesterday] is false), "Tomorrow", else [otherwise] ("30 Nov" by default).
     */
    fun dayLabel(
        ctx: Context,
        date: LocalDate,
        today: LocalDate = LocalDate.now(),
        withYesterday: Boolean = true,
        otherwise: (LocalDate) -> String = ::short,
    ): String = when {
        date == today -> ctx.getString(R.string.day_today).replaceFirstChar { it.uppercase() }
        withYesterday && date == today.minusDays(1) -> ctx.getString(R.string.day_yesterday).replaceFirstChar { it.uppercase() }
        date == today.plusDays(1) -> ctx.getString(R.string.day_tomorrow)
        else -> otherwise(date)
    }

    /**
     * "today", "yesterday", "3 days ago". With [weeks] (the Cards area): days to come read "today", and after
     * six days "last week", "3 weeks ago", then "on 2 Oct".
     */
    fun daysAgo(ctx: Context, day: LocalDate, today: LocalDate, weeks: Boolean = false): String {
        val days = ChronoUnit.DAYS.between(day, today).toInt()
        return when {
            days == 0 || (weeks && days < 0) -> ctx.getString(R.string.day_today)
            days == 1 -> ctx.getString(R.string.day_yesterday)
            !weeks || days <= 6 -> ctx.getString(R.string.days_ago, days)
            days <= 13 -> ctx.getString(R.string.cards_last_week)
            days <= 30 -> ctx.getString(R.string.cards_weeks_ago, days / 7)
            else -> ctx.getString(R.string.cards_on_date, short(day))
        }
    }
}
