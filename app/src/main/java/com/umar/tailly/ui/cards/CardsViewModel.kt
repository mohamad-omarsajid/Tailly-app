package com.umar.tailly.ui.cards

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umar.tailly.TaillyApp
import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.money.AccountBalance
import com.umar.tailly.ui.common.EntryNames
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Everything the Cards screen and Money › Accounts need. */
data class CardsUi(
    val today: LocalDate,
    val balances: List<AccountBalance>,
    val entries: List<Entry>,
    val names: EntryNames,
    val hidden: Boolean,
) {
    val total: Long get() = balances.sumOf { it.balancePaisa }
}

class CardsViewModel(private val app: TaillyApp) : ViewModel() {

    /** The card in view. -1 = not chosen yet (the first card, or the accountId argument). */
    var focusedId: Long = -1L

    /** Recent list expanded with "See all". */
    var showAll: Boolean = false

    /** The card this screen opened on: first in the carousel, like the front of Home's stack. */
    var frontId: Long = -1L

    /**
     * Cards whose details were revealed with their eye. In memory only (never saved, not even across
     * process death), so reopening the app or this screen shows every card masked again.
     */
    val revealed = mutableSetOf<Long>()

    private val names = combine(
        app.moneyRepository.allAccounts,
        app.moneyRepository.allCategories,
        app.peopleRepository.activePeople,
    ) { accounts, categories, people ->
        EntryNames(categories.associateBy { it.id }, accounts.associateBy { it.id }, people.associateBy { it.id })
    }

    val ui: StateFlow<CardsUi?> = combine(
        app.moneyRepository.balances,
        app.moneyRepository.allEntries,
        names,
        app.profileStore.amountsHidden,
    ) { balances, entries, n, hidden ->
        // Same order as Home's card stack, front card first (AccountCards.order)
        CardsUi(LocalDate.now(), com.umar.tailly.ui.common.AccountCards.order(balances, frontId), entries, n, hidden)
    }
        // Worked out off the drawing thread; if several changes land at once only the newest is drawn
        .flowOn(kotlinx.coroutines.Dispatchers.Default).conflate()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Undo for "Account updated.": put the old values back. */
    fun restore(before: Account) {
        viewModelScope.launch {
            val now = app.moneyRepository.account(before.id) ?: return@launch
            app.moneyRepository.updateAccount(
                now.copy(
                    name = before.name, icon = before.icon, colour = before.colour, usedFor = before.usedFor, type = before.type,
                    mobileNumber = before.mobileNumber, accountNumber = before.accountNumber, iban = before.iban,
                ),
            )
        }
    }
}
