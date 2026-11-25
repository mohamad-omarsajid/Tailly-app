package com.umar.tailly.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.AccountType
import com.umar.tailly.data.local.AppDatabase
import com.umar.tailly.data.local.Category
import com.umar.tailly.data.local.CategoryKind
import com.umar.tailly.data.local.DebtDirection
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.Task
import com.umar.tailly.data.money.MoneyRepository
import com.umar.tailly.data.people.DebtMath
import com.umar.tailly.data.people.OverpaymentException
import com.umar.tailly.data.people.PeopleRepository
import com.umar.tailly.data.tasks.TaskRepository
import com.umar.tailly.data.people.ArchiveResult
import com.umar.tailly.data.tasks.LogResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** The database and backend fixes: debt edits stay in step, safe deletes, opening balances, repeating tasks. */
@RunWith(AndroidJUnit4::class)
class DatabaseFixesTest {

    private lateinit var db: AppDatabase
    private lateinit var money: MoneyRepository
    private lateinit var people: PeopleRepository
    private lateinit var tasks: TaskRepository

    private val today = LocalDate.of(2026, 11, 20)
    private val cashId = 1L

    @Before
    fun setUp() {
        db = AppDatabase.createInMemory(ApplicationProvider.getApplicationContext())
        money = MoneyRepository(db)
        people = PeopleRepository(db)
        tasks = TaskRepository(db)
    }

    @After
    fun tearDown() = db.close()

    private suspend fun listId() = tasks.lists.first().first().id
    private suspend fun lendingEntry(debtId: Long) = db.entryDao().getForDebt(debtId).first { it.type == EntryType.LENT }

    // ---------- Editing debt entries ----------

    @Test
    fun editingALoanAmountUpdatesTheDebtAndItsPlan() = runTest {
        val ali = people.addPerson("Ali")
        val debtId = people.createDebt(ali, DebtDirection.LENT, cashId, today,
            DebtMath.planInstallments(9_000_00, 3, today.plusMonths(1), Frequency.MONTHLY), frequency = Frequency.MONTHLY)

        money.updateEntry(lendingEntry(debtId).copy(amountPaisa = 12_000_00, date = today.minusDays(1)))

        val details = db.debtDao().getWithDetails(debtId)!!
        assertEquals(12_000_00L, details.debt.principalPaisa)
        assertEquals(today.minusDays(1), details.debt.startDate)
        assertEquals(listOf(4_000_00L, 4_000_00L, 4_000_00L), details.installments.sortedBy { it.number }.map { it.amountPaisa })
        assertEquals(today.plusMonths(1), details.installments.minBy { it.number }.dueDate)
    }

    @Test
    fun aLoanCantBeEditedBelowWhatWasRepaid() = runTest {
        val ali = people.addPerson("Ali")
        val debtId = people.createDebt(ali, DebtDirection.LENT, cashId, today, DebtMath.planOneTime(5_000_00, null))
        people.recordRepayment(debtId, 3_000_00, cashId, today)
        try {
            money.updateEntry(lendingEntry(debtId).copy(amountPaisa = 2_000_00))
            fail("Should be refused")
        } catch (expected: OverpaymentException) { }
        assertEquals(5_000_00L, db.debtDao().get(debtId)!!.principalPaisa)
        assertEquals(5_000_00L, lendingEntry(debtId).amountPaisa)
    }

    @Test
    fun editingARepaymentAboveWhatsOwedIsRefused() = runTest {
        val ali = people.addPerson("Ali")
        val debtId = people.createDebt(ali, DebtDirection.LENT, cashId, today, DebtMath.planOneTime(5_000_00, null))
        val first = people.recordRepayment(debtId, 2_000_00, cashId, today)
        people.recordRepayment(debtId, 1_000_00, cashId, today)
        val repayment = db.entryDao().get(first)!!

        money.updateEntry(repayment.copy(amountPaisa = 4_000_00)) // 4,000 + 1,000 = exactly 5,000: fine
        assertEquals(4_000_00L, db.entryDao().get(first)!!.amountPaisa)

        try {
            money.updateEntry(repayment.copy(amountPaisa = 4_000_01))
            fail("Should be refused")
        } catch (expected: OverpaymentException) {
            assertEquals(4_000_00L, expected.outstandingPaisa)
        }
    }

    @Test
    fun aDebtEntryCantMoveToAnotherPerson() = runTest {
        val ali = people.addPerson("Ali")
        val sara = people.addPerson("Sara")
        val debtId = people.createDebt(ali, DebtDirection.LENT, cashId, today, DebtMath.planOneTime(1_000_00, null))
        try {
            money.updateEntry(lendingEntry(debtId).copy(personId = sara))
            fail("Should be refused")
        } catch (expected: IllegalArgumentException) { }
        assertEquals(ali, lendingEntry(debtId).personId)
    }

    @Test
    fun editingAnOrdinaryEntryStillWorks() = runTest {
        val food = money.categories(CategoryKind.EXPENSE).first().first().id
        val id = money.addEntry(Entry(type = EntryType.EXPENSE, amountPaisa = 300_00, date = today, accountId = cashId, categoryId = food, title = "Rickshaw"))
        money.updateEntry(db.entryDao().get(id)!!.copy(amountPaisa = 350_00, title = "Rickshaw home"))
        val saved = db.entryDao().get(id)!!
        assertEquals(350_00L, saved.amountPaisa)
        assertEquals("Rickshaw home", saved.title)
    }

    @Test
    fun aRepaymentBiggerThanOneLoanPaysTheNextLoansOldestFirst() = runTest {
        val hamza = people.addPerson("Hamza")
        val older = people.createDebt(hamza, DebtDirection.LENT, cashId, today.minusDays(10), DebtMath.planOneTime(2_000_00, null))
        val newer = people.createDebt(hamza, DebtDirection.LENT, cashId, today, DebtMath.planOneTime(1_000_00, null))
        people.createDebt(hamza, DebtDirection.BORROWED, cashId, today, DebtMath.planOneTime(5_000_00, null)) // other direction: untouched

        try {
            people.recordRepaymentAcrossDebts(older, 3_000_01, cashId, today)
            fail("More than everything owed must be refused")
        } catch (expected: OverpaymentException) {
            assertEquals(3_000_00L, expected.outstandingPaisa)
        }

        val ids = people.recordRepaymentAcrossDebts(older, 2_500_00, cashId, today)
        assertEquals(2, ids.size)
        val byDebt = people.debtsOf(hamza, today).first().associateBy { it.details.debt.id }
        assertTrue(byDebt.getValue(older).isSettled)
        assertEquals(500_00L, byDebt.getValue(newer).outstandingPaisa)
        assertEquals(5_000_00L, byDebt.values.first { it.details.debt.direction == DebtDirection.BORROWED }.outstandingPaisa)
    }

    // ---------- Safe deletes (money tasks have no foreign keys) ----------

    @Test
    fun deletingAnUnusedAccountUnlinksMoneyTasks() = runTest {
        val wallet = db.accountDao().insert(Account(name = "JazzCash", type = AccountType.BANK))
        val taskId = tasks.addTask(Task(listId = listId(), title = "Internet bill", amountPaisa = 2_500_00, accountId = wallet, repeat = Frequency.MONTHLY))

        assertTrue(money.deleteAccountIfUnused(db.accountDao().get(wallet)!!))
        assertNull(db.accountDao().get(wallet))
        assertNull(db.taskDao().get(taskId)!!.accountId)
    }

    @Test
    fun anAccountWithEntriesIsNotDeleted() = runTest {
        val food = money.categories(CategoryKind.EXPENSE).first().first().id
        money.addEntry(Entry(type = EntryType.EXPENSE, amountPaisa = 100, date = today, accountId = cashId, categoryId = food))
        assertFalse(money.deleteAccountIfUnused(db.accountDao().get(cashId)!!))
        assertNotNull(db.accountDao().get(cashId))
    }

    @Test
    fun deletingAnUnusedCategoryUnlinksMoneyTasks() = runTest {
        val catId = db.categoryDao().insert(Category(name = "Gym", kind = CategoryKind.EXPENSE))
        val taskId = tasks.addTask(Task(listId = listId(), title = "Gym fee", amountPaisa = 3_000_00, categoryId = catId))
        assertTrue(money.deleteCategoryIfUnused(db.categoryDao().get(catId)!!))
        assertNull(db.taskDao().get(taskId)!!.categoryId)
    }

    @Test
    fun deletingAPersonOnlyWhenTheyHaveNoHistory() = runTest {
        val usman = people.addPerson("Usman")
        val taskId = tasks.addTask(Task(listId = listId(), title = "Pay Usman", amountPaisa = 500_00, personId = usman))
        assertTrue(people.deletePersonIfUnused(db.personDao().get(usman)!!))
        assertNull(db.personDao().get(usman))
        assertNull(db.taskDao().get(taskId)!!.personId)

        val ali = people.addPerson("Ali")
        people.createDebt(ali, DebtDirection.LENT, cashId, today, DebtMath.planOneTime(1_000_00, null))
        assertFalse(people.deletePersonIfUnused(db.personDao().get(ali)!!))
        assertNotNull(db.personDao().get(ali))
    }

    // ---------- Opening balances ----------

    @Test
    fun openingBalanceEditKeepsDirectionAndRepaidAmount() = runTest {
        val ali = people.addPersonWithOpening("Ali", "", DebtDirection.LENT, 5_000_00)
        val debtId = db.debtDao().observeForPerson(ali).first().single().debt.id

        // Nothing repaid: amount and direction can both change, and the installment follows
        people.setOpeningBalance(ali, debtId, 0, DebtDirection.BORROWED, 6_000_00)
        var d = db.debtDao().getWithDetails(debtId)!!
        assertEquals(DebtDirection.BORROWED, d.debt.direction)
        assertEquals(6_000_00L, d.installments.single().amountPaisa)

        // 4,000 repaid: direction stays, amount can't drop below 4,000
        people.recordRepayment(debtId, 4_000_00, cashId, today)
        people.setOpeningBalance(ali, debtId, 4_000_00, DebtDirection.LENT, 1_000_00)
        d = db.debtDao().getWithDetails(debtId)!!
        assertEquals(DebtDirection.BORROWED, d.debt.direction)
        assertEquals(4_000_00L, d.debt.principalPaisa)
        assertEquals(4_000_00L, d.installments.single().amountPaisa)
    }

    // ---------- Repeating tasks ----------

    @Test
    fun tickingARepeatingTaskWithNoDateKeepsItOpen() = runTest {
        val id = tasks.addTask(Task(listId = listId(), title = "Water plants", repeat = Frequency.WEEKLY))
        tasks.tick(db.taskDao().get(id)!!)
        val after = db.taskDao().get(id)!!
        assertNull(after.completedAt)
        assertNotNull(after.lastDoneAt)
        assertEquals(LocalDate.now().plusWeeks(1), after.dueDate)
    }

    @Test
    fun skippingABillMovesItOnWithoutCountingItAsPaid() = runTest {
        val id = tasks.addTask(Task(listId = listId(), title = "Rent", dueDate = LocalDate.of(2026, 10, 31), amountPaisa = 15_000_00, repeat = Frequency.MONTHLY))
        assertEquals(31, db.taskDao().get(id)!!.repeatDay)
        tasks.tick(db.taskDao().get(id)!!, paid = false)
        val after = db.taskDao().get(id)!!
        assertEquals(LocalDate.of(2026, 11, 30), after.dueDate)
        assertNull(after.lastDoneAt)
        tasks.tick(after) // paid: 30 Nov → back to the 31st in December
        assertEquals(LocalDate.of(2026, 12, 31), db.taskDao().get(id)!!.dueDate)
        assertNotNull(db.taskDao().get(id)!!.lastDoneAt)
    }

    // ---------- Bills: logged once, never twice ----------

    private suspend fun foodId() = db.categoryDao().findByName("Food", CategoryKind.EXPENSE)!!.id

    private suspend fun billEntry(amountPaisa: Long) =
        Entry(type = EntryType.EXPENSE, amountPaisa = amountPaisa, date = today, accountId = cashId, categoryId = foodId(), title = "Internet")

    @Test
    fun loggingABillSavesTheEntryAndMovesItOnTogether() = runTest {
        val id = tasks.addTask(Task(listId = listId(), title = "Internet", dueDate = today, amountPaisa = 3_200_00, repeat = Frequency.MONTHLY))
        val bill = db.taskDao().get(id)!!

        val result = tasks.logMoneyTask(bill, billEntry(3_200_00))

        assertTrue(result is LogResult.Logged)
        assertEquals(1, db.entryDao().observeAll().first().size)
        assertEquals(today.plusMonths(1), db.taskDao().get(id)!!.dueDate)
    }

    @Test
    fun anOldCopyOfABillCannotLogItASecondTime() = runTest {
        val id = tasks.addTask(Task(listId = listId(), title = "Internet", dueDate = today, amountPaisa = 3_200_00, repeat = Frequency.MONTHLY))
        val seenByTheScreen = db.taskDao().get(id)!! // e.g. the sheet an old notification opened

        tasks.logMoneyTask(seenByTheScreen, billEntry(3_200_00))
        val second = tasks.logMoneyTask(seenByTheScreen, billEntry(3_200_00))

        assertEquals(LogResult.AlreadyDone, second)
        assertEquals(1, db.entryDao().observeAll().first().size)             // still one expense
        assertEquals(today.plusMonths(1), db.taskDao().get(id)!!.dueDate)    // moved on once, not twice
    }

    @Test
    fun undoingALoggedBillRemovesTheEntryAndPutsTheBillBack() = runTest {
        val id = tasks.addTask(Task(listId = listId(), title = "Internet", dueDate = today, amountPaisa = 3_200_00, repeat = Frequency.MONTHLY))
        val logged = tasks.logMoneyTask(db.taskDao().get(id)!!, billEntry(3_200_00)) as LogResult.Logged

        tasks.undoLog(logged)

        assertTrue(db.entryDao().observeAll().first().isEmpty())
        assertEquals(today, db.taskDao().get(id)!!.dueDate)
    }

    // ---------- Saving a new entry (EntrySaver) ----------

    private fun saver() = EntrySaver(db, money, people, tasks)

    @Test
    fun savingALoanMakesTheDebtItsPlanAndTheEntry_andUndoRemovesAllThree() = runTest {
        val ali = people.addPerson("Ali")

        val undo = saver().save(
            NewEntry(type = EntryType.LENT, amountPaisa = 9_000_00, date = today, accountId = cashId, personId = ali,
                installmentCount = 3, installmentFrequency = Frequency.MONTHLY, firstDue = today.plusMonths(1)),
        )

        val debt = db.debtDao().getForPerson(ali).single()
        assertEquals(9_000_00L, debt.debt.principalPaisa)
        assertEquals(3, debt.installments.size)
        assertEquals(EntryType.LENT, debt.entries.single().type)

        undo()
        assertTrue(db.debtDao().getForPerson(ali).isEmpty())
        assertTrue(db.entryDao().observeAll().first().isEmpty())
    }

    @Test
    fun savingAnExpenseFromABillTicksTheBill_andUndoTakesBothBack() = runTest {
        val id = tasks.addTask(Task(listId = listId(), title = "Rent", dueDate = today, amountPaisa = 20_000_00))

        val undo = saver().save(
            NewEntry(type = EntryType.EXPENSE, amountPaisa = 20_000_00, date = today, accountId = cashId, categoryId = foodId(), taskId = id),
        )
        assertNotNull(db.taskDao().get(id)!!.completedAt)
        assertEquals(1, db.entryDao().observeAll().first().size)

        undo()
        assertNull(db.taskDao().get(id)!!.completedAt)
        assertTrue(db.entryDao().observeAll().first().isEmpty())
    }

    @Test
    fun aRefusedSaveLeavesNothingBehind() = runTest {
        val ali = people.addPerson("Ali")
        val debtId = people.createDebt(ali, DebtDirection.LENT, cashId, today, DebtMath.planOneTime(1_000_00, null))

        // Paying back more than is owed is refused, and the bill it came from must stay unticked
        val id = tasks.addTask(Task(listId = listId(), title = "Ali pays", dueDate = today, amountPaisa = 5_000_00))
        try {
            saver().save(NewEntry(type = EntryType.GOT_BACK, amountPaisa = 5_000_00, date = today, accountId = cashId, personId = ali, repayDebtId = debtId, taskId = id))
            fail("An overpayment should be refused")
        } catch (e: OverpaymentException) {
            // expected
        }
        assertEquals(1, db.entryDao().observeAll().first().size) // only the original loan
        assertNull(db.taskDao().get(id)!!.completedAt)
    }

    // ---------- Archiving people ----------

    @Test
    fun someoneWithAnOpenBalanceCannotBeArchived() = runTest {
        val ali = people.addPerson("Ali")
        val debtId = people.createDebt(ali, DebtDirection.LENT, cashId, today, DebtMath.planOneTime(1_000_00, null))

        assertEquals(ArchiveResult.HAS_OPEN_BALANCE, people.archivePerson(people.person(ali)!!))
        assertFalse(people.person(ali)!!.isArchived)

        // Once it's settled, archiving works and the history stays
        people.recordRepayment(debtId, 1_000_00, cashId, today)
        assertEquals(ArchiveResult.ARCHIVED, people.archivePerson(people.person(ali)!!))
        assertTrue(people.person(ali)!!.isArchived)
    }

    @Test
    fun someoneWithNoHistoryIsRemovedInstead() = runTest {
        val sara = people.addPerson("Sara")
        assertEquals(ArchiveResult.DELETED, people.archivePerson(people.person(sara)!!))
        assertNull(people.person(sara))
    }

    // ---------- Categories ----------

    @Test
    fun typingAnExistingCategoryInOtherCapitalsPicksItInsteadOfAddingATwin() = runTest {
        val before = db.categoryDao().observeAll().first().size
        assertEquals(foodId(), money.findOrAddCategory("  food ", CategoryKind.EXPENSE))
        assertEquals(before, db.categoryDao().observeAll().first().size)

        val newId = money.findOrAddCategory("Pets", CategoryKind.EXPENSE)
        assertEquals("Pets", money.category(newId)!!.name)
    }

    // ---------- Undo puts everything back ----------

    @Test
    fun deletingALoanAndUndoingBringsBackTheDebtItsPlanAndEveryEntry() = runTest {
        val ali = people.addPerson("Ali")
        val debtId = people.createDebt(ali, DebtDirection.LENT, cashId, today,
            DebtMath.planInstallments(9_000_00, 3, today.plusMonths(1), Frequency.MONTHLY), frequency = Frequency.MONTHLY)
        people.recordRepayment(debtId, 2_000_00, cashId, today)

        val removed = people.deleteDebtForUndo(debtId)!!
        assertTrue(db.debtDao().getForPerson(ali).isEmpty())
        assertTrue(db.entryDao().observeAll().first().isEmpty())

        people.restoreDebt(removed)
        val back = db.debtDao().getWithDetails(debtId)!!
        assertEquals(3, back.installments.size)
        assertEquals(2, back.entries.size) // the loan and the repayment
        assertEquals(2_000_00L, DebtMath.repaidOf(back))
    }

    @Test
    fun deletingATaskAndUndoingBringsBackItsSubtasks() = runTest {
        val parentId = tasks.addTask(Task(listId = listId(), title = "Trip"))
        tasks.addTask(Task(listId = listId(), title = "Book tickets", parentId = parentId))
        val parent = db.taskDao().get(parentId)!!
        val subs = tasks.subtasksOf(parentId)
        assertEquals(1, subs.size)

        tasks.deleteTask(parent)
        assertTrue(tasks.allTasks.first().isEmpty()) // the subtask went with it

        tasks.restoreDeleted(parent, subs)
        assertEquals(listOf("Book tickets", "Trip"), tasks.allTasks.first().map { it.title }.sorted())
        assertEquals(parentId, tasks.subtasksOf(parentId).single().parentId)
    }

    @Test
    fun movingATaskToAnotherListTakesItsSubtasksAlong() = runTest {
        val work = tasks.addList("Work")
        val parentId = tasks.addTask(Task(listId = listId(), title = "Report"))
        tasks.addTask(Task(listId = listId(), title = "Collect numbers", parentId = parentId))

        tasks.updateTask(db.taskDao().get(parentId)!!.copy(listId = work))

        assertEquals(work, db.taskDao().get(parentId)!!.listId)
        assertEquals(work, tasks.subtasksOf(parentId).single().listId)
    }

    @Test
    fun archivingAnAccountUnlinksTheBillsPaidFromIt() = runTest {
        val bankId = db.accountDao().getActive().first { it.type == AccountType.BANK }.id
        val billId = tasks.addTask(Task(listId = listId(), title = "Internet", dueDate = today, amountPaisa = 3_200_00, accountId = bankId))

        money.archiveAccount(money.account(bankId)!!)

        assertTrue(money.account(bankId)!!.isArchived)
        assertNull(db.taskDao().get(billId)!!.accountId) // it falls back to the first account when logged
    }
}
