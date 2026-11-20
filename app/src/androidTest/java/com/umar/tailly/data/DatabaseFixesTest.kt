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
import com.umar.tailly.ui.people.OpeningBalances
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
        val opening = OpeningBalances(db)
        val ali = opening.addPerson("Ali", "", DebtDirection.LENT, 5_000_00)
        val debtId = db.debtDao().observeForPerson(ali).first().single().debt.id

        // Nothing repaid: amount and direction can both change, and the installment follows
        opening.set(ali, debtId, 0, DebtDirection.BORROWED, 6_000_00)
        var d = db.debtDao().getWithDetails(debtId)!!
        assertEquals(DebtDirection.BORROWED, d.debt.direction)
        assertEquals(6_000_00L, d.installments.single().amountPaisa)

        // 4,000 repaid: direction stays, amount can't drop below 4,000
        people.recordRepayment(debtId, 4_000_00, cashId, today)
        opening.set(ali, debtId, 4_000_00, DebtDirection.LENT, 1_000_00)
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
}
