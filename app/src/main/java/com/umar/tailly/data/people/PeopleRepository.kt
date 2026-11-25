package com.umar.tailly.data.people

import androidx.room.withTransaction
import com.umar.tailly.data.local.AppDatabase
import com.umar.tailly.data.local.Debt
import com.umar.tailly.data.local.DebtDirection
import com.umar.tailly.data.local.DebtWithDetails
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

/** What happened when the user asked to archive a person. */
enum class ArchiveResult {
    /** No entries and no debts at all: simply removed. */
    DELETED,
    /** Hidden, history kept. */
    ARCHIVED,
    /** Refused: money is still owed one way or the other. Settle it first. */
    HAS_OPEN_BALANCE,
}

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

    /** Everyone, archived people too (old entries still need their names). */
    val allPeople: Flow<List<Person>> = people.observeAll()

    /** One person, or null if they're gone. */
    suspend fun person(id: Long): Person? = people.get(id)

    /** One person, kept up to date (null once they're deleted). */
    fun observePerson(id: Long): Flow<Person?> = people.observeAll().map { all -> all.firstOrNull { it.id == id } }

    /**
     * "Archive person". Someone who still owes money (or is owed) can't be archived: they would vanish
     * from Money › People while the money is still open. Someone with no history at all is deleted instead.
     */
    suspend fun archivePerson(person: Person): ArchiveResult = db.withTransaction {
        val open = debts.getForPerson(person.id).any { it.debt.principalPaisa - DebtMath.repaidOf(it) > 0 }
        when {
            open -> ArchiveResult.HAS_OPEN_BALANCE
            deletePersonIfUnused(person) -> ArchiveResult.DELETED
            else -> {
                people.update(person.copy(isArchived = true))
                ArchiveResult.ARCHIVED
            }
        }
    }

    /** Hides or brings back a person. Their entries and debts stay as they are. */
    suspend fun setArchived(person: Person, archived: Boolean) = people.update(person.copy(isArchived = archived))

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

    /**
     * Deletes a debt and hands back everything it had, so Undo can call [restoreDebt] with it.
     * null when the debt is already gone.
     */
    suspend fun deleteDebtForUndo(debtId: Long): DebtWithDetails? = db.withTransaction {
        val details = debts.getWithDetails(debtId) ?: return@withTransaction null
        deleteDebt(debtId)
        details
    }

    /** Undo for [deleteDebtForUndo]: the debt, its plan and every entry go back with their old ids. */
    suspend fun restoreDebt(details: DebtWithDetails) = db.withTransaction {
        debts.insertDebt(details.debt)
        debts.insertInstallments(details.installments)
        details.entries.sortedBy { it.id }.forEach { entries.insert(it) }
    }

    /** Undo for a repayment that was split across loans: removes all its entries, or none. */
    suspend fun deleteRepayments(entryIds: List<Long>) = db.withTransaction {
        entryIds.forEach { id -> entries.get(id)?.let { entries.delete(it) } }
    }

    /** Undo for one saved entry on a person's screen. */
    suspend fun deleteEntry(entry: Entry) = entries.delete(entry)

    // ── Opening balances ("Before Tailly") ──
    //
    // What someone already owed before the app was installed. It is stored as a debt with one
    // installment (no due date) and NO lending entry. So it changes what the person owes, without
    // touching any account, and "Got back" / "I paid back" can still be recorded against it.

    /** Adds a person with an optional opening balance, in one transaction. Returns the person's id. */
    suspend fun addPersonWithOpening(name: String, phone: String, direction: DebtDirection?, amountPaisa: Long): Long {
        require(name.isNotBlank()) { "Name is required" }
        return db.withTransaction {
            val id = people.insert(Person(name = name.trim(), phone = phone.trim()))
            if (direction != null && amountPaisa > 0) insertOpening(id, direction, amountPaisa)
            id
        }
    }

    /**
     * Sets a person's opening balance: none ([direction] null), or an amount one way.
     * [existingDebtId] is the current opening debt and [repaidPaisa] how much was already repaid on it.
     */
    suspend fun setOpeningBalance(personId: Long, existingDebtId: Long?, repaidPaisa: Long, direction: DebtDirection?, amountPaisa: Long) =
        db.withTransaction {
            when {
                existingDebtId == null -> if (direction != null && amountPaisa > 0) insertOpening(personId, direction, amountPaisa)
                direction == null || amountPaisa <= 0 -> {
                    // Repayments point at the debt, so it can only go once nothing was repaid on it
                    if (repaidPaisa == 0L) debts.get(existingDebtId)?.let { debts.deleteDebt(it) }
                }
                else -> {
                    val debt = debts.get(existingDebtId) ?: return@withTransaction
                    // Once something was repaid, the repayments are "got back" or "paid back" for THIS direction,
                    // so the direction stays, and the amount can't drop below what's already repaid.
                    val newDirection = if (repaidPaisa > 0) debt.direction else direction
                    val newAmount = amountPaisa.coerceAtLeast(repaidPaisa)
                    debts.updateDebt(debt.copy(principalPaisa = newAmount, direction = newDirection))
                    val plan = debts.installmentsOf(existingDebtId)
                    debts.deleteInstallments(existingDebtId)
                    debts.insertInstallments(DebtMath.resplit(plan, newAmount))
                }
            }
        }

    private suspend fun insertOpening(personId: Long, direction: DebtDirection, amountPaisa: Long) {
        val debtId = debts.insertDebt(
            Debt(personId = personId, direction = direction, principalPaisa = amountPaisa, startDate = LocalDate.now()),
        )
        debts.insertInstallments(listOf(Installment(debtId = debtId, number = 1, dueDate = null, amountPaisa = amountPaisa)))
    }
}
