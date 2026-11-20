package com.umar.tailly.ui.people

import androidx.room.withTransaction
import com.umar.tailly.data.local.AppDatabase
import com.umar.tailly.data.local.Debt
import com.umar.tailly.data.local.DebtDirection
import com.umar.tailly.data.local.Installment
import com.umar.tailly.data.local.Person
import java.time.LocalDate

/**
 * "Before Tailly" balances. Stored as a debt with one installment (no due date) and NO lending entry,
 * so it changes what the person owes (DebtMath, Home totals) without touching any account,
 * and "Got back" / "I paid back" can still be recorded against it.
 *
 * Edits go through DebtDao.updateDebt and keep the installment plan in step (DebtMath.resplit).
 */
class OpeningBalances(private val db: AppDatabase) {

    /** Adds a person with an optional opening balance, in one transaction. Returns the person's id. */
    suspend fun addPerson(name: String, phone: String, direction: DebtDirection?, amountPaisa: Long): Long =
        db.withTransaction {
            val id = db.personDao().insert(Person(name = name.trim(), phone = phone.trim()))
            if (direction != null && amountPaisa > 0) insert(id, direction, amountPaisa)
            id
        }

    /**
     * Sets the opening balance: none (direction null), or an amount one way.
     * [existing] is the current opening debt id and how much was already repaid on it.
     */
    suspend fun set(personId: Long, existingDebtId: Long?, repaidPaisa: Long, direction: DebtDirection?, amountPaisa: Long) =
        db.withTransaction {
            val debts = db.debtDao()
            when {
                existingDebtId == null -> if (direction != null && amountPaisa > 0) insert(personId, direction, amountPaisa)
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
                    debts.insertInstallments(com.umar.tailly.data.people.DebtMath.resplit(plan, newAmount))
                }
            }
        }

    private suspend fun insert(personId: Long, direction: DebtDirection, amountPaisa: Long) {
        val debtId = db.debtDao().insertDebt(
            Debt(personId = personId, direction = direction, principalPaisa = amountPaisa, startDate = LocalDate.now()),
        )
        db.debtDao().insertInstallments(listOf(Installment(debtId = debtId, number = 1, dueDate = null, amountPaisa = amountPaisa)))
    }
}
