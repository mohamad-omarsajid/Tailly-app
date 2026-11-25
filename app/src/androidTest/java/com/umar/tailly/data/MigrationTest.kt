package com.umar.tailly.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.umar.tailly.data.local.AppDatabase
import com.umar.tailly.data.local.MIGRATION_1_2
import com.umar.tailly.data.local.MIGRATION_2_3
import com.umar.tailly.data.local.MIGRATION_3_4
import com.umar.tailly.data.local.MIGRATION_4_5
import com.umar.tailly.data.local.MIGRATION_5_6
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opens a database saved by an OLD version of the app and upgrades it, the way a phone update would.
 * Room checks the upgraded tables match the current design exactly (app/schemas/.../3.json).
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    private val dbName = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun version1DataSurvivesUpgradeToLatest() {
        helper.createDatabase(dbName, 1).apply {
            execSQL("INSERT INTO accounts (id, name, type, openingBalancePaisa, isArchived) VALUES (1, 'Cash', 'CASH', 50000, 0)")
            execSQL("INSERT INTO categories (id, name, kind, sortOrder, isArchived) VALUES (1, 'Food', 'EXPENSE', 0, 0)")
            execSQL("INSERT INTO categories (id, name, kind, sortOrder, isArchived) VALUES (2, 'Health', 'EXPENSE', 1, 0)")
            execSQL("INSERT INTO entries (id, type, amountPaisa, date, accountId, categoryId, title, note, createdAt) VALUES (1, 'EXPENSE', 30000, 20764, 1, 1, 'Lunch', '', 0)")
            execSQL("INSERT INTO task_lists (id, name, sortOrder) VALUES (1, 'My tasks', 0)")
            execSQL("INSERT INTO tasks (id, listId, title, notes, reminder, isStarred, sortOrder, createdAt) VALUES (1, 1, 'Call Ali', '', 'NONE', 0, 0, 0)")
            close()
        }

        // validateDroppedTables = true: Room also checks nothing extra is left behind
        val db = helper.runMigrationsAndValidate(dbName, 6, true, MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)

        db.query("SELECT name, openingBalancePaisa, colour, numberLabel, usedFor, note, icon FROM accounts").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Cash", c.getString(0))
            assertEquals(50000L, c.getLong(1))
            assertEquals("ORANGE", c.getString(2))
            assertEquals("", c.getString(3))
            assertEquals("", c.getString(4))
            assertEquals("", c.getString(5))
            assertTrue(c.isNull(6))
        }
        db.query("SELECT name, showInQuickAdd FROM categories ORDER BY id").use { c ->
            assertTrue(c.moveToNext()); assertEquals("Food", c.getString(0)); assertEquals(1, c.getInt(1))
            assertTrue(c.moveToNext()); assertEquals("Health", c.getString(0)); assertEquals(0, c.getInt(1))
        }
        db.query("SELECT title, amountPaisa FROM entries").use { c ->
            assertTrue(c.moveToFirst()); assertEquals("Lunch", c.getString(0)); assertEquals(30000L, c.getLong(1))
        }
        db.query("SELECT t.title, t.moneyIn, t.amountPaisa, l.isArchived FROM tasks t JOIN task_lists l ON l.id = t.listId").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Call Ali", c.getString(0))
            assertEquals(0, c.getInt(1))
            assertTrue(c.isNull(2))
            assertEquals(0, c.getInt(3))
        }
        db.close()
    }

    @Test
    fun version2UpgradesToLatest() {
        helper.createDatabase(dbName, 2).apply {
            execSQL("INSERT INTO accounts (id, name, type, openingBalancePaisa, isArchived, colour, numberLabel) VALUES (1, 'Meezan', 'BANK', 0, 0, 'TEAL', '•••• 5678')")
            close()
        }
        val db = helper.runMigrationsAndValidate(dbName, 6, true, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
        db.query("SELECT colour, numberLabel FROM accounts").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("TEAL", c.getString(0))
            assertEquals("•••• 5678", c.getString(1))
        }
        db.close()
    }

    @Test
    fun version3UpgradesToLatestAndKeepsTasks() {
        helper.createDatabase(dbName, 3).apply {
            execSQL("INSERT INTO task_lists (id, name, sortOrder, isArchived) VALUES (1, 'My tasks', 0, 0)")
            execSQL("INSERT INTO tasks (id, listId, title, notes, reminder, isStarred, sortOrder, createdAt, amountPaisa, repeat, moneyIn) VALUES (1, 1, 'Internet bill', '', 'NONE', 0, 0, 0, 320000, 'MONTHLY', 0)")
            close()
        }
        val db = helper.runMigrationsAndValidate(dbName, 6, true, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
        db.query("SELECT title, amountPaisa, lastDoneAt FROM tasks").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Internet bill", c.getString(0))
            assertEquals(320000L, c.getLong(1))
            assertTrue(c.isNull(2))
        }
        db.close()
    }

    @Test
    fun version4UpgradeRemembersEachMonthlyBillsDay() {
        helper.createDatabase(dbName, 4).apply {
            execSQL("INSERT INTO task_lists (id, name, sortOrder, isArchived) VALUES (1, 'My tasks', 0, 0)")
            // dueDate 20818 = 31 Dec 2026 (days since 1970)
            execSQL("INSERT INTO tasks (id, listId, title, notes, dueDate, reminder, isStarred, sortOrder, createdAt, amountPaisa, repeat, moneyIn) VALUES (1, 1, 'Rent', '', 20818, 'NONE', 0, 0, 0, 1500000, 'MONTHLY', 0)")
            execSQL("INSERT INTO tasks (id, listId, title, notes, dueDate, reminder, isStarred, sortOrder, createdAt, repeat, moneyIn) VALUES (2, 1, 'Gym', '', 20818, 'NONE', 0, 0, 0, 'WEEKLY', 0)")
            close()
        }
        val db = helper.runMigrationsAndValidate(dbName, 6, true, MIGRATION_4_5, MIGRATION_5_6)
        db.query("SELECT id, repeatDay FROM tasks ORDER BY id").use { c ->
            assertTrue(c.moveToNext()); assertEquals(java.time.LocalDate.ofEpochDay(20818).dayOfMonth, c.getInt(1))
            assertTrue(c.moveToNext()); assertTrue(c.isNull(1)) // weekly: no day of month
        }
        db.close()
    }

    @Test
    fun version5UpgradeKeepsAccountsAndAddsEmptyDetails() {
        helper.createDatabase(dbName, 5).apply {
            execSQL("INSERT INTO accounts (id, name, type, openingBalancePaisa, isArchived, colour, numberLabel, usedFor, note) VALUES (1, 'JazzCash', 'BANK', 1225000, 0, 'RED', '', '', '')")
            close()
        }
        val db = helper.runMigrationsAndValidate(dbName, 6, true, MIGRATION_5_6)
        db.query("SELECT name, openingBalancePaisa, mobileNumber, accountNumber, iban FROM accounts").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("JazzCash", c.getString(0))
            assertEquals(1225000L, c.getLong(1))
            assertEquals("", c.getString(2))
            assertEquals("", c.getString(3))
            assertEquals("", c.getString(4))
        }
        db.close()
    }
}
