package com.umar.tailly.ui.common

import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The date and time patterns Tailly shows, built once. DateTimeFormatter is immutable and thread-safe,
 * so screens, widgets and reminders share these instead of parsing the pattern on every call.
 */
object DateFormats {
    /** "9:30 PM" */
    val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

    /** "9 Nov" */
    val DAY_MON: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

    /** "Mon 9 Nov" */
    val DAY_SHORT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

    /** "Monday 9 Nov" */
    val WEEKDAY_DAY_MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE d MMM", Locale.ENGLISH)

    /** "Monday, 9 November" */
    val WEEKDAY_LONG: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)

    /** "November 2026" */
    val MONTH_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)

    /** "9 November" */
    val DAY_MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)

    /** "November" */
    val MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH)
}
