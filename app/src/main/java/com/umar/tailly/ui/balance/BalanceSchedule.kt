package com.umar.tailly.ui.balance

import android.content.Context
import com.umar.tailly.R
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** "How often" on Settings · Balance check (Figma 206:6828). */
enum class CheckFrequency { WEEKLY, MONTHLY, WEEKLY_AND_MONTHLY, OFF }

/**
 * The balance check schedule: how often, and on which weekday.
 *
 * ProfileStore only has one Int for this (`balanceCheckDay`), so it is packed into it:
 *   0        = off
 *   1..7     = weekly on that ISO weekday (1 = Monday ... 7 = Sunday)
 *   11..17   = monthly, on the first such weekday of the month
 *   21..27   = weekly and monthly
 * Any other old value (a day of the month 8..28) reads as weekly on Sunday.
 */
data class BalanceSchedule(val frequency: CheckFrequency, val day: DayOfWeek) {

    fun encode(): Int = when (frequency) {
        CheckFrequency.OFF -> 0
        CheckFrequency.WEEKLY -> day.value
        CheckFrequency.MONTHLY -> 10 + day.value
        CheckFrequency.WEEKLY_AND_MONTHLY -> 20 + day.value
    }

    /** The next check day strictly after [today], or null when the schedule is off. */
    fun nextAfter(today: LocalDate): LocalDate? {
        val weekly = today.with(TemporalAdjusters.next(day))
        val monthly = today.with(TemporalAdjusters.firstInMonth(day)).let {
            if (it.isAfter(today)) it else today.plusMonths(1).with(TemporalAdjusters.firstInMonth(day))
        }
        return when (frequency) {
            CheckFrequency.OFF -> null
            CheckFrequency.WEEKLY -> weekly
            CheckFrequency.MONTHLY -> monthly
            CheckFrequency.WEEKLY_AND_MONTHLY -> minOf(weekly, monthly)
        }
    }

    companion object {
        val DEFAULT_DAY: DayOfWeek = DayOfWeek.SUNDAY

        fun decode(value: Int): BalanceSchedule = when (value) {
            0 -> BalanceSchedule(CheckFrequency.OFF, DEFAULT_DAY)
            in 1..7 -> BalanceSchedule(CheckFrequency.WEEKLY, DayOfWeek.of(value))
            in 11..17 -> BalanceSchedule(CheckFrequency.MONTHLY, DayOfWeek.of(value - 10))
            in 21..27 -> BalanceSchedule(CheckFrequency.WEEKLY_AND_MONTHLY, DayOfWeek.of(value - 20))
            else -> BalanceSchedule(CheckFrequency.WEEKLY, DEFAULT_DAY)
        }
    }
}

/** Small numbers as words: 2 → "two" (capitalised when [capital]), 11 → "11". */
internal fun numberWord(ctx: Context, n: Int, capital: Boolean = false): String {
    val words = ctx.resources.getStringArray(R.array.balance_number_words)
    val w = if (n in words.indices) words[n] else n.toString()
    return if (capital) w.replaceFirstChar { it.uppercaseChar() } else w
}
