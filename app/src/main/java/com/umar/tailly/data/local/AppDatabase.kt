package com.umar.tailly.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase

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
    version = 1,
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
