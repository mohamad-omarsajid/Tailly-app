package com.umar.tailly.ui.money

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umar.tailly.TaillyApp
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Category
import com.umar.tailly.data.money.MoneyMath
import com.umar.tailly.data.money.Totals
import com.umar.tailly.ui.common.EntryNames
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.conflate
import java.time.LocalDate
import java.time.YearMonth

/** Money › Activity for one month. */
data class MoneyUi(
    val month: YearMonth,
    val today: LocalDate,
    val totalBalancePaisa: Long,
    val accountCount: Int,
    val totals: Totals,
    /** Biggest expense categories first: (category name, paisa). */
    val topSpending: List<Pair<String, Long>>,
    /** Entries grouped by day, newest day first. */
    val days: List<Pair<LocalDate, List<Entry>>>,
    val names: EntryNames,
    /** The category the list is filtered to (tap a Top spending row), or null. */
    val filter: Category? = null,
    /** Top spending category ids, same order as [topSpending]. */
    val topSpendingIds: List<Long?> = emptyList(),
    /** Home's eye button applies here too. */
    val hidden: Boolean = false,
    /** Chosen currency code; part of the state so a change redraws the screen. */
    val currency: String = com.umar.tailly.ui.common.MoneyFormat.currency,
)

class MoneyViewModel(private val app: TaillyApp) : ViewModel() {

    private val month = MutableStateFlow(YearMonth.now())
    private val filterId = MutableStateFlow<Long?>(null)

    /** The month on screen (Insights opens on it). */
    val currentMonth: YearMonth get() = month.value

    @OptIn(ExperimentalCoroutinesApi::class)
    private val monthEntries = month.flatMapLatest { m ->
        combine(app.moneyRepository.entriesIn(m), kotlinx.coroutines.flow.flowOf(m)) { e, mm -> mm to e }
    }

    val ui: StateFlow<MoneyUi?> = combine(
        monthEntries,
        app.moneyRepository.balances,
        app.moneyRepository.allCategories,
        app.peopleRepository.activePeople,
        combine(filterId, app.profileStore.amountsHidden, app.currency) { f, h, c -> Triple(f, h, c) },
    ) { (m, all), balances, categories, people, (fid, hidden, currency) ->
        val catById = categories.associateBy { it.id }
        // Balance adjustments are not spending or income: keep them out of the totals
        val counted = all.filter { !it.type.name.startsWith("ADJUSTMENT") }
        val entries = if (fid == null) all else all.filter { it.categoryId == fid }
        val top = MoneyMath.sumBy(counted, EntryType.EXPENSE) { it.categoryId }.take(3)
        MoneyUi(
            month = m,
            today = LocalDate.now(),
            totalBalancePaisa = balances.sumOf { it.balancePaisa },
            accountCount = balances.size,
            totals = MoneyMath.totals(if (fid == null) counted else entries),
            topSpendingIds = top.map { it.first },
            filter = fid?.let { catById[it] },
            hidden = hidden,
            currency = currency,
            topSpending = top
                .map { (id, paisa) -> (id?.let { catById[it]?.name } ?: "Other") to paisa },
            days = entries.groupBy { it.date }.toSortedMap(compareByDescending { it }).map { it.key to it.value },
            names = EntryNames(catById, balances.associate { it.account.id to it.account }, people.associateBy { it.id }),
        )
    }
        // Worked out off the drawing thread; if several changes land at once only the newest is drawn
        .flowOn(kotlinx.coroutines.Dispatchers.Default).conflate()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun filterBy(categoryId: Long?) { filterId.value = categoryId }


    /** Jump straight to a month (the month picker). */
    fun setMonth(value: YearMonth) { month.value = value }

    fun previousMonth() { month.value = month.value.minusMonths(1) }
    fun nextMonth() { month.value = month.value.plusMonths(1) }
}

/**
 * Insights asks Activity to show one category when you tap its row. Read once by MoneyFragment.
 * By id, not name: an archived "Food" and a new "Food" are different categories.
 */
object MoneyFilterRequest {
    var categoryId: Long? = null
}
