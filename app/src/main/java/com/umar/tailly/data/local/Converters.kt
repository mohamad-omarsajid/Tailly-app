package com.umar.tailly.data.local

import androidx.room.TypeConverter
import java.time.LocalDate

/**
 * SQLite only understands numbers, text and bytes. It has no "date" type.
 * A TypeConverter teaches Room how to turn our LocalDate into a number and back.
 *
 * epochDay = days since 1 Jan 1970. 7 Nov 2026 = 20,764. Easy to sort and compare.
 */
class Converters {

    @TypeConverter
    fun dateToNumber(date: LocalDate?): Long? = date?.toEpochDay()

    @TypeConverter
    fun numberToDate(days: Long?): LocalDate? = days?.let { LocalDate.ofEpochDay(it) }
}
