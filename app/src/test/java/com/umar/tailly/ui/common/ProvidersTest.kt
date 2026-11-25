package com.umar.tailly.ui.common

import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.AccountType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProvidersTest {

    @Test
    fun pkrWalletsAndBanksAreSeparate() {
        val wallets = Providers.wallets("PKR").map { it.name }
        val banks = Providers.banks("PKR").map { it.name }
        assertTrue("JazzCash" in wallets && "Easypaisa" in wallets)
        assertTrue(listOf("Meezan Bank", "Bank Alfalah", "HBL", "UBL", "MCB Bank", "Allied Bank").all { it in banks })
        assertTrue(wallets.none { it in banks })
        assertTrue(Providers.wallets("PKR").all { it.kind == ProviderKind.WALLET })
        assertTrue(Providers.banks("PKR").all { it.kind == ProviderKind.BANK })
    }

    @Test
    fun banksFollowTheCurrency() {
        val usd = Providers.banks("USD").map { it.name }
        assertTrue("Chase" in usd)
        assertFalse("Meezan Bank" in usd)
        assertTrue(Providers.wallets("USD").isEmpty())
        assertFalse("Chase" in Providers.banks("PKR").map { it.name })
        // A currency with no list: only the generic choices
        assertTrue(Providers.banks("XYZ").isEmpty())
    }

    @Test
    fun noProviderIsListedTwice() {
        listOf("PKR", "USD", "GBP", "EUR", "AED", "SAR", "INR", "CAD", "AUD").forEach { c ->
            val all = Providers.wallets(c).map { it.name } + Providers.banks(c).map { it.name }
            assertEquals(c, all.size, all.toSet().size)
        }
    }

    @Test
    fun kindComesFromTheProviderThenTheIcon() {
        assertEquals(ProviderKind.WALLET, Providers.kindFor("jazzcash", "bank"))
        assertEquals(ProviderKind.BANK, Providers.kindFor("Meezan Bank", null))
        assertEquals(ProviderKind.WALLET, Providers.kindFor("My wallet app", "device_mobile"))
        assertEquals(ProviderKind.BANK, Providers.kindFor("Salary account", "bank"))
        assertNull(Providers.kindFor("Cash", "money"))
    }

    @Test
    fun detailsAreCleanedAndMasked() {
        assertEquals("PK36MEZN0001010123456789", AccountDetail.clean(" pk36 mezn 0001 0101 2345 6789 ", AccountDetail.Field.IBAN))
        assertEquals("03001234567", AccountDetail.clean("0300-1234567", AccountDetail.Field.MOBILE))
        val d = AccountDetail(AccountDetail.Field.ACCOUNT_NUMBER, "0101234567895678")
        assertEquals("•••• 5678", d.masked)
        assertFalse(d.masked.contains("01012345"))
    }

    @Test
    fun onlyGivenDetailsShowInOrder() {
        val a = Account(name = "Meezan Bank", type = AccountType.BANK, iban = "PK36MEZN0001010123456789")
        assertEquals(listOf(AccountDetail.Field.IBAN), AccountDetail.of(a).map { it.field })
        assertTrue(AccountDetail.of(Account(name = "Cash", type = AccountType.CASH)).isEmpty())
    }
}
