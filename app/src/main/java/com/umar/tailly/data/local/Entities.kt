package com.umar.tailly.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate

/*
 * TABLES (Room "entities"). Each data class = one table, each property = one column.
 *
 * Rules used everywhere:
 * - Money is in PAISA as Long (Rs 150.50 = 15050). Never Double: decimals drift.
 * - Dates are LocalDate (a calendar day, no time). Converters.kt saves them as numbers.
 * - A FOREIGN KEY links a row to a row in another table (an entry -> its account).
 *   RESTRICT = the database refuses to delete a row that others still point to.
 *   CASCADE  = deleting the parent also deletes these rows.
 */

// ───────────────────────────── Money ─────────────────────────────

/** Where money lives: Cash, Bank. */
@Entity(tableName = "accounts")
data class Account(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: AccountType,
    /** Money already in this account when you started using Tailly. */
    val openingBalancePaisa: Long = 0,
    val isArchived: Boolean = false,
    /** The card colour the user picked (v2). */
    @ColumnInfo(defaultValue = "ORANGE")
    val colour: AccountColour = AccountColour.ORANGE,
    /** What the card shows under the balance: "•••• 5678", "0300 •••••••", "In wallet" (v2). */
    @ColumnInfo(defaultValue = "")
    val numberLabel: String = "",
    /** Last day the user matched this balance against their bank app. null = never (v2). */
    val lastCheckedOn: LocalDate? = null,
    /** Icon name, e.g. "bank", "wallet", "device_mobile" (ic_<name>) (v3). null = by type. */
    val icon: String? = null,
    /** "Used for": e.g. "Salary and bills" (v3). */
    @ColumnInfo(defaultValue = "")
    val usedFor: String = "",
    @ColumnInfo(defaultValue = "")
    val note: String = "",
    /** Optional details typed when adding it (v6), spaces removed. Empty = not given. */
    @ColumnInfo(defaultValue = "")
    val mobileNumber: String = "",
    @ColumnInfo(defaultValue = "")
    val accountNumber: String = "",
    @ColumnInfo(defaultValue = "")
    val iban: String = "",
)

/** Groups for income (Salary, Freelance...) and expenses (Food, Transport...). */
@Entity(tableName = "categories")
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kind: CategoryKind,
    val sortOrder: Int = 0,
    val isArchived: Boolean = false,
    /** Icon name, e.g. "fork_knife" (ic_<name>) (v3). null = picked from the name. */
    val icon: String? = null,
    /** Shown as a tile in Home's Quick add (v3). */
    @ColumnInfo(defaultValue = "0")
    val showInQuickAdd: Boolean = false,
)

/**
 * ONE money movement: income, expense, lending, borrowing, a repayment, or a transfer.
 * Balances and totals are always CALCULATED from these rows, never stored separately,
 * so they can never disagree with the history.
 */
@Entity(
    tableName = "entries",
    foreignKeys = [
        ForeignKey(Account::class, ["id"], ["accountId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(Account::class, ["id"], ["toAccountId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(Category::class, ["id"], ["categoryId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(Person::class, ["id"], ["personId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(Debt::class, ["id"], ["debtId"], onDelete = ForeignKey.RESTRICT),
    ],
    // Indexes make lookups by these columns fast (like a book's index)
    indices = [Index("accountId"), Index("toAccountId"), Index("categoryId"), Index("personId"), Index("debtId"), Index("date")],
)
data class Entry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: EntryType,
    /** Always positive. The TYPE decides whether it adds or subtracts. */
    val amountPaisa: Long,
    val date: LocalDate,
    /** The account the money left or arrived in. For a transfer: where it LEFT. */
    val accountId: Long,
    /** Transfers only: where the money ARRIVED. */
    val toAccountId: Long? = null,
    /** Income and expenses only. */
    val categoryId: Long? = null,
    /** Who paid you (income, optional), or who you lent to / borrowed from / repaid. */
    val personId: Long? = null,
    /** Lending, borrowing and repayments: which debt this belongs to. */
    val debtId: Long? = null,
    /** Short name, e.g. "Lunch" or "October salary". */
    val title: String = "",
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

// ───────────────────────────── People & debts ─────────────────────────────

/** Someone you share money with: a friend, client, relative. */
@Entity(tableName = "people")
data class Person(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phone: String = "",
    val note: String = "",
    val isArchived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

/**
 * Money lent or borrowed. Principal only: no interest, by design.
 * The money movement itself is an Entry (type LENT or BORROWED) that points to this debt.
 */
@Entity(
    tableName = "debts",
    foreignKeys = [ForeignKey(Person::class, ["id"], ["personId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("personId")],
)
data class Debt(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val personId: Long,
    val direction: DebtDirection,
    val principalPaisa: Long,
    val startDate: LocalDate,
    /** null = paid back in one go. WEEKLY / MONTHLY = installments. */
    val frequency: Frequency? = null,
    val reminder: ReminderOption = ReminderOption.NONE,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

/**
 * One scheduled part of a debt. EVERY debt has at least one:
 * a one-time debt is simply a debt with 1 installment.
 * How much of it is paid is NOT stored: it's calculated from the repayment entries (see DebtMath).
 */
@Entity(
    tableName = "installments",
    foreignKeys = [ForeignKey(Debt::class, ["id"], ["debtId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("debtId")],
)
data class Installment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val debtId: Long,
    /** 1, 2, 3... in payment order. */
    val number: Int,
    /** null = no deadline agreed. */
    val dueDate: LocalDate?,
    val amountPaisa: Long,
)

// ───────────────────────────── Tasks ─────────────────────────────

/** A to-do list, e.g. "Personal", "University". */
@Entity(tableName = "task_lists")
data class TaskList(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sortOrder: Int = 0,
    @ColumnInfo(defaultValue = "0")
    val isArchived: Boolean = false,
)

@Entity(
    tableName = "tasks",
    foreignKeys = [
        ForeignKey(TaskList::class, ["id"], ["listId"], onDelete = ForeignKey.CASCADE),
        // A subtask points to its parent task. Delete the parent, its subtasks go too.
        ForeignKey(Task::class, ["id"], ["parentId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("listId"), Index("parentId")],
)
data class Task(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val listId: Long,
    /** null = a normal task. Set = this is a subtask of that task. */
    val parentId: Long? = null,
    val title: String,
    val notes: String = "",
    val dueDate: LocalDate? = null,
    /** Minutes after midnight (9:30 am = 570). null = no time, just a date. */
    val dueTimeMinutes: Int? = null,
    val reminder: ReminderOption = ReminderOption.NONE,
    val isStarred: Boolean = false,
    /** When it was ticked off. null = not done yet. */
    val completedAt: Long? = null,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    /**
     * Money tasks (v2): a bill or payment that also logs an expense when ticked.
     * null = an ordinary task. A money task that repeats MONTHLY is a "must-pay" on Home.
     */
    val amountPaisa: Long? = null,
    /** Money tasks: which account it's paid from. */
    val accountId: Long? = null,
    /** null = once. WEEKLY / MONTHLY = it comes back after being ticked. */
    val repeat: Frequency? = null,
    /** Money tasks: true = money comes in (an invoice to collect), false = a payment. */
    @ColumnInfo(defaultValue = "0")
    val moneyIn: Boolean = false,
    /** Money tasks: category of the entry logged when it's ticked (v3). */
    val categoryId: Long? = null,
    /** Money tasks: who it's paid to / from (v3). */
    val personId: Long? = null,
    /** Repeating tasks: when it was last ticked (it moves to its next date instead of finishing) (v4). */
    val lastDoneAt: Long? = null,
    /** Monthly repeats: the day of month it's really due (31 stays 31: 31 Jan → 28 Feb → 31 Mar) (v5). */
    val repeatDay: Int? = null,
)
