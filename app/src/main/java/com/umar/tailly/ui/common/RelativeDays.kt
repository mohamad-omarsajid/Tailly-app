package com.umar.tailly.ui.common

import android.content.Context
import com.umar.tailly.R
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** "today", "yesterday", "3 days ago": how Figma writes past days. */
object RelativeDays {
    fun ago(context: Context, day: LocalDate, today: LocalDate): String =
        when (val days = ChronoUnit.DAYS.between(day, today).toInt()) {
            0 -> context.getString(R.string.day_today)
            1 -> context.getString(R.string.day_yesterday)
            else -> context.getString(R.string.days_ago, days)
        }
}
