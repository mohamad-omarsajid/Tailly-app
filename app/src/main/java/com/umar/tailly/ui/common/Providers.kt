package com.umar.tailly.ui.common

import com.umar.tailly.data.local.Account

/** A digital wallet (mobile number) or a traditional bank (account number, IBAN). Cash and others have neither. */
enum class ProviderKind { WALLET, BANK }

data class Provider(val name: String, val kind: ProviderKind)

/**
 * The wallets and banks offered when adding an account, by the user's currency. Digital wallets
 * (mobile financial services) are listed apart from banks and never mixed in with them. A currency
 * with no list here only gets the generic Bank / Other choices.
 */
object Providers {

    private val WALLETS: Map<String, List<String>> = mapOf(
        "PKR" to listOf("JazzCash", "Easypaisa", "NayaPay", "SadaPay"),
    )

    private val BANKS: Map<String, List<String>> = mapOf(
        "PKR" to listOf(
            "Meezan Bank", "HBL", "UBL", "MCB Bank", "Allied Bank", "Bank Alfalah", "Bank Al Habib",
            "National Bank of Pakistan", "Askari Bank", "Faysal Bank", "Habib Metro", "JS Bank",
            "Standard Chartered Pakistan",
        ),
        "USD" to listOf("Chase", "Bank of America", "Wells Fargo", "Citibank"),
        "GBP" to listOf("Barclays", "HSBC UK", "Lloyds Bank", "NatWest"),
        "EUR" to listOf("Deutsche Bank", "BNP Paribas", "ING", "Santander"),
        "AED" to listOf("Emirates NBD", "First Abu Dhabi Bank", "ADCB", "Mashreq"),
        "SAR" to listOf("Al Rajhi Bank", "Saudi National Bank", "Riyad Bank"),
        "QAR" to listOf("QNB", "Commercial Bank of Qatar"),
        "KWD" to listOf("National Bank of Kuwait", "Kuwait Finance House"),
        "OMR" to listOf("Bank Muscat"),
        "BHD" to listOf("National Bank of Bahrain"),
        "INR" to listOf("State Bank of India", "HDFC Bank", "ICICI Bank"),
        "BDT" to listOf("Sonali Bank", "BRAC Bank", "Dutch-Bangla Bank"),
        "CAD" to listOf("RBC", "TD Bank", "Scotiabank"),
        "AUD" to listOf("Commonwealth Bank", "Westpac", "ANZ", "NAB"),
        "MYR" to listOf("Maybank", "CIMB Bank", "Public Bank"),
        "TRY" to listOf("Ziraat Bankası", "Garanti BBVA", "İş Bankası"),
        "CNY" to listOf("ICBC", "Bank of China", "China Construction Bank"),
        "JPY" to listOf("MUFG Bank", "SMBC", "Mizuho Bank"),
    )

    fun wallets(currency: String): List<Provider> = WALLETS[currency].orEmpty().map { Provider(it, ProviderKind.WALLET) }

    fun banks(currency: String): List<Provider> = BANKS[currency].orEmpty().map { Provider(it, ProviderKind.BANK) }

    /** Every wallet and bank name Tailly knows (all currencies): words voice should hear right. */
    fun allNames(): List<String> = WALLETS.values.flatten() + BANKS.values.flatten()

    /** A listed provider by its exact name (any currency), so a typed "jazzcash" is still a wallet. */
    private fun byName(name: String): Provider? {
        val key = name.trim()
        WALLETS.values.flatten().firstOrNull { it.equals(key, ignoreCase = true) }?.let { return Provider(it, ProviderKind.WALLET) }
        BANKS.values.flatten().firstOrNull { it.equals(key, ignoreCase = true) }?.let { return Provider(it, ProviderKind.BANK) }
        return null
    }

    /** Which details an account can hold: a listed provider decides; otherwise the phone icon = wallet, bank icon = bank. */
    fun kindFor(name: String, icon: String?): ProviderKind? = byName(name)?.kind ?: when (icon) {
        "device_mobile" -> ProviderKind.WALLET
        "bank" -> ProviderKind.BANK
        else -> null
    }

    /** The icon a picked provider gives the account. */
    fun iconFor(kind: ProviderKind): String = if (kind == ProviderKind.WALLET) "device_mobile" else "bank"
}

/** One saved detail of an account (what the card shows and copies). */
data class AccountDetail(val field: Field, val value: String) {
    /** BALANCE: what a card with no saved details copies (its balance as shown, e.g. "PKR 4,100"). */
    enum class Field { MOBILE, ACCOUNT_NUMBER, IBAN, BALANCE }

    /** "•••• 5678": only the last four characters show while hidden. */
    val masked: String get() = MASK + value.takeLast(4)

    companion object {
        const val MASK = "•••• "

        /** Spaces and dashes out, IBAN in capitals, so the saved and copied value is exact. */
        fun clean(raw: String, field: Field): String {
            val v = raw.filterNot { it.isWhitespace() || it == '-' }
            return if (field == Field.IBAN) v.uppercase() else v
        }

        fun of(account: Account): List<AccountDetail> = buildList {
            if (account.mobileNumber.isNotEmpty()) add(AccountDetail(Field.MOBILE, account.mobileNumber))
            if (account.accountNumber.isNotEmpty()) add(AccountDetail(Field.ACCOUNT_NUMBER, account.accountNumber))
            if (account.iban.isNotEmpty()) add(AccountDetail(Field.IBAN, account.iban))
        }
    }
}
