package com.umar.tailly.notify

import com.umar.tailly.data.local.DebtDirection
import com.umar.tailly.data.local.ReminderOption
import com.umar.tailly.data.local.Task
import com.umar.tailly.notify.ReminderPlanner.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** Which reminders go off when (Settings · Notifications switches respected). */
class ReminderPlannerTest {

    private val now = LocalDateTime.of(2026, 11, 9, 12, 0)
    private val today = now.toLocalDate()
    private val allOn = ReminderPlanner.Settings(true, true, true, 1, true, listOf(21 * 60 + 30))
    private val allOff = ReminderPlanner.Settings(false, false, false, 0, false, emptyList())

    private fun task(id: Long, due: LocalDate?, minutes: Int? = null, reminder: ReminderOption = ReminderOption.NONE, amount: Long? = null, done: Boolean = false) =
        Task(id = id, listId = 1, title = "t$id", dueDate = due, dueTimeMinutes = minutes, reminder = reminder, amountPaisa = amount, completedAt = if (done) 1L else null)

    @Test
    fun `night reminder and balance check day`() {
        val plan = ReminderPlanner.plan(now, emptyList(), emptyList(), allOn)
        val night = plan.single { it.kind == Kind.NIGHT }
        assertEquals(today.atTime(21, 30), night.at)
        val balance = plan.single { it.kind == Kind.BALANCE_CHECK }
        // Schedule 1 = weekly on Monday. 9 Nov 2026 is a Monday and 10:00 has passed, so next Monday
        assertEquals(LocalDate.of(2026, 11, 16).atTime(10, 0), balance.at)
    }

    @Test
    fun `balance check on its day before 10 am is today`() {
        val morning = today.atTime(8, 0)
        assertEquals(today.atTime(10, 0), ReminderPlanner.plan(morning, emptyList(), emptyList(), allOn).single { it.kind == Kind.BALANCE_CHECK }.at)
    }

    @Test
    fun `monthly balance check is the first such weekday of next month`() {
        val monthlySunday = allOn.copy(balanceCheckDay = 17) // 11..17 = monthly; 17 = first Sunday
        assertEquals(LocalDate.of(2026, 12, 6).atTime(10, 0), ReminderPlanner.plan(now, emptyList(), emptyList(), monthlySunday).single { it.kind == Kind.BALANCE_CHECK }.at)
    }

    @Test
    fun `night reminder already passed moves to tomorrow`() {
        val late = today.atTime(22, 0)
        assertEquals(today.plusDays(1).atTime(21, 30), ReminderPlanner.plan(late, emptyList(), emptyList(), allOn).single { it.kind == Kind.NIGHT }.at)
    }

    @Test
    fun `task reminders follow their option`() {
        val tasks = listOf(
            task(1, today.plusDays(2), 17 * 60, ReminderOption.DAY_BEFORE),
            task(2, today.plusDays(1), null, ReminderOption.ON_DUE_DATE),
            task(3, today, 15 * 60, ReminderOption.AT_TIME),
            task(4, today.plusDays(1), null, ReminderOption.NONE),
            task(5, today.plusDays(1), null, ReminderOption.ON_DUE_DATE, done = true),
            task(6, today, 9 * 60, ReminderOption.AT_TIME), // already passed
        )
        val plan = ReminderPlanner.plan(now, tasks, emptyList(), allOn).filter { it.kind == Kind.TASK }
        assertEquals(listOf(3L, 2L, 1L), plan.map { it.refId })
        assertEquals(today.plusDays(1).atTime(17, 0), plan.single { it.refId == 1L }.at)
        assertEquals(today.plusDays(1).atTime(9, 0), plan.single { it.refId == 2L }.at)
    }

    @Test
    fun `money tasks remind on their due day once`() {
        val plan = ReminderPlanner.plan(now, listOf(task(7, today.plusDays(3), null, ReminderOption.ON_DUE_DATE, amount = 320000)), emptyList(), allOn)
        val money = plan.filter { it.refId == 7L }
        assertEquals(1, money.size)
        assertEquals(Kind.MONEY_TASK, money.single().kind)
        assertEquals(today.plusDays(3).atTime(9, 0), money.single().at)
    }

    @Test
    fun `switches off means nothing`() {
        val tasks = listOf(task(1, today.plusDays(2), null, ReminderOption.DAY_BEFORE, amount = 100))
        val debts = listOf(ReminderPlanner.DebtDue(1, DebtDirection.LENT, ReminderOption.ON_DUE_DATE, today.plusDays(5)))
        assertTrue(ReminderPlanner.plan(now, tasks, debts, allOff).isEmpty())
    }

    @Test
    fun `debt reminders`() {
        val debts = listOf(
            ReminderPlanner.DebtDue(1, DebtDirection.LENT, ReminderOption.WEEK_BEFORE, today.plusDays(10)),
            ReminderPlanner.DebtDue(2, DebtDirection.BORROWED, ReminderOption.MONTHLY, LocalDate.of(2027, 2, 20)),
        )
        val plan = ReminderPlanner.plan(now, emptyList(), debts, allOn).filter { it.kind == Kind.DEBT }
        assertEquals(today.plusDays(3).atTime(9, 0), plan.first { it.refId == 1L }.at)
        // ...and a "1 day late" nudge the day after the due date
        assertEquals(today.plusDays(11).atTime(9, 0), plan.single { it.key == "debt:1:late" }.at)
        assertEquals(LocalDate.of(2026, 11, 20).atTime(9, 0), plan.first { it.refId == 2L }.at)
    }

    @Test
    fun `monthly stops after the due date`() {
        assertNull(ReminderPlanner.nextMonthly(now, today.minusDays(1)))
    }

    @Test
    fun `several daily reminder times each get their own alarm`() {
        // 1:00 PM and 9:30 PM, asked at noon: both are still to come today
        val two = allOn.copy(nightTimes = listOf(13 * 60, 21 * 60 + 30))
        val nights = ReminderPlanner.plan(now, emptyList(), emptyList(), two).filter { it.kind == Kind.NIGHT }
        assertEquals(listOf(today.atTime(13, 0), today.atTime(21, 30)), nights.map { it.at })
        assertEquals(2, nights.map { it.key }.distinct().size)
    }

    @Test
    fun `a time that has passed today moves to tomorrow while a later one stays today`() {
        val afternoon = today.atTime(15, 0)
        val two = allOn.copy(nightTimes = listOf(13 * 60, 21 * 60 + 30))
        val nights = ReminderPlanner.plan(afternoon, emptyList(), emptyList(), two).filter { it.kind == Kind.NIGHT }
        assertEquals(listOf(today.atTime(21, 30), today.plusDays(1).atTime(13, 0)), nights.map { it.at })
    }

    @Test
    fun `no times means no daily reminder even with the switch on`() {
        val none = allOn.copy(nightTimes = emptyList())
        assertTrue(ReminderPlanner.plan(now, emptyList(), emptyList(), none).none { it.kind == Kind.NIGHT })
    }
}
