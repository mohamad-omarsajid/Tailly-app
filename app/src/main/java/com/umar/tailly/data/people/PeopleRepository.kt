package com.umar.tailly.data.people

import androidx.room.withTransaction
import com.umar.tailly.data.local.AppDatabase
import com.umar.tailly.data.local.Debt
import com.umar.tailly.data.local.DebtDirection
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.Installment
import com.umar.tailly.data.local.Person
import com.umar.tailly.data.local.ReminderOption
import com.umar.tailly.data.money.EntryRules
import com.umar.tailly.data.money.InvalidEntryException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/** Thrown when a repayment is more than what's still owed. */
class OverpaymentException(val outstandingPaisa: Long) :
    IllegalArgumentException("Only $outstandingPaisa paisa is still owed")

/**
 * People, debts and repayments.
 *
 * Lending or borrowing touches THREE tables (debts, installments, entries).
 * withTransaction makes them one unit: either all three are saved, or none are.
 * Without it, a crash halfway could leave a debt with no installments.
 */
class PeopleRepository(private val db: AppDatabase) {

    private val people = db.personDao()
    private val debts = db.debtDao()
    private val entries = db.entryDao()

    // ── People ──

    val activePeople: Flow<List<Person>> = people.observeActive()

    suspend fun addPerson(name: String, phone: String = "", note: String = ""): Long {
        require(name.isNotBlank()) { "Name is required" }
        return people.insert(Person(name = name.trim(), phone = phone.trim(), note = note.trim()))
    }

    suspend fun updatePerson(person: Person) = people.update(person)

    /**
     * Removes someone with no entries and no debts (and unlinks any money task that named them).
     * Returns false and changes nothing when they still have history: archive them instead.
     */
    suspend fun deletePersonIfUnused(person: Person): Boolean = db.withTransaction {
        if (people.usageCount(person.id) > 0) return@withTransaction false
        db.taskDao().clearPerson(person.id)
        people.delete(person)
        true
    }

    // ── Debts: reading ──

    fun debtsOf(personId: Long, today: LocalDate): Flow<List<DebtSummary>> =
        debts.observeForPerson(personId).map { list -> list.map { DebtMath.summarize(it, today) } }

    /** Every debt in the app, with paid / overdue worked out. */
    fun allDebts(today: LocalDate): Flow<List<DebtSummary>> =
        debts.observeAll().map { list -> list.map { DebtMath.summarize(it, today) } }

    /** One debt with paid / overdue worked out for [today], or null if it's gone. */
    suspend fun debt(debtId: Long, today: LocalDate): DebtSummary? =
        debts.getWithDetails(debtId)?.let { DebtMath.summarize(it, today) }

    /** Someone who isn't archived, or null (same people as [activePeople]). */
    suspend fun activePerson(personId: Long): Person? = people.get(personId)?.takeIf { !it.isArchived }

    fun timelineOf(personId: Long): Flow<List<Entry>> = entries.observeForPerson(personId)

    // ── Debts: writing ──

    /**
     * I lent money (direction LENT) or borrowed money (BORROWED).
     * Saves the debt, its installment plan, and the money movement, all together.
     * Returns the new debt's id.
     */
    suspend fun createDebt(
        personId: Long,
        direction: DebtDirection,
        accountId: Long,
        date: LocalDate,
        plan: List<PlannedInstallment>,
        reminder: ReminderOption = ReminderOption.NONE,
        frequency: Frequency? = null,
        note: String = "",
    ): Long {
        require(plan.isNotEmpty()) { "A debt needs at least one installment" }
        val principal = plan.sumOf { it.amountPaisa }

        val movement = Entry(
            type = if (direction == DebtDirection.LENT) EntryType.LENT else EntryType.BORROWED,
            amountPaisa = principal,
            date = date,
            accountId = accountId,
            personId = personId,
            note = note,
        )
        val problems = EntryRules.check(movement)
        if (problems.isNotEmpty()) throw InvalidEntryException(problems)

        return db.withTransaction {
            val debtId = debts.insertDebt(
                Debt(
                    personId = personId,
                    direction = direction,
                    principalPaisa = principal,
                    startDate = date,
                    frequency = frequency,
                    reminder = reminder,
                    note = note,
                )
            )
            debts.insertInstallments(
                plan.map { Installment(debtId = debtId, number = it.number, dueDate = it.dueDate, amountPaisa = it.amountPaisa) }
            )
            entries.insert(movement.copy(debtId = debtId))
            debtId
        }
    }

    /**
     * Records a repayment on a debt: "I got back" for money I lent, "I paid back" for money I borrowed.
     * Partial payments are fine. Paying MORE than what's owed is refused.
     */
    suspend fun recordRepayment(debtId: Long, amountPaisa: Long, accountId: Long, date: LocalDate, note: String = ""): Long =
        db.withTransaction {
            val details = debts.getWithDetails(debtId) ?: throw IllegalArgumentException("Debt $debtId not found")
            val outstanding = details.debt.principalPaisa - DebtMath.repaidOf(details)
            if (amountPaisa > outstanding) throw OverpaymentException(outstanding)

            val repayment = Entry(
                type = if (details.debt.direction == DebtDirection.LENT) EntryType.GOT_BACK else EntryType.PAID_BACK,
                amountPaisa = amountPaisa,
                date = date,
                accountId = accountId,
                personId = details.debt.personId,
                debtId = debtId,
                note = note,
            )
            val problems = EntryRules.check(repayment)
            if (problems.isNotEmpty()) throw InvalidEntryException(problems)
            entries.insert(repayment)
        }

    /**
     * A repayment bigger than one loan: it pays [firstDebtId] first, then the person's other open loans
     * in the same direction, oldest first, one entry per loan, all in one transaction.
     * Refused (OverpaymentException) when it's more than everything they owe that way.
     * Returns the new entry ids (for Undo).
     */
    suspend fun recordRepaymentAcrossDebts(
        firstDebtId: Long,
        amountPaisa: Long,
        accountId: Long,
        date: LocalDate,
        note: String = "",
    ): List<Long> = db.withTransaction {
        val first = debts.getWithDetails(firstDebtId) ?: throw IllegalArgumentException("Debt $firstDebtId not found")
        val others = debts.getForPerson(first.debt.personId)
            .filter { it.debt.direction == first.debt.direction && it.debt.id != firstDebtId }
        val order = listOf(first) + others
        val outstanding = order.map { it to (it.debt.principalPaisa - DebtMath.repaidOf(it)).coerceAtLeast(0) }
        val total = outstanding.sumOf { it.second }
        if (amountPaisa > total) throw OverpaymentException(total)

        var left = amountPaisa
        val ids = mutableListOf<Long>()
        for ((details, owed) in outstanding) {
            if (left == 0L) break
            val part = minOf(left, owed)
            if (part <= 0) continue
            ids += recordRepayment(details.debt.id, part, accountId, date, note)
            left -= part
        }
        ids
    }

    /**
     * Deletes a debt and everything linked to it (its installments and every entry for it).
     * The UI must ask for confirmation first.
     */
    suspend fun deleteDebt(debtId: Long) = db.withTransaction {
        val details = debts.getWithDetails(debtId) ?: return@withTransaction
        details.entries.forEach { entries.delete(it) }
        debts.deleteDebt(details.debt) // installments go with it (CASCADE)
    }
}
