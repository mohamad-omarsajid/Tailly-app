package com.umar.tailly.data

import com.umar.tailly.data.backup.AutoBackup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The daily automatic backup: when it runs, what it names its file, and which old files it removes. */
class AutoBackupTest {

    private val today = LocalDate.of(2026, 11, 26)

    @Test
    fun theFileIsNamedByTheDay() {
        assertEquals("Tailly backup 2026-11-26.tailly", AutoBackup.fileName(today))
    }

    @Test
    fun aBackupIsDueOncePerDay() {
        assertTrue(AutoBackup.isDue(null, today))                  // never backed up
        assertTrue(AutoBackup.isDue(today.minusDays(1), today))    // yesterday
        assertFalse(AutoBackup.isDue(today, today))                // already done today
    }

    @Test
    fun onlyTheNewestSevenDailyFilesAreKept() {
        val names = (0L..9L).map { AutoBackup.fileName(today.minusDays(it)) } // ten days of backups
        val gone = AutoBackup.toDelete(names)
        assertEquals(3, gone.size)
        // The three OLDEST go
        assertEquals((7L..9L).map { AutoBackup.fileName(today.minusDays(it)) }.sorted(), gone.sorted())
    }

    @Test
    fun nothingIsDeletedWhileThereAreSevenOrFewer() {
        val names = (0L..6L).map { AutoBackup.fileName(today.minusDays(it)) }
        assertTrue(AutoBackup.toDelete(names).isEmpty())
    }

    @Test
    fun otherFilesInTheFolderAreNeverTouched() {
        val mine = (0L..9L).map { AutoBackup.fileName(today.minusDays(it)) }
        val theirs = listOf("Holiday.jpg", "notes.txt", "Tailly ledger 2026-11.csv", "Sara backup.tailly")
        val gone = AutoBackup.toDelete(mine + theirs)
        assertTrue(gone.none { it in theirs })
        assertEquals(3, gone.size)
    }
}
