package com.umar.tailly.data

import com.umar.tailly.data.backup.BackupData
import com.umar.tailly.data.backup.BackupJson
import com.umar.tailly.data.backup.BackupSettings
import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.AccountType
import com.umar.tailly.data.local.DB_VERSION
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which files restore is allowed to use.
 *
 * Restore DELETES everything on the phone before it puts the file's rows in. So a file that passes
 * this check but holds nothing would wipe the phone. These tests pin down what gets refused.
 */
class BackupRulesTest {

    private fun data(accounts: List<Account>) =
        BackupData(BackupSettings(), accounts, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())

    private val cash = Account(id = 1, name = "Cash", type = AccountType.CASH)

    @Test
    fun aRealBackupIsAccepted() {
        val text = BackupJson.toJson(data(listOf(cash)), dbVersion = DB_VERSION, createdAt = 0).toString()
        val parsed = BackupJson.parse(text)
        assertTrue(parsed is BackupJson.Parsed.Ok)
        assertEquals(listOf(cash), (parsed as BackupJson.Parsed.Ok).data.accounts)
    }

    @Test
    fun aFileWithOnlyTheHeaderIsRefused() {
        // The right name and version, but no tables: restoring it would delete everything and add nothing
        val text = """{"format":"tailly-backup","version":1}"""
        assertEquals(BackupJson.Parsed.Empty, BackupJson.parse(text))
    }

    @Test
    fun aFileWithoutAccountsIsRefused() {
        val text = """{"format":"tailly-backup","version":1,"dbVersion":$DB_VERSION,"entries":[]}"""
        assertEquals(BackupJson.Parsed.Empty, BackupJson.parse(text))
    }

    @Test
    fun aBackupWithNoRowsAtAllIsRefused() {
        val text = BackupJson.toJson(data(emptyList()), dbVersion = DB_VERSION, createdAt = 0).toString()
        assertEquals(BackupJson.Parsed.Empty, BackupJson.parse(text))
    }

    @Test
    fun aBackupFromANewerDatabaseIsRefused() {
        // A newer app may have columns this one doesn't know. Reading it would silently drop them.
        val text = BackupJson.toJson(data(listOf(cash)), dbVersion = DB_VERSION + 1, createdAt = 0).toString()
        assertEquals(BackupJson.Parsed.TooNew(DB_VERSION + 1), BackupJson.parse(text))
    }

    @Test
    fun aBackupFromAnOlderDatabaseStillLoads() {
        val text = BackupJson.toJson(data(listOf(cash)), dbVersion = 5, createdAt = 0).toString()
        assertTrue(BackupJson.parse(text) is BackupJson.Parsed.Ok)
    }

    @Test
    fun aFreshInstallHasNothingWorthASafetyCopy() {
        // Starter accounts alone are not the user's data: no "go back" copy is made of them
        assertEquals(false, data(listOf(cash)).hasUserData)
    }

    @Test
    fun somethingThatIsNotOurFileIsRefused() {
        assertEquals(BackupJson.Parsed.NotTailly, BackupJson.parse("this is not json"))
        assertEquals(BackupJson.Parsed.NotTailly, BackupJson.parse("""{"format":"something-else","accounts":[]}"""))
    }
}
