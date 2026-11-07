package com.umar.tailly.data.local

/*
 * ENUMS: fixed lists of choices.
 * Room saves an enum as its NAME ("CASH"), not its position (0). That matters:
 * if we ever reorder or add values, old saved data still means the same thing.
 */

enum class AccountType { CASH, BANK }

enum class CategoryKind { INCOME, EXPENSE }

/**
 * Every kind of money movement, and which way it moves the balance:
 * +1 = money comes in, -1 = money goes out, 0 = moves between your own accounts.
 */
enum class EntryType(val balanceSign: Int) {
    INCOME(+1),     // salary, client payment
    EXPENSE(-1),    // spending
    LENT(-1),       // I gave money to someone (they owe me)
    BORROWED(+1),   // someone gave me money (I owe them)
    GOT_BACK(+1),   // someone repaid me
    PAID_BACK(-1),  // I repaid someone
    TRANSFER(0),    // e.g. ATM withdrawal: Bank -> Cash. Total stays the same.
}

/** Which way a debt goes. */
enum class DebtDirection {
    LENT,      // they owe me
    BORROWED,  // I owe them
}

enum class Frequency { WEEKLY, MONTHLY }

/** When to remind about a due date (debts and tasks). */
enum class ReminderOption {
    NONE,
    AT_TIME,      // tasks only: at the task's set time
    ON_DUE_DATE,
    DAY_BEFORE,
    WEEK_BEFORE,
    MONTHLY,      // long-term debts: a reminder every month until it's due
}
