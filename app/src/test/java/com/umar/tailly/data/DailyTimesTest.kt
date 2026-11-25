package com.umar.tailly.data

import com.umar.tailly.data.profile.DailyTimes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The list of daily reminder times: how it is tidied, saved and read back. */
class DailyTimesTest {

    private val onePm = 13 * 60
    private val halfNine = 21 * 60 + 30

    @Test
    fun timesAreSortedAndDuplicatesDropped() {
        assertEquals(listOf(onePm, halfNine), DailyTimes.clean(listOf(halfNine, onePm, halfNine)))
    }

    @Test
    fun timesThatAreNotATimeOfDayAreDropped() {
        assertEquals(listOf(0, 1439), DailyTimes.clean(listOf(-5, 0, 1439, 1440, 9999)))
    }

    @Test
    fun noMoreThanTheMaximumAreKept() {
        val many = (1..20).map { it * 60 }
        assertEquals(DailyTimes.MAX, DailyTimes.clean(many).size)
    }

    @Test
    fun savingAndReadingBackGivesTheSameTimes() {
        val times = listOf(onePm, halfNine)
        assertEquals("780,1290", DailyTimes.encode(times))
        assertEquals(times, DailyTimes.decode(DailyTimes.encode(times)))
    }

    @Test
    fun nothingSavedIsDifferentFromAnEmptyList() {
        // null = never saved (use the default). Empty = the user removed every time.
        assertNull(DailyTimes.decode(null))
        assertEquals(emptyList<Int>(), DailyTimes.decode(""))
    }

    @Test
    fun damagedSavedTextNeverCrashes() {
        assertEquals(listOf(onePm), DailyTimes.decode("abc, 780 ,,x"))
    }

    @Test
    fun theSuggestedNewTimeIsFreeAndSensible() {
        // One reminder at 9:30 PM: suggest two hours earlier
        assertEquals(19 * 60 + 30, DailyTimes.suggestNext(listOf(halfNine)))
        // The earliest is 7:00 AM: going earlier would be before 6 AM, so suggest after the latest
        assertEquals(15 * 60, DailyTimes.suggestNext(listOf(7 * 60, onePm)))
        // Whatever it suggests is never already taken
        val taken = listOf(halfNine, 19 * 60 + 30)
        assertTrue(DailyTimes.suggestNext(taken) !in taken)
        assertEquals(DailyTimes.DEFAULT, DailyTimes.suggestNext(emptyList()))
    }
}
