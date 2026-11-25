package com.umar.tailly.data

import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.Task
import com.umar.tailly.data.tasks.TaskRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** Ticking a repeating task moves it on instead of finishing it. */
class TaskRulesTest {

    private fun task(due: LocalDate?, repeat: Frequency?) = Task(listId = 1, title = "t", dueDate = due, repeat = repeat)

    @Test
    fun `monthly moves to the same day next month`() =
        assertEquals(LocalDate.of(2026, 12, 9), TaskRules.nextDue(task(LocalDate.of(2026, 11, 9), Frequency.MONTHLY)))

    @Test
    fun `monthly on the 31st lands on the last day of a shorter month`() =
        assertEquals(LocalDate.of(2026, 11, 30), TaskRules.nextDue(task(LocalDate.of(2026, 10, 31), Frequency.MONTHLY)))

    @Test
    fun `weekly moves seven days`() =
        assertEquals(LocalDate.of(2026, 11, 16), TaskRules.nextDue(task(LocalDate.of(2026, 11, 9), Frequency.WEEKLY)))

    @Test
    fun `a task that doesn't repeat just finishes`() = assertNull(TaskRules.nextDue(task(LocalDate.of(2026, 11, 9), null)))

    @Test
    fun `a repeating task with no date counts from today instead of finishing`() =
        assertEquals(LocalDate.of(2026, 12, 20), TaskRules.nextDue(task(null, Frequency.MONTHLY), today = LocalDate.of(2026, 11, 20)))

    @Test
    fun `a one-off task with no date just finishes`() = assertNull(TaskRules.nextDue(task(null, null)))

    @Test
    fun `monthly keeps its real day after a short month`() {
        // Due on the 31st: 31 Oct → 30 Nov → 31 Dec, not stuck on the 30th
        val nov30 = task(LocalDate.of(2026, 11, 30), Frequency.MONTHLY).copy(repeatDay = 31)
        assertEquals(LocalDate.of(2026, 12, 31), TaskRules.nextDue(nov30))
        val feb28 = task(LocalDate.of(2027, 2, 28), Frequency.MONTHLY).copy(repeatDay = 31)
        assertEquals(LocalDate.of(2027, 3, 31), TaskRules.nextDue(feb28))
    }

    @Test
    fun `daily and yearly`() {
        assertEquals(LocalDate.of(2026, 11, 10), TaskRules.nextDue(task(LocalDate.of(2026, 11, 9), Frequency.DAILY)))
        assertEquals(LocalDate.of(2027, 11, 9), TaskRules.nextDue(task(LocalDate.of(2026, 11, 9), Frequency.YEARLY)))
    }

    @Test
    fun `a monthly task remembers the day it was set for`() {
        assertEquals(31, TaskRules.withRepeatDay(task(LocalDate.of(2026, 10, 31), Frequency.MONTHLY)).repeatDay)
        assertEquals(null, TaskRules.withRepeatDay(task(LocalDate.of(2026, 10, 31), Frequency.WEEKLY)).repeatDay)
    }
}
