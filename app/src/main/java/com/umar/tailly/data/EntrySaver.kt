package com.umar.tailly.data

import androidx.room.withTransaction
import com.umar.tailly.data.local.AppDatabase
import com.umar.tailly.data.local.DebtDirection
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.money.MoneyRepository
import com.umar.tailly.data.people.DebtMath
import com.umar.tailly.data.people.PeopleRepository
import com.umar.tailly.data.tasks.TaskRepository
import java.time.LocalDate

/**
 * Everything the Add entry sheet collected for a NEW entry. Plain data: no screen, no database.
 * Which fields matter depends on [type]; the others are ignored.
 */
data class NewEntry(
    val type: EntryType,
    val amountPaisa: Long,
    val date: LocalDate,
    val accountId: Long,
    /** Transfers: where the money arrives. */
    val toAccountId: Long? = null,
    /** Income and expenses. */
    val categoryId: Long? = null,
    /** Who paid you (income), or who the loan or repayment is with. */
    val personId: Long? = null,
    val note: String = "",
    /** Lending and borrowing: null = paid back in one go, otherwise how many installments. */
    val installmentCount: Int? = null,
    val installmentFrequency: Frequency = Frequency.MONTHLY,
    /** Installments: when the first one is due. */
    val firstDue: LocalDate? = null,
    /** One-time loan: when it's due (null = no deadline agreed). */
    val dueDate: LocalDate? = null,
    /** Repayments: the loan to pay first. Anything left over goes to the person's next loans. */
    val repayDebtId: Long? = null,
    /** Logged from a bill: the task to tick along with it. */
    val taskId: Long? = null,
)

/**
 * Saves a new entry of any type. This is the ONE place that knows what "save" means for each type:
 * - income, expense, transfer: one entry;
 * - I lent / I borrowed: a debt, its installment plan and the entry that moved the money;
 * - I got back / I paid back: one repayment entry per loan it pays off.
 *
 * If the entry came from a bill, the bill is ticked in the same transaction: both happen, or neither.
 * The screen only collects the fields into a [NewEntry] and shows the result.
 */
class EntrySaver(
    private val db: AppDatabase,
    private val money: MoneyRepository,
    private val people: PeopleRepository,
    private val tasks: TaskRepository,
) {

    /**
     * Saves [new] and returns its Undo: calling it takes back everything this save did.
     * Throws InvalidEntryException or OverpaymentException when the rules refuse it (nothing is saved then).
     */
    suspend fun save(new: NewEntry): suspend () -> Unit = db.withTransaction {
        val undoEntry: suspend () -> Unit = when (new.type) {
            EntryType.EXPENSE, EntryType.INCOME, EntryType.TRANSFER -> {
                val isTransfer = new.type == EntryType.TRANSFER
                val entry = Entry(
                    type = new.type, amountPaisa = new.amountPaisa, date = new.date, accountId = new.accountId,
                    toAccountId = if (isTransfer) new.toAccountId else null,
                    categoryId = new.categoryId,
                    personId = if (isTransfer) null else new.personId,
                    title = new.note,
                )
                val id = money.addEntry(entry)
                suspend { money.deleteEntry(entry.copy(id = id)) }
            }

            EntryType.LENT, EntryType.BORROWED -> {
                val personId = requireNotNull(new.personId) { "A loan needs a person" }
                val count = new.installmentCount
                val plan =
                    if (count != null) {
                        val firstDue = requireNotNull(new.firstDue) { "Installments need a first due date" }
                        DebtMath.planInstallments(new.amountPaisa, count, firstDue, new.installmentFrequency)
                    } else {
                        DebtMath.planOneTime(new.amountPaisa, new.dueDate)
                    }
                val debtId = people.createDebt(
                    personId = personId,
                    direction = if (new.type == EntryType.LENT) DebtDirection.LENT else DebtDirection.BORROWED,
                    accountId = new.accountId, date = new.date, plan = plan,
                    frequency = if (count != null) new.installmentFrequency else null, note = new.note,
                )
                suspend { people.deleteDebt(debtId) }
            }

            EntryType.GOT_BACK, EntryType.PAID_BACK -> {
                val debtId = requireNotNull(new.repayDebtId) { "A repayment needs a loan" }
                // More than this loan? The rest pays their next loans, oldest first (one entry each)
                val ids = people.recordRepaymentAcrossDebts(debtId, new.amountPaisa, new.accountId, new.date, new.note)
                suspend { people.deleteRepayments(ids) }
            }

            // Balance check adjustments are made by the balance check, never typed in Add entry
            EntryType.ADJUSTMENT_IN, EntryType.ADJUSTMENT_OUT ->
                throw IllegalArgumentException("Adjustments are saved by the balance check")
        }

        val undoTick = tickBill(new.taskId)

        val undo: suspend () -> Unit = {
            // Each half is taken back on its own: a failure in one must not block the other.
            // If either failed, the caller hears about it and can tell the user.
            val entry = runCatching { undoEntry() }
            val tick = runCatching { undoTick?.invoke() }
            entry.exceptionOrNull()?.let { throw it }
            tick.exceptionOrNull()?.let { throw it }
        }
        undo
    }

    /** Ticks the bill this entry was logged from (a repeating one moves to its next date). Returns its undo. */
    private suspend fun tickBill(taskId: Long?): (suspend () -> Unit)? {
        val task = taskId?.let { tasks.get(it) } ?: return null
        // Already ticked somewhere else: the entry is still saved, the bill is left alone
        if (task.completedAt != null) return null
        val before = tasks.tick(task)
        return { tasks.restore(before) }
    }
}
