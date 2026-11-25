package com.umar.tailly

import android.content.Intent
import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.AccountColour
import com.umar.tailly.data.local.AccountType
import com.umar.tailly.data.local.CategoryKind
import com.umar.tailly.data.local.DebtDirection
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.Task
import com.umar.tailly.data.local.TaskList
import com.umar.tailly.data.money.MoneyMath
import com.umar.tailly.data.people.PlannedInstallment
import com.umar.tailly.security.AppLock
import kotlinx.coroutines.flow.first
import java.time.LocalDate

/**
 * DEBUG BUILDS ONLY (this file lives in src/debug; src/release has an empty twin).
 *
 * Fills a fresh install with the sample data from the Figma file (Omar, Meezan Bank, JazzCash...),
 * so the emulator shows the same screens as the design. It runs only when asked:
 *
 *   adb shell am start -n com.umar.tailly/.MainActivity --ez seed_demo true
 *
 * and only if there is no profile yet, so it never touches real data.
 * Dates are relative to today, so "Due today" is always today.
 */
object DemoData {

    const val EXTRA = "seed_demo"

    /** Debug preview runs: `--ez demo_unlock true` opens straight to Home without the PIN pad. */
    const val UNLOCK_EXTRA = "demo_unlock"

    suspend fun seedIfRequested(app: TaillyApp, intent: Intent?): Boolean {
        if (intent?.getBooleanExtra(UNLOCK_EXTRA, false) == true) AppLock.unlock()
        if (intent?.getBooleanExtra(EXTRA, false) != true) return false
        if (app.profileStore.profile.first() != null) return false
        seed(app)
        AppLock.unlock()
        return true
    }

    private fun rs(rupees: Long) = rupees * 100

    private suspend fun seed(app: TaillyApp) {
        val db = app.database
        val today = LocalDate.now()
        val accounts = db.accountDao()
        val categories = db.categoryDao()

        // ── Accounts: the starter Cash and Bank become Cash and Easypaisa, then JazzCash and Meezan ──
        val starter = accounts.observeActive().first()
        val cashId = starter.first { it.type == AccountType.CASH }.id
        val easypaisaId = starter.first { it.type == AccountType.BANK }.id
        accounts.update(accounts.get(easypaisaId)!!.copy(name = "Easypaisa"))
        val jazzId = accounts.insert(Account(name = "JazzCash", type = AccountType.BANK))
        val meezanId = accounts.insert(Account(name = "Meezan Bank", type = AccountType.BANK))

        suspend fun cat(name: String, kind: CategoryKind) = categories.findByName(name, kind)!!.id
        val food = cat("Food", CategoryKind.EXPENSE)
        val transport = cat("Transport", CategoryKind.EXPENSE)
        val bills = cat("Bills", CategoryKind.EXPENSE)
        val shopping = cat("Shopping", CategoryKind.EXPENSE)
        val health = cat("Health", CategoryKind.EXPENSE)
        val other = cat("Other", CategoryKind.EXPENSE)
        val family = cat("Family", CategoryKind.EXPENSE)
        val freelance = cat("Freelance", CategoryKind.INCOME)
        val teaching = cat("Teaching", CategoryKind.INCOME)

        // ── People and debts (started last month) ──
        val people = app.peopleRepository
        val ali = people.addPerson("Ali Raza")
        val hamza = people.addPerson("Hamza Khan")
        val sara = people.addPerson("Sara")
        people.createDebt(ali, DebtDirection.LENT, meezanId, today.minusDays(40),
            listOf(PlannedInstallment(1, today.plusDays(20), rs(5_000))))
        people.createDebt(hamza, DebtDirection.LENT, cashId, today.minusDays(35),
            listOf(PlannedInstallment(1, today.minusDays(5), rs(2_000))))
        people.createDebt(sara, DebtDirection.BORROWED, jazzId, today.minusDays(30),
            listOf(PlannedInstallment(1, today.plusDays(30), rs(2_000))))

        // ── This month's money. Same-day entries are added oldest first (Recent shows newest first). ──
        val money = app.moneyRepository
        suspend fun expense(daysAgo: Long, title: String, rupees: Long, category: Long, account: Long) =
            money.addEntry(Entry(type = EntryType.EXPENSE, title = title, amountPaisa = rs(rupees),
                date = today.minusDays(daysAgo), categoryId = category, accountId = account))
        suspend fun income(daysAgo: Long, title: String, rupees: Long, category: Long, account: Long) =
            money.addEntry(Entry(type = EntryType.INCOME, title = title, amountPaisa = rs(rupees),
                date = today.minusDays(daysAgo), categoryId = category, accountId = account))

        income(10, "Tuition fees", 20_000, teaching, meezanId)
        expense(8, "Family dinner", 3_000, food, meezanId)
        expense(7, "Bus pass", 1_000, transport, easypaisaId)
        expense(6, "Mobile package", 1_500, other, jazzId)
        expense(5, "Breakfast", 900, food, cashId)
        expense(4, "Pharmacy", 1_800, health, cashId)
        expense(3, "Dinner", 1_850, food, easypaisaId)
        expense(2, "Petrol", 1_200, transport, cashId)
        money.addEntry(Entry(type = EntryType.TRANSFER, title = "ATM withdrawal", amountPaisa = rs(10_000),
            date = today.minusDays(1), accountId = meezanId, toAccountId = cashId))
        expense(1, "Electricity bill", 4_300, bills, meezanId)
        expense(1, "Groceries", 2_150, shopping, jazzId)
        income(0, "Logo design client", 25_000, freelance, meezanId)
        expense(0, "Rickshaw", 300, transport, cashId)
        expense(0, "Lunch with friends", 450, food, cashId)

        // ── Opening balances chosen so today's balances match the design ──
        val targets = mapOf(cashId to 4_100L, easypaisaId to 3_900L, jazzId to 12_250L, meezanId to 100_084L)
        val checked = mapOf(cashId to 1L, easypaisaId to 3L, jazzId to 0L, meezanId to 3L)
        val looks = mapOf(
            cashId to (AccountColour.ORANGE to "In wallet"),
            easypaisaId to (AccountColour.TEAL to "0345 ✱✱✱✱✱✱✱"),
            jazzId to (AccountColour.RED to "0300 ✱✱✱✱✱✱✱"),
            meezanId to (AccountColour.PURPLE to "• • • •    5678"),
        )
        val icons = mapOf(cashId to "wallet", easypaisaId to "device_mobile", jazzId to "device_mobile", meezanId to "bank")
        val usedFor = mapOf(cashId to "Daily spending", easypaisaId to "Transport and top-ups", jazzId to "Bills and family", meezanId to "Salary and bills")
        val allEntries = db.entryDao().observeAll().first()
        for ((id, target) in targets) {
            val account = accounts.get(id)!!.copy(openingBalancePaisa = 0)
            val movement = MoneyMath.balanceOf(account, allEntries)
            val (colour, number) = looks.getValue(id)
            accounts.update(account.copy(
                openingBalancePaisa = rs(target) - movement,
                colour = colour,
                numberLabel = number,
                lastCheckedOn = today.minusDays(checked.getValue(id)),
                icon = icons.getValue(id),
                usedFor = usedFor.getValue(id),
                // Made-up sample details (debug demo only)
                mobileNumber = when (id) { easypaisaId -> "03451234567"; jazzId -> "03001234567"; else -> "" },
                accountNumber = if (id == meezanId) "0101234567895678" else "",
                iban = if (id == meezanId) "PK36MEZN0001010123456789" else "",
            ))
        }

        // ── Archived things (Figma "Settings · Archived": 1 account, 2 categories, 1 person) ──
        accounts.insert(Account(name = "UBL", type = AccountType.BANK, isArchived = true, colour = AccountColour.TEAL))
        categories.insert(com.umar.tailly.data.local.Category(name = "Gym", kind = CategoryKind.EXPENSE, sortOrder = 20, isArchived = true, icon = "heartbeat"))
        categories.insert(com.umar.tailly.data.local.Category(name = "Subscriptions", kind = CategoryKind.EXPENSE, sortOrder = 21, isArchived = true, icon = "film_slate"))
        categories.insert(com.umar.tailly.data.local.Category(name = "Sadqa", kind = CategoryKind.EXPENSE, sortOrder = 8, icon = "hand_heart"))
        db.personDao().insert(com.umar.tailly.data.local.Person(name = "Usman", isArchived = true))

        // ── Task lists and tasks ──
        val taskDao = db.taskDao()
        val lists = taskDao.observeLists().first()
        val personal = lists.first().id
        db.openHelper.writableDatabase.execSQL("UPDATE task_lists SET name = 'Personal' WHERE id = $personal")
        val university = taskDao.insertList(TaskList(name = "University", sortOrder = 1))
        val work = taskDao.insertList(TaskList(name = "Work", sortOrder = 2))
        val nextMonth = today.plusMonths(1)
        listOf(
            Task(listId = personal, title = "Brother's allowance", dueDate = today.minusDays(2), isStarred = true,
                amountPaisa = rs(500), accountId = jazzId, repeat = Frequency.MONTHLY, sortOrder = 0, categoryId = family),
            Task(listId = personal, title = "Internet bill", dueDate = today,
                amountPaisa = rs(3_200), accountId = jazzId, repeat = Frequency.MONTHLY, sortOrder = 1, categoryId = bills,
                notes = "PTCL Flash Fiber. Customer ID 4521 8890."),
            Task(listId = university, title = "Submit Android assignment", dueDate = today, dueTimeMinutes = 17 * 60, sortOrder = 0),
            Task(listId = work, title = "Review freelance invoice", dueDate = today, dueTimeMinutes = 19 * 60, sortOrder = 0),
            Task(listId = personal, title = "Call Ali about the installment", dueDate = today.plusDays(1), dueTimeMinutes = 10 * 60, sortOrder = 2),
            // Must-pays already paid this month: ticking moved them on to next month
            Task(listId = personal, title = "Electricity bill", dueDate = nextMonth.withDayOfMonth(minOf(8, nextMonth.lengthOfMonth())),
                amountPaisa = rs(4_300), accountId = meezanId, repeat = Frequency.MONTHLY, sortOrder = 3, categoryId = bills, lastDoneAt = System.currentTimeMillis()),
            Task(listId = personal, title = "Mobile package", dueDate = nextMonth.withDayOfMonth(minOf(5, nextMonth.lengthOfMonth())),
                amountPaisa = rs(1_500), accountId = jazzId, repeat = Frequency.MONTHLY, sortOrder = 4, categoryId = other, lastDoneAt = System.currentTimeMillis()),
            Task(listId = personal, title = "Renew CNIC", dueDate = today.plusDays(11), isStarred = true, sortOrder = 6),
            Task(listId = personal, title = "Freelance invoice", dueDate = nextMonth.withDayOfMonth(1),
                amountPaisa = rs(25_000), accountId = meezanId, repeat = Frequency.MONTHLY, moneyIn = true, sortOrder = 7, categoryId = freelance),
        ).forEach { taskDao.insert(it) }

        // A task with subtasks: one still to do, one done
        val groceries = taskDao.insert(Task(listId = personal, title = "Plan Saturday groceries", dueDate = today.plusDays(5), sortOrder = 5))
        taskDao.insert(Task(listId = personal, parentId = groceries, title = "Rice and daal", dueDate = today.plusDays(5), sortOrder = 0))
        taskDao.insert(Task(listId = personal, parentId = groceries, title = "Fruit", sortOrder = 1,
            completedAt = System.currentTimeMillis() - 3_600_000))

        // Finished earlier: they go in "Completed (4)"
        listOf("Return library book", "Book dentist", "Buy phone charger", "Send CV to Arbisoft").forEachIndexed { i, title ->
            taskDao.insert(Task(listId = personal, title = title, completedAt = System.currentTimeMillis() - (i + 1) * 86_400_000L))
        }

        // ── Profile last: it's what tells MainActivity setup is done ──
        app.profileStore.setSpendingLimit(rs(40_000))
        // Today is a check day, so Home shows the Balance check card like the design
        app.profileStore.setBalanceCheckDay(today.dayOfWeek.value)
        app.profileStore.createProfile(name = "Omar", email = "", pin = "1234")
        // The Figma sample photo belongs to the demo profile only; real users see their initials
        app.profileStore.setAvatarUri("android.resource://${app.packageName}/drawable/avatar_sample")
    }
}
