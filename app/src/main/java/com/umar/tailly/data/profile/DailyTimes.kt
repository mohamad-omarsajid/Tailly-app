package com.umar.tailly.data.profile

/**
 * The times of the daily "anything to log?" reminders.
 *
 * A time is "minutes after midnight": 9:30 PM = 21 * 60 + 30 = 1290. One number per time keeps them
 * easy to sort, compare and save. They are saved together as text, "780,1290" (1:00 PM and 9:30 PM).
 *
 * Plain Kotlin with no Android in it, so unit tests can check every rule.
 */
object DailyTimes {

    /** 9:30 PM: the one reminder a new install starts with. */
    const val DEFAULT = 21 * 60 + 30

    /** More than this many a day stops being a reminder and starts being noise. */
    const val MAX = 6

    private const val LAST_MINUTE = 24 * 60 - 1

    /** Tidy list: only real times of day, no duplicates, earliest first, at most [MAX]. */
    fun clean(times: List<Int>): List<Int> =
        times.filter { it in 0..LAST_MINUTE }.distinct().sorted().take(MAX)

    /** "780,1290" for saving. */
    fun encode(times: List<Int>): String = clean(times).joinToString(",")

    /** Back from saved text. null when nothing was ever saved (the caller then uses its default). */
    fun decode(saved: String?): List<Int>? {
        if (saved == null) return null
        return clean(saved.split(",").mapNotNull { it.trim().toIntOrNull() })
    }

    /**
     * A new time to offer when the user taps "Add a time": two hours before the earliest one,
     * or two hours after the latest when that would fall before 6 AM. Never one that is already taken.
     */
    fun suggestNext(times: List<Int>): Int {
        val taken = clean(times)
        if (taken.isEmpty()) return DEFAULT
        val earlier = taken.first() - 120
        val later = taken.last() + 120
        val pick = if (earlier >= 6 * 60) earlier else later.coerceAtMost(LAST_MINUTE)
        return if (pick in taken) (pick + 30).coerceAtMost(LAST_MINUTE) else pick
    }
}
