package com.umar.tailly.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umar.tailly.TaillyApp
import com.umar.tailly.data.local.Category
import com.umar.tailly.data.local.Person
import com.umar.tailly.data.local.TaskList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Everything the Home screen needs, ready to show. */
data class HomeUi(
    val name: String,
    val today: LocalDate,
    val summary: HomeSummary,
    val categories: Map<Long, Category>,
    val lists: Map<Long, TaskList>,
    val people: Map<Long, Person>,
    val amountsHidden: Boolean,
)

/**
 * Collects the saved data Home needs and turns it into one HomeUi.
 * Any change (a new entry, a ticked task) re-runs the sums, so Home is always up to date.
 */
class HomeViewModel(private val app: TaillyApp) : ViewModel() {

    /** Remembered across launches (Figma "Home · Amounts hidden"). */
    private val amountsHidden = app.profileStore.amountsHidden

    /** Only the entries Home shows (this month, the newest, the oldest), not the whole history. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val moneyData = com.umar.tailly.ui.common.Today.flow.flatMapLatest { day ->
        combine(
            app.moneyRepository.balances,
            app.moneyRepository.homeEntries(java.time.YearMonth.from(day)),
            app.moneyRepository.allCategories,
        ) { balances, entries, categories -> Triple(balances, entries, categories) }
    }

    private val taskData = combine(
        app.taskRepository.allTasks,
        app.taskRepository.lists,
    ) { tasks, lists -> tasks to lists }

    private val settings = combine(
        app.profileStore.profile,
        app.profileStore.spendingLimitPaisa,
        app.profileStore.balanceCheckSnoozedUntil,
        app.profileStore.holdBackMustPays,
        app.profileStore.balanceCheckDay,
    ) { profile, limit, snoozed, holdBack, schedule -> HomeSettings(profile?.name.orEmpty(), limit, snoozed, holdBack, schedule) }

    /** Debts are worked out for a date (overdue or not), so they follow Today: moves on at midnight. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val peopleData = com.umar.tailly.ui.common.Today.flow.flatMapLatest { day ->
        combine(app.peopleRepository.allDebts(day), app.peopleRepository.activePeople) { d, p ->
            // Only the people Money › People lists, so both screens add up the same debts
            val active = p.map { it.id }.toSet()
            Triple(d.filter { it.details.debt.personId in active }, p, day)
        }
    }

    val ui: StateFlow<HomeUi?> = combine(moneyData, taskData, peopleData, settings, amountsHidden) { money, taskPair, peoplePair, s, hidden ->
        val (balances, entries, categories) = money
        val (tasks, lists) = taskPair
        val (debts, people, today) = peoplePair
        val (name, limit, snoozed, holdBack, schedule) = s
        HomeUi(
            name = name,
            today = today,
            summary = HomeMath.summarize(today, balances, entries, tasks, debts, limit, snoozed, holdBackMustPays = holdBack, balanceCheckSchedule = schedule),
            categories = categories.associateBy { it.id },
            lists = lists.associateBy { it.id },
            people = people.associateBy { it.id },
            amountsHidden = hidden,
        )
    }
        // Worked out off the drawing thread; if several changes land at once only the newest is drawn
        .flowOn(kotlinx.coroutines.Dispatchers.Default).conflate()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun toggleAmounts() {
        viewModelScope.launch { app.profileStore.setAmountsHidden(!app.profileStore.amountsHidden.first()) }
    }

    /** "Later": hide the Balance check card until tomorrow. */
    fun snoozeBalanceCheck() {
        viewModelScope.launch { app.profileStore.snoozeBalanceCheck(LocalDate.now()) }
    }

    /** Undo "Later": the card comes back today. */
    fun unsnoozeBalanceCheck() {
        viewModelScope.launch { app.profileStore.snoozeBalanceCheck(LocalDate.now().minusDays(1)) }
    }
}

private data class HomeSettings(val name: String, val limit: Long?, val snoozed: LocalDate?, val holdBack: Boolean, val schedule: Int)
