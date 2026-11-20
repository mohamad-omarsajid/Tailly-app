package com.umar.tailly.ui.home

import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.DebtDirection
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.Task
import com.umar.tailly.data.money.AccountBalance
import com.umar.tailly.data.people.DebtSummary
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.ceil

/** Everything Home shows, worked out from saved data. No Android code, so it's easy to test. */
data class HomeSummary(
    val totalBalancePaisa: Long,
    val accounts: List<AccountBalance>,
    /** Oldest balance check across accounts. null = some account was never checked. */
    val oldestCheck: LocalDate?,
    val overdue: List<Task>,
    val dueToday: List<Task>,
    val tomorrowCount: Int,
    val showBalanceCheck: Boolean,
    val spending: SpendingRoom?,
    val mustPays: MustPays,
    val people: PeopleTotals,
    val recent: List<Entry>,
    /** This month's spending and income (the "This month" card when no limit is set). */
    val monthOutPaisa: Long = 0,
    val monthInPaisa: Long = 0,
    /** Spending per day of this month. null = a day still to come. */
    val monthDays: List<Long?> = emptyList(),
    /** Nothing logged yet, ever (Figma "Home · Day one"). */
    val isDayOne: Boolean = false,
)

/**
 * Spending room = monthly limit − spent this month − must-pays still to pay.
 * "Left this week" splits what's left over the weeks remaining in the month.
 */
data class SpendingRoom(
    val leftThisMonthPaisa: Long,
    val leftThisWeekPaisa: Long,
    val unpaidMustPaysPaisa: Long,
    /** Spending per day of this month. null = a day that hasn't happened yet. */
    val days: List<Long?>,
    val limitPaisa: Long = 0,
    /** False when Settings says not to hold back must-pays, or no must-pay is due this month. */
    val mustPaysCounted: Boolean = true,
) {
    /** What the footnote says (Figma: Spending room normal / close to the limit / over / all must-pays paid). */
    val state: State get() = when {
        leftThisMonthPaisa < 0 -> State.OVER
        limitPaisa > 0 && leftThisMonthPaisa * 10 <= limitPaisa -> State.CLOSE
        !mustPaysCounted -> State.PLAIN
        unpaidMustPaysPaisa == 0L -> State.ALL_PAID
        else -> State.NORMAL
    }

    /** PLAIN: must-pays aren't part of it (not held back, or none this month), so the footnote doesn't mention them. */
    enum class State { NORMAL, CLOSE, OVER, ALL_PAID, PLAIN }
}

data class MustPays(
    val paidPaisa: Long,
    val paidCount: Int,
    val total: Int,
    /** Must-pays not paid yet this month, biggest first (as Figma lists them). */
    val left: List<Task>,
)

data class PeopleTotals(
    val owedToMePaisa: Long,
    val iOwePaisa: Long,
    val peopleCount: Int,
    val overdueCount: Int,
)

object HomeMath {

    /** How many days without a balance check before Home asks for one. */
    const val CHECK_EVERY_DAYS = 3L

    fun summarize(
        today: LocalDate,
        balances: List<AccountBalance>,
        entries: List<Entry>,
        tasks: List<Task>,
        debts: List<DebtSummary>,
        spendingLimitPaisa: Long?,
        balanceCheckSnoozedUntil: LocalDate?,
        zone: ZoneId = ZoneId.systemDefault(),
        holdBackMustPays: Boolean = true,
        /** Balance check schedule code (ui/balance/BalanceSchedule). null = the old "every 3 days" rule. */
        balanceCheckSchedule: Int? = null,
    ): HomeSummary {
        val month = YearMonth.from(today)
        val open = tasks.filter { it.completedAt == null && it.parentId == null && it.dueDate != null }

        val oldestCheck = oldestCheck(balances.map { it.account })
        val needsCheck = balances.isNotEmpty() && if (balanceCheckSchedule == null) {
            oldestCheck == null || ChronoUnit.DAYS.between(oldestCheck, today) >= CHECK_EVERY_DAYS
        } else {
            // Due from the latest scheduled check day until every account is checked on or after it
            val due = lastCheckDay(com.umar.tailly.ui.balance.BalanceSchedule.decode(balanceCheckSchedule), today)
            due != null && (oldestCheck == null || oldestCheck < due)
        }
        val snoozed = balanceCheckSnoozedUntil != null && !today.isAfter(balanceCheckSnoozedUntil)

        val mustPays = mustPays(tasks, month, zone)
        val thisMonth = entries.filter { YearMonth.from(it.date) == month }

        return HomeSummary(
            totalBalancePaisa = balances.sumOf { it.balancePaisa },
            accounts = balances,
            oldestCheck = oldestCheck,
            overdue = open.filter { it.dueDate!! < today }.sortedWith(compareBy({ it.dueDate }, { it.dueTimeMinutes ?: -1 })),
            dueToday = open.filter { it.dueDate == today }.sortedWith(compareBy({ it.dueTimeMinutes ?: -1 }, { it.sortOrder })),
            tomorrowCount = open.count { it.dueDate == today.plusDays(1) },
            // Day one (nothing logged yet): opening balances were just typed, nothing to check (Figma)
            showBalanceCheck = needsCheck && !snoozed && entries.isNotEmpty(),
            spending = spendingLimitPaisa?.let { spendingRoom(it, today, entries, mustPays, holdBackMustPays) },
            mustPays = mustPays,
            people = peopleTotals(debts),
            recent = entries.sortedWith(compareByDescending<Entry> { it.date }.thenByDescending { it.id }).take(5),
            monthOutPaisa = thisMonth.filter { it.type == EntryType.EXPENSE }.sumOf { it.amountPaisa },
            monthInPaisa = thisMonth.filter { it.type == EntryType.INCOME }.sumOf { it.amountPaisa },
            monthDays = dailySpending(today, entries),
            isDayOne = entries.isEmpty(),
        )
    }

    fun oldestCheck(accounts: List<Account>): LocalDate? =
        if (accounts.any { it.lastCheckedOn == null }) null else accounts.mapNotNull { it.lastCheckedOn }.minOrNull()

    /** A must-pay is a monthly money task: a bill or allowance you pay every month. */
    fun isMustPay(task: Task): Boolean =
        task.parentId == null && task.amountPaisa != null && !task.moneyIn && task.repeat == Frequency.MONTHLY

    /**
     * Paid this month = ticked this month (a repeating task records [Task.lastDoneAt] and moves to its
     * next date). A bill first due after this month and not ticked this month isn't this month's at all:
     * it's left out, so a new "Rent, from 1 Dec" doesn't show as already paid in November.
     */
    fun mustPays(tasks: List<Task>, month: YearMonth, zone: ZoneId): MustPays {
        fun inMonth(millis: Long?) = millis?.let { YearMonth.from(Instant.ofEpochMilli(it).atZone(zone).toLocalDate()) == month } ?: false
        val all = tasks.filter(::isMustPay).filter { task ->
            val doneThisMonth = inMonth(task.completedAt) || inMonth(task.lastDoneAt)
            val dueLater = task.dueDate?.let { it > month.atEndOfMonth() } ?: false
            doneThisMonth || !dueLater
        }
        val (paid, left) = all.partition { task -> inMonth(task.completedAt) || inMonth(task.lastDoneAt) }
        return MustPays(
            paidPaisa = paid.sumOf { it.amountPaisa ?: 0 },
            paidCount = paid.size,
            total = all.size,
            left = left.sortedByDescending { it.amountPaisa ?: 0 },
        )
    }

    fun spendingRoom(limitPaisa: Long, today: LocalDate, entries: List<Entry>, mustPays: MustPays, holdBackMustPays: Boolean = true): SpendingRoom {
        val month = YearMonth.from(today)
        val expenses = entries.filter { it.type == EntryType.EXPENSE && YearMonth.from(it.date) == month }
        val spent = expenses.sumOf { it.amountPaisa }
        val unpaid = mustPays.left.sumOf { it.amountPaisa ?: 0 }
        val leftMonth = limitPaisa - spent - (if (holdBackMustPays) unpaid else 0)
        // This week's fair share: the days left this week (today to Sunday, or month end) out of the
        // days left this month, today included. 20 Nov (Fri): 3 of 11 days.
        val lastDay = month.atEndOfMonth()
        val daysLeft = (lastDay.dayOfMonth - today.dayOfMonth + 1).toLong()
        val weekEnd = minOf(today.with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.SUNDAY)), lastDay)
        val daysThisWeek = (weekEnd.dayOfMonth - today.dayOfMonth + 1).toLong()
        val byDay = expenses.groupBy { it.date.dayOfMonth }.mapValues { (_, list) -> list.sumOf { it.amountPaisa } }
        return SpendingRoom(
            leftThisMonthPaisa = leftMonth,
            // Whole rupees (rounded down): a share like 1,595.45 would show paisa nobody needs
            leftThisWeekPaisa = (leftMonth * daysThisWeek / daysLeft / 100 * 100).coerceAtLeast(0),
            unpaidMustPaysPaisa = unpaid,
            days = (1..month.lengthOfMonth()).map { day -> if (day <= today.dayOfMonth) byDay[day] ?: 0L else null },
            limitPaisa = limitPaisa,
            mustPaysCounted = holdBackMustPays && mustPays.total > 0,
        )
    }

    /** The most recent scheduled check day on or before [today], or null when checks are off. */
    fun lastCheckDay(schedule: com.umar.tailly.ui.balance.BalanceSchedule, today: LocalDate): LocalDate? {
        val day = schedule.day
        val weekly = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(day))
        val firstThisMonth = today.with(java.time.temporal.TemporalAdjusters.firstInMonth(day))
        val monthly = if (!firstThisMonth.isAfter(today)) firstThisMonth
            else today.minusMonths(1).with(java.time.temporal.TemporalAdjusters.firstInMonth(day))
        return when (schedule.frequency) {
            com.umar.tailly.ui.balance.CheckFrequency.OFF -> null
            com.umar.tailly.ui.balance.CheckFrequency.WEEKLY -> weekly
            com.umar.tailly.ui.balance.CheckFrequency.MONTHLY -> monthly
            com.umar.tailly.ui.balance.CheckFrequency.WEEKLY_AND_MONTHLY -> maxOf(weekly, monthly)
        }
    }

    /** Spending per day of this month; days still to come are null. */
    fun dailySpending(today: LocalDate, entries: List<Entry>): List<Long?> {
        val month = YearMonth.from(today)
        val byDay = entries.filter { it.type == EntryType.EXPENSE && YearMonth.from(it.date) == month }
            .groupBy { it.date.dayOfMonth }.mapValues { (_, list) -> list.sumOf { it.amountPaisa } }
        return (1..month.lengthOfMonth()).map { day -> if (day <= today.dayOfMonth) byDay[day] ?: 0L else null }
    }

    /** 9 November → 21 days left → 3 weeks. Never less than 1, so the last days still get a week. */
    fun weeksLeftInMonth(today: LocalDate): Int {
        val daysLeft = YearMonth.from(today).lengthOfMonth() - today.dayOfMonth
        return ceil(daysLeft / 7.0).toInt().coerceAtLeast(1)
    }

    fun peopleTotals(debts: List<DebtSummary>): PeopleTotals {
        val open = debts.filter { !it.isSettled }
        return PeopleTotals(
            owedToMePaisa = open.filter { it.details.debt.direction == DebtDirection.LENT }.sumOf { it.outstandingPaisa },
            iOwePaisa = open.filter { it.details.debt.direction == DebtDirection.BORROWED }.sumOf { it.outstandingPaisa },
            peopleCount = open.map { it.details.debt.personId }.distinct().size,
            overdueCount = open.filter { it.isOverdue }.map { it.details.debt.personId }.distinct().size,
        )
    }
}
