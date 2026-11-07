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

    // ── Debts: reading ──

    fun debtsOf(personId: Long, today: LocalDate): Flow<List<DebtSummary>> =
        debts.observeForPerson(personId).map { list -> list.map { DebtMath.summarize(it, today) } }

    /** Every debt in the app, with paid / overdue worked out. */
    fun allDebts(today: LocalDate): Flow<List<DebtSummary>> =
        debts.observeAll().map { list -> list.map { DebtMath.summarize(it, today) } }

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
     * Deletes a debt and everything linked to it (its installments and every entry for it).
     * The UI must ask for confirmation first.
     */
    suspend fun deleteDebt(debtId: Long) = db.withTransaction {
        val details = debts.getWithDetails(debtId) ?: return@withTransaction
        details.entries.forEach { entries.delete(it) }
        debts.deleteDebt(details.debt) // installments go with it (CASCADE)
    }
}
