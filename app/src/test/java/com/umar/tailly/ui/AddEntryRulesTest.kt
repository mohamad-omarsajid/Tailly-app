package com.umar.tailly.ui

import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.AccountType
import com.umar.tailly.data.local.Category
import com.umar.tailly.data.local.CategoryKind
import com.umar.tailly.data.local.Debt
import com.umar.tailly.data.local.DebtDirection
import com.umar.tailly.data.local.DebtWithDetails
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.Installment
import com.umar.tailly.data.local.Person
import com.umar.tailly.data.money.AccountBalance
import com.umar.tailly.data.people.DebtMath
import com.umar.tailly.data.people.DebtSummary
import com.umar.tailly.ui.entry.AddEntryArgs
import com.umar.tailly.ui.entry.AddEntryData
import com.umar.tailly.ui.entry.AddEntryForm
import com.umar.tailly.ui.entry.AddEntryRules
import com.umar.tailly.ui.entry.Helper
import com.umar.tailly.ui.entry.PlanSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The Add entry sheet's decisions, checked without a screen. */
class AddEntryRulesTest {

    private val today = LocalDate.of(2026, 11, 9)

    private val cash = Account(id = 1, name = "Cash", type = AccountType.CASH)
    private val bank = Account(id = 2, name = "Meezan Bank", type = AccountType.BANK)
    private val wallet = Account(id = 3, name = "JazzCash", type = AccountType.BANK)
    private val balances = listOf(AccountBalance(cash, 10_000), AccountBalance(bank, 500_000), AccountBalance(wallet, 20_000))

    private val food = Category(id = 10, name = "Food", kind = CategoryKind.EXPENSE)
    private val otherExpense = Category(id = 11, name = "Other", kind = CategoryKind.EXPENSE)
    private val salary = Category(id = 20, name = "Salary", kind = CategoryKind.INCOME)
    private val otherIncome = Category(id = 21, name = "Other income", kind = CategoryKind.INCOME)
    private val categories = mapOf(CategoryKind.EXPENSE to listOf(food, otherExpense), CategoryKind.INCOME to listOf(salary, otherIncome))

    private val ali = Person(id = 1, name = "Ali Khan")
    private val sara = Person(id = 2, name = "Sara")

    private fun debt(
        id: Long,
        personId: Long,
        direction: DebtDirection,
        start: LocalDate,
        amount: Long,
        repaid: Long = 0,
    ) = DebtMath.summarize(
        DebtWithDetails(
            Debt(id = id, personId = personId, direction = direction, principalPaisa = amount, startDate = start),
            listOf(Installment(id = id * 10, debtId = id, number = 1, dueDate = null, amountPaisa = amount)),
            if (repaid > 0) listOf(
                Entry(type = if (direction == DebtDirection.LENT) EntryType.GOT_BACK else EntryType.PAID_BACK,
                    amountPaisa = repaid, date = start, accountId = 1, personId = personId, debtId = id),
            ) else emptyList(),
        ),
        today,
    )

    private fun data(
        debts: List<DebtSummary> = emptyList(),
        editing: Entry? = null,
    ) = AddEntryData(balances, categories, listOf(ali, sara), debts, editing)

    /** A form that is ready to save as an expense of 500, unless a test changes it. */
    private fun form(
        type: EntryType = EntryType.EXPENSE,
        amount: Long? = 50_000,
        accountId: Long? = 1,
        toAccountId: Long? = 2,
        personId: Long? = null,
        expenseCategoryId: Long? = 10,
        incomeCategoryId: Long? = 20,
    ) = AddEntryForm.blank(today).copy(
        type = type, amountPaisa = amount, accountId = accountId, toAccountId = toAccountId, personId = personId,
        expenseCategoryId = expenseCategoryId, incomeCategoryId = incomeCategoryId, initialized = true,
    )

    // â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€ canSave â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

    @Test
    fun noAmountCanNeverBeSaved() {
        for (type in listOf(EntryType.EXPENSE, EntryType.INCOME, EntryType.TRANSFER, EntryType.LENT, EntryType.GOT_BACK)) {
            assertFalse("$type", AddEntryRules.canSave(form(type, amount = null, personId = 1), data()))
        }
    }

    @Test
    fun noAccountCanNeverBeSaved() {
        assertFalse(AddEntryRules.canSave(form(accountId = null), data()))
    }

    @Test
    fun expenseNeedsACategory() {
        assertFalse(AddEntryRules.canSave(form(EntryType.EXPENSE, expenseCategoryId = null), data()))
        assertTrue(AddEntryRules.canSave(form(EntryType.EXPENSE), data()))
    }

    @Test
    fun incomeNeedsItsOwnCategoryNotTheExpenseOne() {
        // A category picked for Expense does not count for Income
        assertFalse(AddEntryRules.canSave(form(EntryType.INCOME, incomeCategoryId = null, expenseCategoryId = 10), data()))
        assertTrue(AddEntryRules.canSave(form(EntryType.INCOME, incomeCategoryId = 20, expenseCategoryId = null), data()))
    }

    @Test
    fun transferNeedsADifferentTargetAccount() {
        assertFalse("no target", AddEntryRules.canSave(form(EntryType.TRANSFER, toAccountId = null), data()))
        assertFalse("same account", AddEntryRules.canSave(form(EntryType.TRANSFER, accountId = 1, toAccountId = 1), data()))
        assertTrue(AddEntryRules.canSave(form(EntryType.TRANSFER, accountId = 1, toAccountId = 2), data()))
    }

    @Test
    fun transferDoesNotNeedACategory() {
        assertTrue(AddEntryRules.canSave(form(EntryType.TRANSFER, expenseCategoryId = null, incomeCategoryId = null), data()))
    }

    @Test
    fun lendingAndBorrowingNeedAPerson() {
        assertFalse(AddEntryRules.canSave(form(EntryType.LENT, personId = null), data()))
        assertFalse(AddEntryRules.canSave(form(EntryType.BORROWED, personId = null), data()))
        assertTrue(AddEntryRules.canSave(form(EntryType.LENT, personId = 1), data()))
        assertTrue(AddEntryRules.canSave(form(EntryType.BORROWED, personId = 1), data()))
    }

    @Test
    fun installmentsNeedAtLeastOnePaisaEach() {
        val f = form(EntryType.LENT, personId = 1).copy(installments = true, plan = PlanSpec(3, Frequency.MONTHLY))
        assertFalse("2 paisa over 3 installments", AddEntryRules.canSave(f.copy(amountPaisa = 2), data()))
        assertTrue("3 paisa over 3 installments", AddEntryRules.canSave(f.copy(amountPaisa = 3), data()))
        // Without installments a tiny amount is fine
        assertTrue(AddEntryRules.canSave(f.copy(installments = false, amountPaisa = 2), data()))
    }

    @Test
    fun aSavedLoanKeepsItsAmount() {
        val loan = Entry(id = 5, type = EntryType.LENT, amountPaisa = 50_000, date = today, accountId = 1, personId = 1, debtId = 100)
        assertTrue(AddEntryRules.canSave(form(EntryType.LENT, amount = 50_000, personId = 1), data(editing = loan)))
        assertFalse(AddEntryRules.canSave(form(EntryType.LENT, amount = 60_000, personId = 1), data(editing = loan)))
    }

    @Test
    fun repaymentNeedsAPerson() {
        val d = data(listOf(debt(100, 1, DebtDirection.LENT, today, 10_000)))
        assertFalse(AddEntryRules.canSave(form(EntryType.GOT_BACK, personId = null, amount = 1_000), d))
    }

    @Test
    fun repaymentWithNoOpenDebtCannotBeSaved() {
        // Ali's loan is already fully repaid, and Sara has no loan at all
        val d = data(listOf(debt(100, 1, DebtDirection.LENT, today, 10_000, repaid = 10_000)))
        assertFalse("settled loan", AddEntryRules.canSave(form(EntryType.GOT_BACK, personId = 1, amount = 1_000), d))
        assertFalse("no loan", AddEntryRules.canSave(form(EntryType.GOT_BACK, personId = 2, amount = 1_000), d))
    }

    @Test
    fun repaymentInTheOtherDirectionDoesNotCount() {
        // I lent to Ali, so "I paid back Ali" has nothing to apply to
        val d = data(listOf(debt(100, 1, DebtDirection.LENT, today, 10_000)))
        assertFalse(AddEntryRules.canSave(form(EntryType.PAID_BACK, personId = 1, amount = 1_000), d))
        assertTrue(AddEntryRules.canSave(form(EntryType.GOT_BACK, personId = 1, amount = 1_000), d))
    }

    @Test
    fun repaymentCanBeAsMuchAsAllTheirOpenLoansTogether() {
        val d = data(listOf(
            debt(100, 1, DebtDirection.LENT, today.minusDays(10), 10_000),
            debt(101, 1, DebtDirection.LENT, today.minusDays(5), 5_000),
        ))
        assertTrue("exactly all", AddEntryRules.canSave(form(EntryType.GOT_BACK, personId = 1, amount = 15_000), d))
        assertFalse("one paisa too much", AddEntryRules.canSave(form(EntryType.GOT_BACK, personId = 1, amount = 15_001), d))
    }

    @Test
    fun editedRepaymentCanBeWhatItsLoanStillNeedsPlusItself() {
        // Loan 10,000, this repayment paid 4,000: 6,000 still open. The most it can become is 10,000.
        val repayment = Entry(id = 7, type = EntryType.GOT_BACK, amountPaisa = 4_000, date = today, accountId = 1, personId = 1, debtId = 100)
        val d = data(listOf(debt(100, 1, DebtDirection.LENT, today, 10_000, repaid = 4_000)), editing = repayment)
        assertEquals(10_000, AddEntryRules.editLimit(repayment, d))
        assertTrue(AddEntryRules.canSave(form(EntryType.GOT_BACK, personId = 1, amount = 10_000), d))
        assertFalse(AddEntryRules.canSave(form(EntryType.GOT_BACK, personId = 1, amount = 10_001), d))
    }

    @Test
    fun editLimitIsUnlimitedWhenTheLoanIsNotFound() {
        val repayment = Entry(id = 7, type = EntryType.GOT_BACK, amountPaisa = 4_000, date = today, accountId = 1, personId = 1, debtId = 999)
        assertEquals(Long.MAX_VALUE, AddEntryRules.editLimit(repayment, data()))
    }

    // â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€ repayment target and totals â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

    @Test
    fun repaymentGoesToTheOldestOpenLoanFirst() {
        val newer = debt(100, 1, DebtDirection.LENT, today.minusDays(2), 10_000)
        val older = debt(101, 1, DebtDirection.LENT, today.minusDays(20), 5_000)
        val d = data(listOf(newer, older))
        assertEquals(101L, AddEntryRules.repayTarget(form(EntryType.GOT_BACK, personId = 1), d)?.details?.debt?.id)
    }

    @Test
    fun theLoanPickedInAppliesToWins() {
        val newer = debt(100, 1, DebtDirection.LENT, today.minusDays(2), 10_000)
        val older = debt(101, 1, DebtDirection.LENT, today.minusDays(20), 5_000)
        val f = form(EntryType.GOT_BACK, personId = 1).copy(chosenDebtId = 100)
        assertEquals(100L, AddEntryRules.repayTarget(f, data(listOf(newer, older)))?.details?.debt?.id)
    }

    @Test
    fun aPickedLoanThatBelongsToSomeoneElseIsIgnored() {
        val alis = debt(100, 1, DebtDirection.LENT, today, 10_000)
        val saras = debt(101, 2, DebtDirection.LENT, today.minusDays(3), 5_000)
        val f = form(EntryType.GOT_BACK, personId = 1).copy(chosenDebtId = 101)
        assertEquals(100L, AddEntryRules.repayTarget(f, data(listOf(alis, saras)))?.details?.debt?.id)
    }

    @Test
    fun settledLoansAreSkippedAndTotalsAddOnlyOpenOnes() {
        val settled = debt(100, 1, DebtDirection.LENT, today.minusDays(30), 8_000, repaid = 8_000)
        val open = debt(101, 1, DebtDirection.LENT, today.minusDays(5), 5_000, repaid = 1_000)
        val borrowed = debt(102, 1, DebtDirection.BORROWED, today.minusDays(5), 9_000) // other direction
        val d = data(listOf(settled, open, borrowed))
        val f = form(EntryType.GOT_BACK, personId = 1)
        assertEquals(101L, AddEntryRules.repayTarget(f, d)?.details?.debt?.id)
        assertEquals(4_000, AddEntryRules.openTotal(f, d))
        // And for "I paid back" the borrowed one is the target
        assertEquals(9_000, AddEntryRules.openTotal(f.copy(type = EntryType.PAID_BACK), d))
    }

    @Test
    fun noPersonMeansNoTarget() {
        val d = data(listOf(debt(100, 1, DebtDirection.LENT, today, 10_000)))
        assertNull(AddEntryRules.repayTarget(form(EntryType.GOT_BACK, personId = null), d))
        assertEquals(0, AddEntryRules.openTotal(form(EntryType.GOT_BACK, personId = null), d))
    }

    // â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€ helper line â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

    private fun helper(f: AddEntryForm, d: AddEntryData = data(), fromBalanceCheck: Boolean = false) =
        AddEntryRules.helper(f, d, fromBalanceCheck, "Expense")

    @Test
    fun noAmountAsksForOne() {
        assertEquals(Helper.NoAmount, helper(form(amount = null)))
    }

    @Test
    fun anAmountOverTheLimitSaysTooLargeNotNoAmount() {
        assertEquals(Helper.TooLarge, helper(form(amount = null).copy(amountTooLarge = true)))
    }

    @Test
    fun expenseShowsWhatIsLeftOrWarnsBelowZero() {
        assertEquals(Helper.LeftAfter("Cash", 5_000), helper(form(amount = 5_000)))
        assertEquals(Helper.BelowZero("Cash", -2_000), helper(form(amount = 12_000)))
    }

    @Test
    fun expenseFromBalanceCheckMatchesTheBank() {
        assertEquals(Helper.MatchesBank("Cash", 5_000), helper(form(amount = 5_000), fromBalanceCheck = true))
    }

    @Test
    fun transferShowsTheSourceBalanceAndNeverTheBalanceCheckLine() {
        assertEquals(Helper.TransferHas("Cash", 10_000), helper(form(EntryType.TRANSFER, amount = 5_000), fromBalanceCheck = true))
        assertEquals(Helper.BelowZero("Cash", -1), helper(form(EntryType.TRANSFER, amount = 10_001)))
    }

    @Test
    fun peopleTypeWithoutAPersonShowsNoLine() {
        assertNull(helper(form(EntryType.LENT, amount = 5_000, personId = null)))
    }

    @Test
    fun lendingShowsWhoWillOweWhat() {
        val h = helper(form(EntryType.LENT, amount = 5_000, personId = 1))
        assertEquals(Helper.PersonNet(moneyIn = false, account = "Cash", firstName = "Ali", netAfter = 5_000, repayment = false, iWasOwed = false), h)
    }

    @Test
    fun installmentHelperShowsTheLastOneThatTakesTheRest() {
        val f = form(EntryType.LENT, amount = 10_000, personId = 1).copy(installments = true, plan = PlanSpec(3, Frequency.WEEKLY))
        val h = helper(f) as Helper.Installments
        assertEquals(3, h.count)
        assertEquals(Frequency.WEEKLY, h.frequency)
        // Each one is what DebtMath says, and the three add up to the full amount
        assertEquals(DebtMath.regularInstallment(10_000, 3), h.eachPaisa)
        assertEquals(10_000, h.eachPaisa * 2 + h.lastPaisa)
        assertEquals(f.firstDue, h.firstDue)
    }

    @Test
    fun repaymentOfASingleLoanTooBigSaysTooMuchForThatLoan() {
        val d = data(listOf(debt(100, 1, DebtDirection.LENT, today, 10_000)))
        assertEquals(Helper.TooMuch(10_000), helper(form(EntryType.GOT_BACK, amount = 10_001, personId = 1), d))
    }

    @Test
    fun repaymentOverSeveralLoansSaysTooMuchForEverythingTheyOwe() {
        val d = data(listOf(
            debt(100, 1, DebtDirection.LENT, today.minusDays(9), 10_000),
            debt(101, 1, DebtDirection.LENT, today.minusDays(3), 5_000),
        ))
        assertEquals(Helper.TooMuchTotal(15_000), helper(form(EntryType.GOT_BACK, amount = 15_001, personId = 1), d))
        // Within the total it is fine: a normal people line
        assertTrue(helper(form(EntryType.GOT_BACK, amount = 15_000, personId = 1), d) is Helper.PersonNet)
    }

    @Test
    fun editingShowsTheNameAndAccount() {
        val e = Entry(id = 1, type = EntryType.EXPENSE, amountPaisa = 5_000, date = today, accountId = 1, categoryId = 10, title = "Lunch")
        assertEquals(Helper.Editing("Lunch", "Cash"), helper(form(amount = 5_000), data(editing = e)))
    }

    @Test
    fun editingWithoutATitleFallsBackToCategoryThenPersonThenTypeName() {
        val e = Entry(id = 1, type = EntryType.EXPENSE, amountPaisa = 5_000, date = today, accountId = 1, categoryId = 10, title = "")
        assertEquals(Helper.Editing("Food", "Cash"), helper(form(amount = 5_000), data(editing = e)))
        // Transfers have no category: with a person it would be the person, otherwise the type word
        val t = e.copy(type = EntryType.TRANSFER, categoryId = null)
        assertEquals(Helper.Editing("Expense", "Cash"), helper(form(EntryType.TRANSFER, amount = 5_000), data(editing = t)))
        assertEquals(Helper.Editing("Sara", "Cash"), helper(form(EntryType.TRANSFER, amount = 5_000, personId = 2), data(editing = t)))
    }

    @Test
    fun aLoanAmountThatChangedInEditSaysLocked() {
        val loan = Entry(id = 5, type = EntryType.BORROWED, amountPaisa = 50_000, date = today, accountId = 1, personId = 1, debtId = 100)
        assertEquals(Helper.AmountLocked, helper(form(EntryType.BORROWED, amount = 60_000, personId = 1), data(editing = loan)))
        // Same amount: the normal editing line
        assertTrue(helper(form(EntryType.BORROWED, amount = 50_000, personId = 1), data(editing = loan)) is Helper.Editing)
    }

    @Test
    fun lockedWinsOverNoAmountOnlyWhenThereIsAnAmount() {
        val loan = Entry(id = 5, type = EntryType.LENT, amountPaisa = 50_000, date = today, accountId = 1, personId = 1, debtId = 100)
        assertEquals(Helper.NoAmount, helper(form(EntryType.LENT, amount = null, personId = 1), data(editing = loan)))
    }

    @Test
    fun editedRepaymentTooBigSaysTooMuchWithItsLimit() {
        val repayment = Entry(id = 7, type = EntryType.GOT_BACK, amountPaisa = 4_000, date = today, accountId = 1, personId = 1, debtId = 100)
        val d = data(listOf(debt(100, 1, DebtDirection.LENT, today, 10_000, repaid = 4_000)), editing = repayment)
        assertEquals(Helper.TooMuch(10_000), helper(form(EntryType.GOT_BACK, amount = 10_500, personId = 1), d))
    }

    // â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€ building the saved entries â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

    private val oldExpense = Entry(
        id = 9, type = EntryType.EXPENSE, amountPaisa = 5_000, date = today.minusDays(1), accountId = 1, categoryId = 10,
        personId = 2, title = "Lunch", note = "old note",
    )

    @Test
    fun editedExpenseUsesTheTypedTextAsItsTitleAndKeepsTheNote() {
        val f = form(amount = 7_000, accountId = 2, personId = 2).copy(note = "Dinner", date = today)
        val e = AddEntryRules.editedEntry(oldExpense, f, 7_000)
        assertEquals(9L, e.id)
        assertEquals(7_000, e.amountPaisa)
        assertEquals(2L, e.accountId)
        assertEquals(today, e.date)
        assertEquals("Dinner", e.title)
        assertEquals("old note", e.note)
        assertEquals(10L, e.categoryId)
        assertEquals(2L, e.personId)
    }

    @Test
    fun editedTransferClearsPersonAndCategoryAndKeepsTheTarget() {
        val f = form(EntryType.TRANSFER, accountId = 1, toAccountId = 3, personId = 2).copy(note = "ATM")
        val e = AddEntryRules.editedEntry(oldExpense, f, 5_000)
        assertEquals(EntryType.TRANSFER, e.type)
        assertEquals(3L, e.toAccountId)
        assertNull(e.personId)
        assertNull(e.categoryId)
        assertEquals("ATM", e.title)
    }

    @Test
    fun editedExpenseDropsATransferTarget() {
        val oldTransfer = oldExpense.copy(type = EntryType.TRANSFER, toAccountId = 2, categoryId = null, personId = null)
        val f = form(EntryType.EXPENSE, accountId = 1, toAccountId = 2).copy(note = "Lunch")
        val e = AddEntryRules.editedEntry(oldTransfer, f, 5_000)
        assertNull(e.toAccountId)
        assertEquals(10L, e.categoryId)
    }

    @Test
    fun editedIncomeTakesTheIncomeCategory() {
        val f = form(EntryType.INCOME, incomeCategoryId = 21, expenseCategoryId = 10).copy(note = "Bonus")
        val e = AddEntryRules.editedEntry(oldExpense, f, 5_000)
        assertEquals(21L, e.categoryId)
    }

    @Test
    fun editedPeopleEntryKeepsItsTitleAndCategoryAndWritesTheNote() {
        val oldLoan = Entry(id = 5, type = EntryType.LENT, amountPaisa = 50_000, date = today, accountId = 1, personId = 1, debtId = 100,
            title = "Loan to Ali", note = "before", categoryId = null)
        val f = form(EntryType.LENT, amount = 50_000, personId = 1).copy(note = "for the bike", date = today.minusDays(2))
        val e = AddEntryRules.editedEntry(oldLoan, f, 50_000)
        assertEquals("Loan to Ali", e.title)
        assertEquals("for the bike", e.note)
        assertNull(e.categoryId)
        assertEquals(100L, e.debtId)
        assertEquals(today.minusDays(2), e.date)
        assertNull(e.toAccountId)
    }

    @Test
    fun newExpenseCarriesOnlyItsCategoryNotTheOtherOne() {
        val n = AddEntryRules.newEntry(form(EntryType.EXPENSE, expenseCategoryId = 10, incomeCategoryId = 20), data(), 5_000, 1, taskId = 77)
        assertEquals(10L, n.categoryId)
        assertEquals(77L, n.taskId)
        assertEquals("", n.note)
        assertNull(n.installmentCount)
    }

    @Test
    fun newTransferHasNoCategory() {
        val n = AddEntryRules.newEntry(form(EntryType.TRANSFER), data(), 5_000, 1, null)
        assertNull(n.categoryId)
        assertEquals(2L, n.toAccountId)
    }

    @Test
    fun newLoanWithInstallmentsCarriesThePlan() {
        val f = form(EntryType.LENT, personId = 1).copy(installments = true, plan = PlanSpec(4, Frequency.WEEKLY), dueDate = today.plusDays(3))
        val n = AddEntryRules.newEntry(f, data(), 40_000, 1, null)
        assertEquals(4, n.installmentCount)
        assertEquals(Frequency.WEEKLY, n.installmentFrequency)
        assertEquals(f.firstDue, n.firstDue)
        assertEquals(today.plusDays(3), n.dueDate)
    }

    @Test
    fun newRepaymentPointsAtTheChosenLoanOrTheOldestOne() {
        val newer = debt(100, 1, DebtDirection.LENT, today.minusDays(2), 10_000)
        val older = debt(101, 1, DebtDirection.LENT, today.minusDays(20), 5_000)
        val d = data(listOf(newer, older))
        val f = form(EntryType.GOT_BACK, personId = 1)
        assertEquals(101L, AddEntryRules.newEntry(f, d, 1_000, 1, null).repayDebtId)
        assertEquals(100L, AddEntryRules.newEntry(f.copy(chosenDebtId = 100), d, 1_000, 1, null).repayDebtId)
    }

    // â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€ starting values â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

    private val noArgs = AddEntryArgs()

    @Test
    fun aNewEntryStartsOnTheFirstAccountAndFilesUnderOther() {
        val f = AddEntryRules.startingForm(AddEntryForm.blank(today), data(), noArgs)
        assertTrue(f.initialized)
        assertEquals(EntryType.EXPENSE, f.type)
        assertEquals(1L, f.accountId)
        assertEquals(11L, f.expenseCategoryId) // "Other"
        assertEquals(21L, f.incomeCategoryId)  // "Other income"
        assertEquals(2L, f.toAccountId)        // first account that is not the From one
        assertEquals("", f.note)
    }

    @Test
    fun withoutAnOtherCategoryTheLastOneIsUsed() {
        val d = data().copy(categories = mapOf(CategoryKind.EXPENSE to listOf(food, salary.copy(id = 12, name = "Bills")), CategoryKind.INCOME to emptyList()))
        val f = AddEntryRules.startingForm(AddEntryForm.blank(today), d, noArgs)
        assertEquals(12L, f.expenseCategoryId)
        assertNull(f.incomeCategoryId)
    }

    @Test
    fun aCategoryFromTheArgumentsIsKeptAndPutOnTheRightSide() {
        val inc = AddEntryRules.startingForm(AddEntryForm.blank(today), data(), noArgs.copy(categoryId = 20))
        assertEquals(20L, inc.incomeCategoryId)
        assertEquals(11L, inc.expenseCategoryId)
        val exp = AddEntryRules.startingForm(AddEntryForm.blank(today), data(), noArgs.copy(categoryId = 10))
        assertEquals(10L, exp.expenseCategoryId)
    }

    @Test
    fun anAccountThatDoesNotExistFallsBackToTheFirstOne() {
        val f = AddEntryRules.startingForm(AddEntryForm.blank(today), data(), noArgs.copy(accountId = 999))
        assertEquals(1L, f.accountId)
        val g = AddEntryRules.startingForm(AddEntryForm.blank(today), data(), noArgs.copy(accountId = 3))
        assertEquals(3L, g.accountId)
    }

    @Test
    fun argumentsFillTheTypePersonAndNote() {
        val f = AddEntryRules.startingForm(
            AddEntryForm.blank(today), data(),
            noArgs.copy(type = EntryType.PAID_BACK, personId = 2, title = "Electricity"),
        )
        assertEquals(EntryType.PAID_BACK, f.type)
        assertEquals(EntryType.PAID_BACK, f.lastPeopleType)
        assertEquals(2L, f.personId)
        assertEquals("Electricity", f.note)
    }

    @Test
    fun aMissingSpendStartsWithTheBalanceCheckNote() {
        val f = AddEntryRules.startingForm(AddEntryForm.blank(today), data(), noArgs.copy(fromBalanceCheck = true, balanceCheckNote = "Balance check"))
        assertEquals("Balance check", f.note)
        // An explicit title wins
        val g = AddEntryRules.startingForm(AddEntryForm.blank(today), data(), noArgs.copy(fromBalanceCheck = true, balanceCheckNote = "Balance check", title = "Rent"))
        assertEquals("Rent", g.note)
    }

    @Test
    fun startingFromAnEditFillsEverythingFromTheEntry() {
        val e = Entry(id = 3, type = EntryType.INCOME, amountPaisa = 90_000, date = today.minusDays(4), accountId = 2, categoryId = 20, title = "Salary Oct", note = "n")
        val f = AddEntryRules.startingForm(AddEntryForm.blank(today), data(editing = e), noArgs.copy(entryId = 3))
        assertEquals(EntryType.INCOME, f.type)
        assertEquals(90_000L, f.amountPaisa)
        assertEquals(today.minusDays(4), f.date)
        assertEquals(2L, f.accountId)
        assertEquals(20L, f.incomeCategoryId)
        assertEquals("Salary Oct", f.note)
    }

    @Test
    fun editingFillsTheNoteFromTheNoteWhenThereIsNoTitle() {
        val e = Entry(id = 3, type = EntryType.EXPENSE, amountPaisa = 1_000, date = today, accountId = 1, categoryId = 10, title = "", note = "only a note")
        assertEquals("only a note", AddEntryRules.startingForm(AddEntryForm.blank(today), data(editing = e), noArgs).note)
    }

    @Test
    fun editingAPeopleEntryUsesTheNoteNotTheTitle() {
        val e = Entry(id = 3, type = EntryType.LENT, amountPaisa = 1_000, date = today, accountId = 1, personId = 1, debtId = 100, title = "Loan to Ali", note = "bike")
        val f = AddEntryRules.startingForm(AddEntryForm.blank(today), data(editing = e), noArgs)
        assertEquals("bike", f.note)
        assertEquals(EntryType.LENT, f.lastPeopleType)
        assertEquals(100L, f.chosenDebtId)
    }

    @Test
    fun editingATransferKeepsItsTargetUnlessItClashes() {
        val e = Entry(id = 3, type = EntryType.TRANSFER, amountPaisa = 1_000, date = today, accountId = 1, toAccountId = 3)
        assertEquals(3L, AddEntryRules.startingForm(AddEntryForm.blank(today), data(editing = e), noArgs).toAccountId)
    }

    @Test
    fun toAccountIsRepairedWhenItEqualsFromOrIsGone() {
        val d = data()
        assertEquals(2L, AddEntryRules.ensureToAccount(form(accountId = 1, toAccountId = 1), d).toAccountId)
        assertEquals(1L, AddEntryRules.ensureToAccount(form(accountId = 2, toAccountId = 999), d).toAccountId)
        assertNull(AddEntryRules.ensureToAccount(form(accountId = 1, toAccountId = null), d.copy(balances = balances.take(1))).toAccountId)
        // A good one is left alone
        assertEquals(3L, AddEntryRules.ensureToAccount(form(accountId = 1, toAccountId = 3), d).toAccountId)
    }

    // â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€ changing the form â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

    @Test
    fun anExistingMoneyEntryCanSwapAmongIncomeExpenseAndTransferButNotBecomeAPeopleEntry() {
        val e = oldExpense
        assertTrue(AddEntryRules.canSwitchType(e, EntryType.INCOME))
        assertTrue(AddEntryRules.canSwitchType(e, EntryType.TRANSFER))
        assertFalse(AddEntryRules.canSwitchType(e, EntryType.LENT))
        val f = form()
        assertEquals(EntryType.EXPENSE, AddEntryRules.switchType(f, e, EntryType.GOT_BACK).type)
    }

    @Test
    fun anExistingPeopleEntryCannotChangeType() {
        val loan = Entry(id = 5, type = EntryType.LENT, amountPaisa = 1, date = today, accountId = 1, personId = 1)
        assertFalse(AddEntryRules.canSwitchType(loan, EntryType.BORROWED))
        assertFalse(AddEntryRules.canSwitchType(loan, EntryType.EXPENSE))
    }

    @Test
    fun aNewEntryCanBecomeAnything() {
        assertTrue(EntryType.values().all { AddEntryRules.canSwitchType(null, it) })
    }

    @Test
    fun switchingTypeForgetsTheLoanPickedAndRemembersThePeopleType() {
        val f = form(EntryType.GOT_BACK, personId = 1).copy(chosenDebtId = 101, lastPeopleType = EntryType.GOT_BACK)
        val toExpense = AddEntryRules.switchType(f, null, EntryType.EXPENSE)
        assertNull(toExpense.chosenDebtId)
        // Going to a money type keeps the last people type for the People tab
        assertEquals(EntryType.GOT_BACK, toExpense.lastPeopleType)
        val toBorrowed = AddEntryRules.switchType(f, null, EntryType.BORROWED)
        assertEquals(EntryType.BORROWED, toBorrowed.lastPeopleType)
    }

    @Test
    fun pickingTheToAccountAsFromMovesToAway() {
        val f = form(EntryType.TRANSFER, accountId = 1, toAccountId = 2)
        val pick = AddEntryRules.pickAccount(f, data(), 2)
        assertEquals(2L, pick.form.accountId)
        assertEquals(1L, pick.form.toAccountId) // the first account that is not 2
        assertEquals(AddEntryRules.MovedSide.TO, pick.movedSide)
    }

    @Test
    fun pickingADifferentFromAccountMovesNothing() {
        val f = form(EntryType.TRANSFER, accountId = 1, toAccountId = 2)
        val pick = AddEntryRules.pickAccount(f, data(), 3)
        assertEquals(3L, pick.form.accountId)
        assertEquals(2L, pick.form.toAccountId)
        assertNull(pick.movedSide)
    }

    @Test
    fun pickingAnAccountOnAnExpenseNeverMentionsASwap() {
        // Expense: toAccountId is not shown, so a "clash" with it is nothing to tell the user
        val pick = AddEntryRules.pickAccount(form(EntryType.EXPENSE, accountId = 1, toAccountId = 2), data(), 2)
        assertEquals(2L, pick.form.accountId)
        assertNull(pick.movedSide)
        // ... but a To that now equals From is repaired for later
        assertEquals(1L, pick.form.toAccountId)
    }

    @Test
    fun pickingTheFromAccountAsToSwapsThem() {
        val f = form(EntryType.TRANSFER, accountId = 1, toAccountId = 2)
        val pick = AddEntryRules.pickToAccount(f, 1)
        assertEquals(2L, pick.form.accountId)
        assertEquals(1L, pick.form.toAccountId)
        assertEquals(AddEntryRules.MovedSide.FROM, pick.movedSide)
    }

    @Test
    fun pickingAnotherToAccountChangesOnlyTo() {
        val pick = AddEntryRules.pickToAccount(form(EntryType.TRANSFER, accountId = 1, toAccountId = 2), 3)
        assertEquals(1L, pick.form.accountId)
        assertEquals(3L, pick.form.toAccountId)
        assertNull(pick.movedSide)
    }

    // â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€ closing â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

    @Test
    fun closingAsksOnlyWhenThereIsSomethingToLose() {
        assertFalse("new, nothing typed", AddEntryRules.hasUnsavedInput(null, null))
        assertTrue("new, typed", AddEntryRules.hasUnsavedInput(100, null))
        assertFalse("edit, unchanged", AddEntryRules.hasUnsavedInput(5_000, oldExpense))
        assertTrue("edit, changed", AddEntryRules.hasUnsavedInput(6_000, oldExpense))
        assertTrue("edit, amount cleared", AddEntryRules.hasUnsavedInput(null, oldExpense))
    }

    // â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€ names â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

    @Test
    fun titleFallbackIsCategoryThenPersonThenTypeWord() {
        assertEquals("Food", AddEntryRules.titleFallback(form(EntryType.EXPENSE), data(), "Expense"))
        assertEquals("Salary", AddEntryRules.titleFallback(form(EntryType.INCOME), data(), "Income"))
        assertEquals("Ali Khan", AddEntryRules.titleFallback(form(EntryType.LENT, personId = 1), data(), "I lent"))
        assertEquals("I lent", AddEntryRules.titleFallback(form(EntryType.LENT, personId = null), data(), "I lent"))
        assertEquals("Transfer", AddEntryRules.titleFallback(form(EntryType.TRANSFER), data(), "Transfer"))
    }
}
