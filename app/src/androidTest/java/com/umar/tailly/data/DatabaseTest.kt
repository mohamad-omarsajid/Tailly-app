package com.umar.tailly.data

import android.database.sqlite.SQLiteConstraintException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.umar.tailly.data.local.AppDatabase
import com.umar.tailly.data.local.CategoryKind
import com.umar.tailly.data.local.DebtDirection
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.Task
import com.umar.tailly.data.money.InvalidEntryException
import com.umar.tailly.data.money.MoneyMath
import com.umar.tailly.data.money.MoneyRepository
import com.umar.tailly.data.people.DebtMath
import com.umar.tailly.data.people.OverpaymentException
import com.umar.tailly.data.people.PeopleRepository
import com.umar.tailly.data.tasks.TaskRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.YearMonth

/**
 * INSTRUMENTED tests: these run ON a phone or emulator against a real SQLite database.
 * Run with: gradlew connectedDebugAndroidTest
 * Each test gets a fresh, empty in-memory database (except the starter data).
 */
@RunWith(AndroidJUnit4::class)
class DatabaseTest {

    private lateinit var db: AppDatabase
    private lateinit var money: MoneyRepository
    private lateinit var people: PeopleRepository
    private lateinit var tasks: TaskRepository

    private val today = LocalDate.of(2026, 11, 7)
    private val cashId = 1L // starter data: Cash is account 1, Bank is account 2
    private val bankId = 2L

    @Before
    fun setUp() {
        db = AppDatabase.createInMemory(ApplicationProvider.getApplicationContext())
        money = MoneyRepository(db)
        people = PeopleRepository(db)
        tasks = TaskRepository(db)
    }

    @After
    fun tearDown() = db.close()

    private suspend fun cashBalance() = money.balances.first().first { it.account.id == cashId }.balancePaisa
    private suspend fun firstCategory(kind: CategoryKind) = money.categories(kind).first().first().id

    // ---------- Starter data ----------

    @Test
    fun newDatabaseHasStarterData() = runTest {
        assertEquals(listOf("Cash", "Bank"), money.activeAccounts.first().map { it.name })
        assertEquals(4, money.categories(CategoryKind.INCOME).first().size)
        assertEquals(8, money.categories(CategoryKind.EXPENSE).first().size)
        assertEquals(listOf("My tasks"), tasks.lists.first().map { it.name })
    }

    // ---------- Income, expenses, transfers ----------

    @Test
    fun savingEntriesUpdatesBalances() = runTest {
        money.addEntry(Entry(type = EntryType.INCOME, amountPaisa = 50_000_00, date = today, accountId = cashId, categoryId = firstCategory(CategoryKind.INCOME)))
        money.addEntry(Entry(type = EntryType.EXPENSE, amountPaisa = 1_250_50, date = today, accountId = cashId, categoryId = firstCategory(CategoryKind.EXPENSE)))
        assertEquals(50_000_00L - 1_250_50L, cashBalance())
    }

    @Test
    fun transferMovesBetweenAccounts() = runTest {
        money.addEntry(Entry(type = EntryType.TRANSFER, amountPaisa = 5_000_00, date = today, accountId = bankId, toAccountId = cashId))
        val balances = money.balances.first()
        assertEquals(5_000_00L, balances.first { it.account.id == cashId }.balancePaisa)
        assertEquals(-5_000_00L, balances.first { it.account.id == bankId }.balancePaisa)
        assertEquals(0L, balances.sumOf { it.balancePaisa })
    }

    @Test
    fun invalidEntryIsNeverSaved() = runTest {
        try {
            money.addEntry(Entry(type = EntryType.EXPENSE, amountPaisa = 100, date = today, accountId = cashId)) // no category
            fail("Should have been refused")
        } catch (expected: InvalidEntryException) { }
        assertTrue(db.entryDao().observeAll().first().isEmpty())
    }

    @Test
    fun monthFilterUsesDatesCorrectly() = runTest {
        val cat = firstCategory(CategoryKind.EXPENSE)
        money.addEntry(Entry(type = EntryType.EXPENSE, amountPaisa = 100, date = LocalDate.of(2026, 10, 31), accountId = cashId, categoryId = cat))
        money.addEntry(Entry(type = EntryType.EXPENSE, amountPaisa = 200, date = LocalDate.of(2026, 11, 1), accountId = cashId, categoryId = cat))
        money.addEntry(Entry(type = EntryType.EXPENSE, amountPaisa = 300, date = LocalDate.of(2026, 11, 30), accountId = cashId, categoryId = cat))
        assertEquals(500L, MoneyMath.totals(money.entriesIn(YearMonth.of(2026, 11)).first()).expensePaisa)
    }

    // ---------- Debts ----------

    @Test
    fun lendingSavesDebtInstallmentsAndEntryTogether() = runTest {
        val ahmed = people.addPerson("Ahmed")
        val plan = DebtMath.planInstallments(9_000_00, 3, today.plusMonths(1), Frequency.MONTHLY)
        val debtId = people.createDebt(ahmed, DebtDirection.LENT, cashId, today, plan, frequency = Frequency.MONTHLY)

        val details = db.debtDao().getWithDetails(debtId)!!
        assertEquals(9_000_00L, details.debt.principalPaisa)
        assertEquals(3, details.installments.size)
        assertEquals(EntryType.LENT, details.entries.single().type)
        assertEquals(-9_000_00L, cashBalance()) // the money left my cash
    }

    @Test
    fun partialRepaymentsAndOverpaymentRefused() = runTest {
        val ahmed = people.addPerson("Ahmed")
        val debtId = people.createDebt(ahmed, DebtDirection.LENT, cashId, today, DebtMath.planOneTime(3_000_00, today.plusDays(13)))

        people.recordRepayment(debtId, 1_000_00, cashId, today)
        people.recordRepayment(debtId, 500_00, cashId, today)
        var summary = people.debtsOf(ahmed, today).first().single()
        assertEquals(1_500_00L, summary.outstandingPaisa)

        try {
            people.recordRepayment(debtId, 1_500_01, cashId, today) // 1 paisa too much
            fail("Overpayment should be refused")
        } catch (expected: OverpaymentException) {
            assertEquals(1_500_00L, expected.outstandingPaisa)
        }

        people.recordRepayment(debtId, 1_500_00, cashId, today)
        summary = people.debtsOf(ahmed, today).first().single()
        assertTrue(summary.isSettled)
        assertEquals(0L, cashBalance()) // lent 3,000, got 3,000 back
    }

    @Test
    fun borrowingCreatesPaidBackRepayments() = runTest {
        val bilal = people.addPerson("Bilal")
        val debtId = people.createDebt(bilal, DebtDirection.BORROWED, bankId, today, DebtMath.planOneTime(2_000_00, null))
        people.recordRepayment(debtId, 2_000_00, bankId, today)
        val types = db.entryDao().getForDebt(debtId).map { it.type }
        assertEquals(listOf(EntryType.BORROWED, EntryType.PAID_BACK), types)
    }

    @Test
    fun failedSaveLeavesNothingHalfDone() = runTest {
        val ahmed = people.addPerson("Ahmed")
        try {
            // Account 999 doesn't exist: the debt and installments save, then the entry fails...
            people.createDebt(ahmed, DebtDirection.LENT, 999, today, DebtMath.planOneTime(1_000_00, null))
            fail("Should fail")
        } catch (expected: SQLiteConstraintException) { }
        // ...and withTransaction rolls EVERYTHING back
        assertTrue(db.debtDao().observeAll().first().isEmpty())
        assertTrue(db.entryDao().observeAll().first().isEmpty())
    }

    @Test
    fun databaseRefusesToDeleteSomeoneWithHistory() = runTest {
        val ahmed = people.addPerson("Ahmed")
        people.createDebt(ahmed, DebtDirection.LENT, cashId, today, DebtMath.planOneTime(1_000_00, null))
        try {
            db.personDao().delete(db.personDao().get(ahmed)!!)
            fail("Deleting a person with entries must be refused")
        } catch (expected: SQLiteConstraintException) { }
        assertNotNull(db.personDao().get(ahmed))
    }

    @Test
    fun deletingADebtRemovesItsEntriesAndInstallments() = runTest {
        val ahmed = people.addPerson("Ahmed")
        val debtId = people.createDebt(ahmed, DebtDirection.LENT, cashId, today, DebtMath.planOneTime(1_000_00, null))
        people.recordRepayment(debtId, 400_00, cashId, today)

        people.deleteDebt(debtId)
        assertNull(db.debtDao().get(debtId))
        assertTrue(db.entryDao().getForDebt(debtId).isEmpty())
        assertEquals(0L, cashBalance())
    }

    // ---------- Tasks ----------

    @Test
    fun tasksCanBeDoneAndUndone() = runTest {
        val listId = tasks.lists.first().first().id
        val id = tasks.addTask(Task(listId = listId, title = "  Submit assignment  "))
        var task = db.taskDao().get(id)!!
        assertEquals("Submit assignment", task.title) // trimmed

        tasks.setDone(task, true)
        task = db.taskDao().get(id)!!
        assertNotNull(task.completedAt)

        tasks.setDone(task, false)
        assertNull(db.taskDao().get(id)!!.completedAt)
    }

    @Test
    fun deletingAParentTaskDeletesItsSubtasks() = runTest {
        val listId = tasks.lists.first().first().id
        val parent = tasks.addTask(Task(listId = listId, title = "Trip"))
        val child = tasks.addTask(Task(listId = listId, parentId = parent, title = "Book bus"))
        tasks.deleteTask(db.taskDao().get(parent)!!)
        assertNull(db.taskDao().get(child))
    }
}
