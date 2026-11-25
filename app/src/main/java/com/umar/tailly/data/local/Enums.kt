package com.umar.tailly.data.local

/*
 * ENUMS: fixed lists of choices.
 * Room saves an enum as its NAME ("CASH"), not its position (0). That matters:
 * if we ever reorder or add values, old saved data still means the same thing.
 */

enum class AccountType { CASH, BANK }

/** Card colours the user can pick for an account (AccountCard in Figma). */
enum class AccountColour { PURPLE, RED, ORANGE, TEAL }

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
    /** Balance check "Not recorded" fixes: correct a balance with no category (kept out of Insights). */
    ADJUSTMENT_IN(+1),
    ADJUSTMENT_OUT(-1),
}

/** Money coming back on a debt: "I got back" or "I paid back" (not the original lending/borrowing). */
val EntryType.isRepayment: Boolean get() = this == EntryType.GOT_BACK || this == EntryType.PAID_BACK

/** Which way a debt goes. */
enum class DebtDirection {
    LENT,      // they owe me
    BORROWED,  // I owe them
}

/** DAILY and YEARLY are for tasks only; debts are paid in WEEKLY or MONTHLY installments. Saved by name. */
enum class Frequency { DAILY, WEEKLY, MONTHLY, YEARLY }

/** When to remind about a due date (debts and tasks). */
enum class ReminderOption {
    NONE,
    AT_TIME,      // tasks only: at the task's set time
    ON_DUE_DATE,
    DAY_BEFORE,
    WEEK_BEFORE,
    MONTHLY,      // long-term debts: a reminder every month until it's due
}
