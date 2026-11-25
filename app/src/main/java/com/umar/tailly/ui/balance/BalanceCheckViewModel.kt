package com.umar.tailly.ui.balance

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umar.tailly.TaillyApp
import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.money.AccountBalance
import com.umar.tailly.data.money.EntryRules
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.abs

/** How one account's check ended. */
sealed interface CheckOutcome {
    data object Matched : CheckOutcome
    data object EntryAdded : CheckOutcome
    /** Signed: + money added to Tailly's balance, − taken off. */
    data class Adjusted(val signedPaisa: Long) : CheckOutcome
}

enum class CheckPhase { LOADING, ASK, DIFFERENT, DONE }
enum class CheckFix { ENTRY, ADJUST }

data class BalanceCheckUi(
    val phase: CheckPhase,
    val today: LocalDate,
    /** 0-based position of [current] among [total] accounts. */
    val index: Int,
    val total: Int,
    val current: AccountBalance?,
    /** The account checked just before this one and how it ended ("Meezan matched."). */
    val previous: Pair<Account, CheckOutcome>?,
    /** What the bank app shows (typed in the sheet). */
    val typedPaisa: Long?,
    /** typed − Tailly's balance. Negative = the bank shows less. */
    val differencePaisa: Long,
    val fix: CheckFix,
    val results: List<Pair<AccountBalance, CheckOutcome>>,
    val nextCheck: LocalDate?,
)

/**
 * Steps through every active account (Figma "9 · Balance check"):
 * ASK (It matches / It's different) → DIFFERENT (fix it) → next account … → DONE.
 * Each confirmed account gets lastCheckedOn = today.
 */
class BalanceCheckViewModel(private val app: TaillyApp, private val startAccountId: Long = -1L) : ViewModel() {

    private data class State(
        val order: List<Long>? = null,
        val index: Int = 0,
        val phase: CheckPhase = CheckPhase.LOADING,
        val typedPaisa: Long? = null,
        val fix: CheckFix = CheckFix.ENTRY,
        /** Add entry is open: confirm as soon as Tailly's balance equals [typedPaisa]. */
        val awaitingEntry: Boolean = false,
        val results: List<Pair<Long, CheckOutcome>> = emptyList(),
    )

    private val state = MutableStateFlow(State())

    /** An adjustment is being saved: a second tap must not save another one. */
    private var adjusting = false

    val ui: StateFlow<BalanceCheckUi?> = combine(
        state,
        app.moneyRepository.balances,
        app.profileStore.balanceCheckDay,
    ) { s, balances, scheduleValue -> build(s, balances, scheduleValue) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch {
            // The order is fixed once, so a check that changes balances never reshuffles the steps
            // Biggest balance first (Figma: Meezan Bank is 1 of 4, JazzCash 2 of 4)
            val balances = app.moneyRepository.balances.first().sortedByDescending { it.balancePaisa }
            val sorted = balances.map { it.account.id }
            // A check restarted the same day skips the accounts already checked today (none left: check them all)
            val today = LocalDate.now()
            val unchecked = balances.filter { it.account.lastCheckedOn != today }.map { it.account.id }.ifEmpty { sorted }
            // Opened from one card ("Check now"): that account comes first, then the rest
            val ids = if (startAccountId in sorted) listOf(startAccountId) + (unchecked - startAccountId) else unchecked
            state.update { it.copy(order = ids, phase = if (ids.isEmpty()) CheckPhase.DONE else CheckPhase.ASK) }
        }
        // Back from Add entry: once the missing entry makes Tailly agree with the bank, move on
        viewModelScope.launch {
            ui.filterNotNull().collect {
                val u = fresh(CheckPhase.DIFFERENT)
                if (state.value.awaitingEntry && u != null && u.differencePaisa == 0L) confirm(CheckOutcome.EntryAdded)
            }
        }
    }

    private fun build(s: State, balances: List<AccountBalance>, scheduleValue: Int): BalanceCheckUi? {
        val order = s.order ?: return null
        val byId = balances.associateBy { it.account.id }
        val today = LocalDate.now()
        // An account archived mid-check has no balance any more: the check then ends
        val current = order.getOrNull(s.index)?.let { byId[it] }
            .takeIf { s.phase == CheckPhase.ASK || s.phase == CheckPhase.DIFFERENT }
        val previous = s.results.lastOrNull()?.let { (id, outcome) -> byId[id]?.let { it.account to outcome } }
            ?.takeIf { s.index > 0 }
        val typed = s.typedPaisa
        return BalanceCheckUi(
            phase = if (s.phase != CheckPhase.DONE && current == null && s.phase != CheckPhase.LOADING) CheckPhase.DONE else s.phase,
            today = today,
            index = s.index.coerceAtMost((order.size - 1).coerceAtLeast(0)),
            total = order.size,
            current = current,
            previous = previous,
            typedPaisa = typed,
            differencePaisa = if (typed != null && current != null) typed - current.balancePaisa else 0L,
            fix = s.fix,
            results = s.results.mapNotNull { (id, outcome) -> byId[id]?.let { it to outcome } },
            nextCheck = BalanceSchedule.decode(scheduleValue).nextAfter(today),
        )
    }

    /** [ui] only once it reflects the latest [state] (a quick second tap can beat the re-emit). */
    private fun fresh(phase: CheckPhase): BalanceCheckUi? {
        val s = state.value
        val u = ui.value ?: return null
        return u.takeIf { s.phase == phase && u.phase == phase && u.index == s.index && u.typedPaisa == s.typedPaisa }
    }

    /** "It matches". */
    fun matches() { if (fresh(CheckPhase.ASK) != null) confirm(CheckOutcome.Matched) }

    /** Compare in the sheet: the same amount counts as a match. */
    fun compare(typedPaisa: Long) {
        val current = fresh(CheckPhase.ASK)?.current ?: return
        if (typedPaisa == current.balancePaisa) confirm(CheckOutcome.Matched)
        else state.update { it.copy(phase = CheckPhase.DIFFERENT, typedPaisa = typedPaisa, fix = CheckFix.ENTRY, awaitingEntry = false) }
    }

    fun selectFix(fix: CheckFix) = state.update { it.copy(fix = fix) }

    /**
     * Back: from "It's different" go back to asking about the same account (to type the amount again).
     * Returns false when there is nothing to go back to, and the screen should close.
     */
    fun back(): Boolean {
        val s = state.value
        if (s.phase != CheckPhase.DIFFERENT) return false
        state.update { it.copy(phase = CheckPhase.ASK, typedPaisa = null, fix = CheckFix.ENTRY, awaitingEntry = false) }
        return true
    }

    /** "Adding the missing entry": the screen opens Add entry; we wait for the balances to agree. */
    fun startEntryFix() = state.update { it.copy(awaitingEntry = true) }

    /** "Recording an adjustment": a category-less ADJUSTMENT_IN/OUT entry that closes the gap. */
    fun recordAdjustment(onFailed: () -> Unit) {
        val u = fresh(CheckPhase.DIFFERENT) ?: return
        val account = u.current?.account ?: return
        val diff = u.differencePaisa
        if (diff == 0L) { confirm(CheckOutcome.Matched); return }
        val entry = Entry(
            type = if (diff > 0) EntryType.ADJUSTMENT_IN else EntryType.ADJUSTMENT_OUT,
            amountPaisa = abs(diff),
            date = u.today,
            accountId = account.id,
        )
        if (EntryRules.check(entry).isNotEmpty()) { onFailed(); return }
        if (adjusting) return
        adjusting = true
        // The saved adjustment makes the balances agree. That must not also count as "the missing entry was added".
        state.update { it.copy(awaitingEntry = false) }
        viewModelScope.launch {
            // Save first. Only an adjustment that really saved may mark this account as checked.
            val saved = try {
                app.moneyRepository.addEntry(entry)
                true
            } catch (e: Exception) {
                false
            } finally {
                adjusting = false
            }
            if (saved) confirm(CheckOutcome.Adjusted(diff)) else onFailed()
        }
    }

    /** This account is done: remember it, mark it checked today, go to the next one (or All checked). */
    private fun confirm(outcome: CheckOutcome) {
        val s = state.value
        if (s.phase != CheckPhase.ASK && s.phase != CheckPhase.DIFFERENT) return
        val order = s.order ?: return
        val id = order.getOrNull(s.index) ?: return
        val total = order.size
        val next = s.index + 1
        // Advance first (synchronously), so the balance change below can't confirm twice
        state.update {
            it.copy(
                results = it.results + (id to outcome),
                index = next,
                phase = if (next >= total) CheckPhase.DONE else CheckPhase.ASK,
                typedPaisa = null,
                fix = CheckFix.ENTRY,
                awaitingEntry = false,
            )
        }
        viewModelScope.launch { app.moneyRepository.markAccountChecked(id, LocalDate.now()) }
    }
}
