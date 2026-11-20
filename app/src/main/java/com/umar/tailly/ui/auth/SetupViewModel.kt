package com.umar.tailly.ui.auth

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import com.umar.tailly.R
import com.umar.tailly.TaillyApp
import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.AccountColour
import com.umar.tailly.data.local.AccountType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import androidx.room.withTransaction

/** An account typed on "Your accounts", not saved until "Start using Tailly". */
data class AccountDraft(
    val name: String,
    val icon: String,
    val type: AccountType,
    val openingPaisa: Long,
    val usedFor: String = "",
    val note: String = "",
    /** Which suggestion chip made it (so the chip hides), null = Bank / Other (can repeat). */
    val suggestion: String? = null,
)

/** Icons the Add account sheet's Icon key cycles through (ic_<name>). */
enum class AccountIcon(val key: String, @DrawableRes val drawable: Int, @StringRes val label: Int) {
    MONEY("money", R.drawable.ic_money, R.string.auth_icon_money),
    PHONE("device_mobile", R.drawable.ic_device_mobile, R.string.auth_icon_phone),
    BANK("bank", R.drawable.ic_bank, R.string.auth_icon_bank),
    WALLET("wallet", R.drawable.ic_wallet, R.string.auth_icon_wallet),
    CARD("credit_card", R.drawable.ic_credit_card, R.string.auth_icon_card);

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: WALLET
    }
}

/** "Add another" chips (Figma 194:6252). Cash and the wallets hide once added; Bank and Other can repeat. */
enum class AccountSuggestion(@StringRes val label: Int, val icon: AccountIcon, val type: AccountType, val repeats: Boolean = false) {
    CASH(R.string.auth_suggestion_cash, AccountIcon.MONEY, AccountType.CASH),
    JAZZCASH(R.string.auth_suggestion_jazzcash, AccountIcon.PHONE, AccountType.BANK),
    EASYPAISA(R.string.auth_suggestion_easypaisa, AccountIcon.PHONE, AccountType.BANK),
    NAYAPAY(R.string.auth_suggestion_nayapay, AccountIcon.PHONE, AccountType.BANK),
    SADAPAY(R.string.auth_suggestion_sadapay, AccountIcon.PHONE, AccountType.BANK),
    BANK(R.string.auth_suggestion_bank, AccountIcon.BANK, AccountType.BANK, repeats = true),
    OTHER(R.string.auth_suggestion_other, AccountIcon.WALLET, AccountType.BANK, repeats = true),
}

/**
 * State of the 3-step first launch (name → currency → accounts). Lives across rotation.
 * Nothing is written until [finish], so quitting half way leaves the app un-set-up.
 */
class SetupViewModel : ViewModel() {

    var step = 0
    var name = ""
    var currency = "PKR"
    var currencyQuery = ""

    private val _drafts = MutableStateFlow<List<AccountDraft>>(emptyList())
    val drafts: StateFlow<List<AccountDraft>> = _drafts.asStateFlow()

    /** Index of the draft open in the Add account sheet, -1 = a new one from [pending]. */
    var editingIndex = -1
    var pending: AccountDraft? = null

    private var seeded = false

    /** Cash is there from the start (the database already has a Cash account), like the Figma frame. */
    fun seed(cashName: String) {
        if (seeded) return
        seeded = true
        _drafts.value = listOf(AccountDraft(cashName, AccountIcon.MONEY.key, AccountType.CASH, 0, suggestion = AccountSuggestion.CASH.name))
    }

    fun draftBeingEdited(): AccountDraft? = if (editingIndex >= 0) _drafts.value.getOrNull(editingIndex) else pending

    fun save(draft: AccountDraft) {
        _drafts.update { list ->
            if (editingIndex in list.indices) list.toMutableList().also { it[editingIndex] = draft } else list + draft
        }
        editingIndex = -1
        pending = null
    }

    fun removeEditing() {
        _drafts.update { list -> if (editingIndex in list.indices) list.toMutableList().also { it.removeAt(editingIndex) } else list }
        editingIndex = -1
        pending = null
    }

    /**
     * Writes everything in one go: accounts (renaming the database's starting "Cash" and "Bank" rows
     * before inserting new ones), the currency, and LAST the profile name, so a profile only exists
     * once setup is complete.
     */
    /** Draft position → the account row it was saved to, so a retried "Start" updates instead of duplicating. */
    private val savedIds = mutableMapOf<Int, Long>()

    /**
     * [keepAccounts]: after restoring a backup that had no name, the restored accounts stay exactly as they
     * are; only the name and currency are saved.
     * NonCancellable: rotating or leaving mid-save can't stop it halfway. The account writes are one
     * transaction, and retrying is safe (rows already written are updated, never inserted twice).
     */
    suspend fun finish(app: TaillyApp, keepAccounts: Boolean = false) = withContext(NonCancellable) {
        if (!keepAccounts) saveAccounts(app)
        app.profileStore.setCurrency(currency)
        app.profileStore.createProfile(name)
    }

    private suspend fun saveAccounts(app: TaillyApp) {
        val db = app.database
        val dao = db.accountDao()
        db.withTransaction {
            // Only the database's untouched starting rows ("Cash", "Bank": no money, no entries) may be reused or removed
            val starters = dao.getActive()
                .filter { it.name in STARTER_NAMES && it.id !in savedIds.values && it.openingBalancePaisa == 0L && dao.entryCount(it.id) == 0 }
                .toMutableList()
            val colours = AccountColour.entries
            _drafts.value.forEachIndexed { index, draft ->
                val colour = colours[(index + 2) % colours.size] // ORANGE first, then TEAL, PURPLE, RED
                val fields = { a: Account ->
                    a.copy(
                        name = draft.name, type = draft.type, openingBalancePaisa = draft.openingPaisa, icon = draft.icon,
                        usedFor = draft.usedFor, note = draft.note, colour = colour,
                    )
                }
                val already = savedIds[index]?.let { dao.get(it) }
                val reuse = already ?: starters.firstOrNull { it.type == draft.type }?.also { starters.remove(it) }
                if (reuse != null) {
                    dao.update(fields(reuse))
                    savedIds[index] = reuse.id
                } else {
                    savedIds[index] = dao.insert(fields(Account(name = draft.name, type = draft.type)))
                }
            }
            // The starting rows the user didn't use go away (money tasks can't point at them yet, but unlink anyway)
            if (_drafts.value.isNotEmpty()) {
                starters.forEach { db.taskDao().clearAccount(it.id); dao.delete(it) }
            }
        }
    }

    private companion object {
        val STARTER_NAMES = setOf("Cash", "Bank")
    }
}
