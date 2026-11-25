package com.umar.tailly.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.umar.tailly.data.backup.BackupData
import com.umar.tailly.data.backup.BackupJson
import com.umar.tailly.data.backup.BackupSettings
import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.AccountType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The JSON half of backup and restore (org.json is real only on a device). */
@RunWith(AndroidJUnit4::class)
class BackupJsonTest {

    private fun data(accounts: List<Account>) =
        BackupData(BackupSettings(), accounts, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())

    @Test
    fun accountDetailsSurviveBackupAndRestore() {
        val accounts = listOf(
            Account(id = 1, name = "JazzCash", type = AccountType.BANK, mobileNumber = "03001234567"),
            Account(id = 2, name = "Meezan Bank", type = AccountType.BANK, accountNumber = "0101234567895678", iban = "PK36MEZN0001010123456789"),
            Account(id = 3, name = "Cash", type = AccountType.CASH),
        )
        val text = BackupJson.toJson(data(accounts), dbVersion = 6, createdAt = 0).toString()
        val parsed = BackupJson.parse(text)
        assertTrue(parsed is BackupJson.Parsed.Ok)
        assertEquals(accounts, (parsed as BackupJson.Parsed.Ok).data.accounts)
    }

    @Test
    fun anOlderBackupWithoutDetailsStillRestores() {
        // A version 5 file: accounts have no mobileNumber / accountNumber / iban keys
        val text = """{"format":"tailly-backup","version":1,"dbVersion":5,"createdAt":0,"settings":{},
            "accounts":[{"id":1,"name":"Meezan","type":"BANK","openingBalancePaisa":500000,"isArchived":false,
            "colour":"TEAL","numberLabel":"•••• 5678","lastCheckedOn":null,"icon":"bank","usedFor":"","note":""}]}"""
        val parsed = BackupJson.parse(text)
        assertTrue(parsed is BackupJson.Parsed.Ok)
        val a = (parsed as BackupJson.Parsed.Ok).data.accounts.single()
        assertEquals(500000L, a.openingBalancePaisa)
        assertEquals("", a.mobileNumber)
        assertEquals("", a.accountNumber)
        assertEquals("", a.iban)
    }
}
