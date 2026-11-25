package com.umar.tailly.notify

import com.umar.tailly.data.local.DebtDirection
import com.umar.tailly.data.local.ReminderOption
import com.umar.tailly.data.local.Task
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth

/** What to remind about, worked out from saved data. No Android code: unit-tested in ReminderPlannerTest. */
object ReminderPlanner {

    enum class Kind { TASK, MONEY_TASK, DEBT, BALANCE_CHECK, NIGHT }

    /**
     * One alarm. [key] is stable for the same reminder (so rescheduling replaces it);
     * [refId] is the task or debt id (0 for balance check / night).
     */
    data class Planned(val key: String, val at: LocalDateTime, val kind: Kind, val refId: Long)

    /** A debt that still has money left to pay, as the planner needs it. */
    data class DebtDue(
        val debtId: Long,
        val direction: DebtDirection,
        val reminder: ReminderOption,
        /** Due date of the next installment that still needs money. */
        val nextDue: LocalDate?,
    )

    data class Settings(
        val taskAndDebtReminders: Boolean,
        val moneyTaskDue: Boolean,
        val balanceCheck: Boolean,
        val balanceCheckDay: Int,
        val night: Boolean,
        /** Each daily reminder time, as minutes after midnight. */
        val nightTimes: List<Int>,
    )

    /** Reminders without a set time go off at 9:00 AM; the balance check at 10:00 AM. */
    val DEFAULT_TIME: LocalTime = LocalTime.of(9, 0)
    val BALANCE_TIME: LocalTime = LocalTime.of(10, 0)

    /** Android allows up to 500 alarms per app; keep well under. */
    const val MAX_ALARMS = 100

    fun plan(now: LocalDateTime, tasks: List<Task>, debts: List<DebtDue>, s: Settings): List<Planned> {
        val out = LinkedHashMap<String, Planned>()
        fun add(p: Planned) { if (p.at.isAfter(now) && p.key !in out) out[p.key] = p }

        for (task in tasks) {
            val due = task.dueDate ?: continue
            if (task.completedAt != null) continue
            val time = task.dueTimeMinutes?.let { LocalTime.of(it / 60, it % 60) } ?: DEFAULT_TIME
            val isMoney = task.amountPaisa != null

            if (isMoney && s.moneyTaskDue) {
                add(Planned("money:${task.id}:due", due.atTime(time), Kind.MONEY_TASK, task.id))
            }
            if (s.taskAndDebtReminders) {
                val at = when (task.reminder) {
                    ReminderOption.NONE, ReminderOption.MONTHLY -> null
                    ReminderOption.AT_TIME, ReminderOption.ON_DUE_DATE -> due.atTime(time)
                    ReminderOption.DAY_BEFORE -> due.minusDays(1).atTime(time)
                    ReminderOption.WEEK_BEFORE -> due.minusWeeks(1).atTime(time)
                }
                if (at != null) {
                    // A money task's due-day alarm already covers "on the due date"
                    val key = if (isMoney && at == due.atTime(time)) "money:${task.id}:due" else "task:${task.id}:${task.reminder}"
                    add(Planned(key, at, if (isMoney) Kind.MONEY_TASK else Kind.TASK, task.id))
                }
            }
        }

        if (s.taskAndDebtReminders) {
            for (debt in debts) {
                val due = debt.nextDue ?: continue
                val at: LocalDateTime? = when (debt.reminder) {
                    ReminderOption.NONE -> null
                    ReminderOption.AT_TIME, ReminderOption.ON_DUE_DATE -> due.atTime(DEFAULT_TIME)
                    ReminderOption.DAY_BEFORE -> due.minusDays(1).atTime(DEFAULT_TIME)
                    ReminderOption.WEEK_BEFORE -> due.minusWeeks(1).atTime(DEFAULT_TIME)
                    ReminderOption.MONTHLY -> nextMonthly(now, due)
                }
                if (at != null) add(Planned("debt:${debt.debtId}:${debt.reminder}", at, Kind.DEBT, debt.debtId))
                // Still unpaid the day after: one "installment is 1 day late" nudge (Figma 301:20257)
                if (debt.reminder != ReminderOption.NONE) {
                    add(Planned("debt:${debt.debtId}:late", due.plusDays(1).atTime(DEFAULT_TIME), Kind.DEBT, debt.debtId))
                }
            }
        }

        // balanceCheckDay is a packed schedule (BalanceSchedule: 1..7 weekly, 11..17 monthly, 21..27 both), not a date
        val schedule = com.umar.tailly.ui.balance.BalanceSchedule.decode(s.balanceCheckDay)
        if (s.balanceCheck) {
            val today = now.toLocalDate()
            // Today counts when it's a check day and 10:00 hasn't passed yet
            val day = schedule.nextAfter(today.minusDays(1))
                ?.let { if (it == today && today.atTime(BALANCE_TIME).isAfter(now)) it else schedule.nextAfter(today) }
            if (day != null) add(Planned("balance", day.atTime(BALANCE_TIME), Kind.BALANCE_CHECK, 0))
        }

        if (s.night) {
            // One alarm per time. The time is part of the key, so each has its own alarm
            // and changing one time doesn't disturb the others.
            for (time in s.nightTimes) {
                val minutes = time.coerceIn(0, 24 * 60 - 1)
                var at = now.toLocalDate().atTime(minutes / 60, minutes % 60)
                if (!at.isAfter(now)) at = at.plusDays(1)
                add(Planned("night:$minutes", at, Kind.NIGHT, 0))
            }
        }

        return out.values.sortedBy { it.at }.take(MAX_ALARMS)
    }

    /**
     * "Monthly" debt reminder: every month on the due date's day, until the due date itself.
     * Returns the next one after [now], or null when the due date has passed.
     */
    fun nextMonthly(now: LocalDateTime, due: LocalDate): LocalDateTime? {
        var month = YearMonth.from(now)
        repeat(3) {
            val day = minOf(due.dayOfMonth, month.lengthOfMonth())
            val at = month.atDay(day).atTime(DEFAULT_TIME)
            if (at.isAfter(now)) return if (at.toLocalDate().isAfter(due)) null else at
            month = month.plusMonths(1)
        }
        return null
    }
}
