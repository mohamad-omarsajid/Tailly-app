package com.umar.tailly.data.backup

import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import java.time.LocalDate
import java.time.YearMonth

/** The days a ledger covers, both included. */
data class LedgerPeriod(val from: LocalDate, val to: LocalDate) {

    operator fun contains(day: LocalDate): Boolean = !day.isBefore(from) && !day.isAfter(to)

    companion object {
        /** Today and the six days before it. */
        fun last7Days(today: LocalDate) = LedgerPeriod(today.minusDays(6), today)

        /** Today and the 29 days before it. */
        fun last30Days(today: LocalDate) = LedgerPeriod(today.minusDays(29), today)

        /** The 1st of this month up to today. */
        fun thisMonth(today: LocalDate) = LedgerPeriod(today.withDayOfMonth(1), today)

        /** The whole of the month before this one. */
        fun lastMonth(today: LocalDate): LedgerPeriod {
            val month = YearMonth.from(today).minusMonths(1)
            return LedgerPeriod(month.atDay(1), month.atEndOfMonth())
        }

        /** A custom pair of dates, put in order (picking "to" before "from" still works). */
        fun between(a: LocalDate, b: LocalDate) = if (a.isAfter(b)) LedgerPeriod(b, a) else LedgerPeriod(a, b)
    }
}

/**
 * A ledger: every entry in a period, oldest first, with what came in, what went out,
 * and the balance after each one. Like a bank statement for all your accounts together.
 *
 * The balance is the TOTAL across every account. So a transfer (Bank → Cash) shows the same amount
 * under both "in" and "out" and leaves the balance unchanged: the money only moved.
 *
 * Built as CSV text for Excel or Google Sheets. Plain Kotlin, no Android, so unit tests can check it.
 */
object Ledger {

    const val HEADER = "date,type,title,category,account,person,note,money in,money out,balance"

    /**
     * @param allEntries every entry in the app. The ones before the period are needed too: they decide
     *        the balance the period starts with.
     * @param openingTotalPaisa what all accounts held before the first entry ever (their opening balances added up).
     */
    fun build(
        allEntries: List<Entry>,
        openingTotalPaisa: Long,
        accounts: Map<Long, String>,
        categories: Map<Long, String>,
        people: Map<Long, String>,
        period: LedgerPeriod,
    ): String = buildString {
        val sorted = allEntries.sortedWith(compareBy<Entry> { it.date }.thenBy { it.id })
        var balance = openingTotalPaisa + sorted.filter { it.date.isBefore(period.from) }.sumOf { change(it) }
        var totalIn = 0L
        var totalOut = 0L

        // BOM so Excel reads Urdu and other non-English names correctly
        append('﻿')
        append(HEADER).append("\r\n")
        row(period.from.toString(), "Opening balance", balance = balance)

        sorted.filter { it.date in period }.forEach { e ->
            val moneyIn = moneyIn(e)
            val moneyOut = moneyOut(e)
            balance += moneyIn - moneyOut
            totalIn += moneyIn
            totalOut += moneyOut
            val account = accounts[e.accountId].orEmpty() + (e.toAccountId?.let { " → " + accounts[it].orEmpty() } ?: "")
            listOf(
                e.date.toString(),
                BackupCsv.typeLabel(e.type),
                e.title,
                e.categoryId?.let { categories[it] }.orEmpty(),
                account,
                e.personId?.let { people[it] }.orEmpty(),
                e.note,
                if (moneyIn > 0) BackupCsv.decimal(moneyIn) else "",
                if (moneyOut > 0) BackupCsv.decimal(moneyOut) else "",
                BackupCsv.decimal(balance),
            ).joinTo(this, ",") { BackupCsv.field(it) }
            append("\r\n")
        }

        row(period.to.toString(), "Closing balance", moneyIn = totalIn, moneyOut = totalOut, balance = balance)
    }

    /** How many entries the ledger for [period] lists (for "Exported 42 entries..."). */
    fun count(allEntries: List<Entry>, period: LedgerPeriod): Int = allEntries.count { it.date in period }

    /** "Tailly ledger 2026-11-01 to 2026-11-26.csv" */
    fun fileName(period: LedgerPeriod): String = "Tailly ledger ${period.from} to ${period.to}.csv"

    /** What an entry adds to the total across all accounts. A transfer adds nothing. */
    private fun change(e: Entry): Long = e.type.balanceSign * e.amountPaisa

    private fun moneyIn(e: Entry): Long = if (e.type == EntryType.TRANSFER || e.type.balanceSign > 0) e.amountPaisa else 0L

    private fun moneyOut(e: Entry): Long = if (e.type == EntryType.TRANSFER || e.type.balanceSign < 0) e.amountPaisa else 0L

    /** A summary line: only the date, a label and numbers. */
    private fun StringBuilder.row(date: String, label: String, moneyIn: Long? = null, moneyOut: Long? = null, balance: Long) {
        listOf(
            date, label, "", "", "", "", "",
            moneyIn?.let { BackupCsv.decimal(it) }.orEmpty(),
            moneyOut?.let { BackupCsv.decimal(it) }.orEmpty(),
            BackupCsv.decimal(balance),
        ).joinTo(this, ",") { BackupCsv.field(it) }
        append("\r\n")
    }
}
