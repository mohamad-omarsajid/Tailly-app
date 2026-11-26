package com.umar.tailly.data

import com.umar.tailly.data.backup.BackupCsv
import com.umar.tailly.data.backup.BackupJson
import com.umar.tailly.data.local.Task
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The pure parts of Backup. (The JSON mapping uses org.json, which is only a stub in JVM unit tests,
 * so it isn't tested here.)
 */
class BackupCsvTest {

    @Test
    fun paisaBecomeAPlainDecimal() {
        assertEquals("150.50", BackupCsv.decimal(15050))
        assertEquals("1.00", BackupCsv.decimal(100))
        assertEquals("0.05", BackupCsv.decimal(5))
        assertEquals("-0.05", BackupCsv.decimal(-5))
        assertEquals("120334.00", BackupCsv.decimal(12033400))
    }

    @Test
    fun fieldsAreQuotedOnlyWhenNeeded() {
        assertEquals("Lunch", BackupCsv.field("Lunch"))
        assertEquals("\"Rice, daal\"", BackupCsv.field("Rice, daal"))
        assertEquals("\"He said \"\"hi\"\"\"", BackupCsv.field("He said \"hi\""))
        assertEquals("\"two\nlines\"", BackupCsv.field("two\nlines"))
        assertEquals("\" padded\"", BackupCsv.field(" padded"))
        assertEquals("", BackupCsv.field(""))
    }

    @Test
    fun subtasksAreInsertedAfterTheirParents() {
        val tasks = listOf(
            Task(id = 3, listId = 1, parentId = 2, title = "grandchild"),
            Task(id = 2, listId = 1, parentId = 1, title = "child"),
            Task(id = 1, listId = 1, title = "parent"),
            Task(id = 4, listId = 1, parentId = 99, title = "orphan"),
        )
        val order = BackupJson.parentsFirst(tasks).map { it.id }
        assertEquals(listOf(1L, 4L, 2L, 3L), order)
    }
}
