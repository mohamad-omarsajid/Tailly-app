package com.umar.tailly.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * The database version. ONE number, used by Room below and written into every backup file,
 * so a backup always says which database design it was made with.
 */
const val DB_VERSION = 6

/**
 * The database itself: lists every table and DAO.
 *
 * VERSION: bump it whenever a table changes, and add a Migration that converts old data.
 * We NEVER use fallbackToDestructiveMigration(): it deletes all data when versions don't match.
 * Each version's design is saved in app/schemas/ (exportSchema = true) so we can compare them.
 */
@Database(
    entities = [
        Account::class, Category::class, Entry::class,
        Person::class, Debt::class, Installment::class,
        TaskList::class, Task::class,
    ],
    version = DB_VERSION,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun accountDao(): AccountDao
    abstract fun categoryDao(): CategoryDao
    abstract fun personDao(): PersonDao
    abstract fun entryDao(): EntryDao
    abstract fun debtDao(): DebtDao
    abstract fun taskDao(): TaskDao

    companion object {
        private const val FILE_NAME = "tailly.db"

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, FILE_NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .addCallback(StarterData)
                .build()

        /** For tests: a throwaway database in memory, with the same starter data. Gone when closed. */
        fun createInMemory(context: Context): AppDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, AppDatabase::class.java)
                .addCallback(StarterData)
                .build()
    }
}

/**
 * Version 1 → 2 (the Figma redesign): card colour, card number and last balance check on accounts;
 * amount, account, repeat and direction (moneyIn) on tasks (money tasks and must-pays).
 * Only ADDS columns, so every existing row is kept. Old accounts become orange cards.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `accounts` ADD COLUMN `colour` TEXT NOT NULL DEFAULT 'ORANGE'")
        db.execSQL("ALTER TABLE `accounts` ADD COLUMN `numberLabel` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `accounts` ADD COLUMN `lastCheckedOn` INTEGER")
        db.execSQL("ALTER TABLE `tasks` ADD COLUMN `amountPaisa` INTEGER")
        db.execSQL("ALTER TABLE `tasks` ADD COLUMN `accountId` INTEGER")
        db.execSQL("ALTER TABLE `tasks` ADD COLUMN `repeat` TEXT")
        db.execSQL("ALTER TABLE `tasks` ADD COLUMN `moneyIn` INTEGER NOT NULL DEFAULT 0")
    }
}

/**
 * Version 2 → 3 (the rest of the Figma screens): account icon, "used for" and note;
 * category icon and Quick add flag; archived task lists; category and person on money tasks.
 * Only ADDS columns. The four default Quick add tiles (Food, Transport, Bills, Shopping) are switched on.
 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `accounts` ADD COLUMN `icon` TEXT")
        db.execSQL("ALTER TABLE `accounts` ADD COLUMN `usedFor` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `accounts` ADD COLUMN `note` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `categories` ADD COLUMN `icon` TEXT")
        db.execSQL("ALTER TABLE `categories` ADD COLUMN `showInQuickAdd` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE `categories` SET `showInQuickAdd` = 1 WHERE `kind` = 'EXPENSE' AND `name` IN ('Food','Transport','Bills','Shopping')")
        db.execSQL("ALTER TABLE `task_lists` ADD COLUMN `isArchived` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `tasks` ADD COLUMN `categoryId` INTEGER")
        db.execSQL("ALTER TABLE `tasks` ADD COLUMN `personId` INTEGER")
    }
}

/**
 * Version 3 → 4: when a repeating task (a monthly bill) was last ticked, so Home can tell
 * "paid this month" from "not due until next month". Only ADDS a column.
 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `tasks` ADD COLUMN `lastDoneAt` INTEGER")
    }
}

/**
 * Version 4 → 5: the day of month a monthly task is really due, so a bill on the 31st doesn't drift to the
 * 28th after February. Existing monthly tasks take their current due day. Only ADDS a column.
 */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `tasks` ADD COLUMN `repeatDay` INTEGER")
        // dueDate is stored as days since 1970: strftime turns it back into a day of month
        db.execSQL("UPDATE `tasks` SET `repeatDay` = CAST(strftime('%d', `dueDate` * 86400, 'unixepoch') AS INTEGER) WHERE `repeat` = 'MONTHLY' AND `dueDate` IS NOT NULL")
    }
}

/**
 * Version 5 → 6: optional account details typed when adding an account: a wallet's mobile number,
 * a bank's account number and IBAN. Only ADDS columns (empty = not given).
 */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `accounts` ADD COLUMN `mobileNumber` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `accounts` ADD COLUMN `accountNumber` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `accounts` ADD COLUMN `iban` TEXT NOT NULL DEFAULT ''")
    }
}

/**
 * Runs ONCE, the very first time the database file is created:
 * adds the starter accounts, categories and task list so the app isn't empty.
 * Everything here can be renamed or archived later.
 */
private object StarterData : RoomDatabase.Callback() {
    override fun onCreate(db: SupportSQLiteDatabase) {
        db.execSQL("INSERT INTO accounts (name, type, openingBalancePaisa, isArchived) VALUES ('Cash', 'CASH', 0, 0)")
        db.execSQL("INSERT INTO accounts (name, type, openingBalancePaisa, isArchived) VALUES ('Bank', 'BANK', 0, 0)")

        val income = listOf("Salary", "Freelance", "Teaching", "Other income")
        val expense = listOf("Food", "Transport", "Bills", "Shopping", "Health", "Education", "Family", "Other")
        income.forEachIndexed { order, name -> addCategory(db, name, "INCOME", order) }
        expense.forEachIndexed { order, name -> addCategory(db, name, "EXPENSE", order) }
        // Quick add tiles on Home
        db.execSQL("UPDATE categories SET showInQuickAdd = 1 WHERE kind = 'EXPENSE' AND name IN ('Food','Transport','Bills','Shopping')")

        db.execSQL("INSERT INTO task_lists (name, sortOrder) VALUES ('My tasks', 0)")
    }

    private fun addCategory(db: SupportSQLiteDatabase, name: String, kind: String, order: Int) {
        // The ? marks are filled in safely by SQLite (never glue user text into SQL yourself)
        db.execSQL(
            "INSERT INTO categories (name, kind, sortOrder, isArchived) VALUES (?, ?, ?, 0)",
            arrayOf<Any>(name, kind, order),
        )
    }
}
