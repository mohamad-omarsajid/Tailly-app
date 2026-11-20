package com.umar.tailly.ui.money

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.fragment.findNavController
import com.umar.tailly.R
import com.umar.tailly.TaillyApp
import com.umar.tailly.app
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.databinding.InsightsFragmentBinding
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.driveStatusScrim
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * One CategoryBar row: label, amount, and its share of the biggest row.
 * [id] is the category (or person) id the row groups by, so two categories with the same name
 * (an archived "Food" and a new one) stay separate rows, as in Money. null = no category / no payer.
 */
data class InsightRow(val id: Long?, val label: String?, val paisa: Long)

/** A SectionCard of rows ("By category", "By source", "By person"). */
data class InsightGroup(val title: Int, val rows: List<InsightRow>)

data class InsightsUi(
    val month: YearMonth,
    val today: LocalDate,
    val income: Boolean,
    val totalPaisa: Long,
    val groups: List<InsightGroup>,
    /** First day anything was logged in Tailly, null when nothing is. */
    val startedOn: LocalDate?,
    /** "Hide amounts" (Home's eye button) applies here too. */
    val hidden: Boolean = false,
    /** Chosen currency code; part of the state so a change redraws the screen. */
    val currency: String = MoneyFormat.currency,
)

private data class InsightsOptions(val month: YearMonth, val income: Boolean, val hidden: Boolean, val currency: String)

/**
 * Money · Insights. Only income and expenses count: transfers, lending and ADJUSTMENT_* entries
 * (balance check fixes, "Not recorded") are left out so Insights stay honest.
 */
class InsightsViewModel(app: TaillyApp, firstMonth: YearMonth) : ViewModel() {

    val month = MutableStateFlow(firstMonth)
    val income = MutableStateFlow(false)

    private val repo = app.moneyRepository

    @OptIn(ExperimentalCoroutinesApi::class)
    val ui: StateFlow<InsightsUi?> = combine(
        combine(month, income, app.profileStore.amountsHidden, app.currency) { m, i, h, c -> InsightsOptions(m, i, h, c) },
        // Tagged with its month: right after a month change the old month's list can still be the latest
        month.flatMapLatest { m -> repo.entriesIn(m).map { m to it } },
        repo.allCategories,
        app.database.personDao().observeAll(),
        repo.firstEntryDate,
    ) { (m, inc, hidden, currency), (entriesMonth, entries), categories, people, startedOn ->
        val catNames = categories.associate { it.id to it.name }
        val personNames = people.associate { it.id to it.name }
        // Group by id, then name the row: same-name categories (archived + new) stay apart
        val inMonth = if (entriesMonth == m) entries else emptyList()
        val groups = if (inc) {
            val list = inMonth.filter { it.type == EntryType.INCOME }
            listOf(
                InsightGroup(R.string.insights_by_source, rows(list, catNames) { it.categoryId }),
                InsightGroup(R.string.insights_by_person, rows(list, personNames) { it.personId }),
            ).filter { it.rows.isNotEmpty() }
        } else {
            val list = inMonth.filter { it.type == EntryType.EXPENSE }
            listOf(InsightGroup(R.string.insights_by_category, rows(list, catNames) { it.categoryId }))
                .filter { it.rows.isNotEmpty() }
        }
        val counted = inMonth.filter { it.type == if (inc) EntryType.INCOME else EntryType.EXPENSE }
        InsightsUi(
            month = m,
            today = LocalDate.now(),
            income = inc,
            totalPaisa = counted.sumOf { it.amountPaisa },
            groups = groups,
            startedOn = startedOn,
            hidden = hidden,
            currency = currency,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun rows(
        list: List<com.umar.tailly.data.local.Entry>,
        names: Map<Long, String>,
        key: (com.umar.tailly.data.local.Entry) -> Long?,
    ): List<InsightRow> =
        list.groupBy(key)
            // An id whose category/person is gone falls back to "Other" / "No payer set", like a missing one
            .map { (id, items) -> InsightRow(id, id?.let(names::get), items.sumOf { it.amountPaisa }) }
            .sortedByDescending { it.paisa }

    fun previousMonth() { month.value = month.value.minusMonths(1) }
    fun nextMonth() { if (month.value < YearMonth.now()) month.value = month.value.plusMonths(1) }
}

/** Money · Insights (Figma 217:7342 spending, 217:7462 income, 248:9886 empty month). Arg "month" = YearMonth or null. */
class InsightsFragment : Fragment(R.layout.insights_fragment) {

    private val viewModel: InsightsViewModel by viewModels {
        viewModelFactory {
            initializer {
                val month = arguments?.getString("month")?.let { runCatching { YearMonth.parse(it) }.getOrNull() } ?: YearMonth.now()
                InsightsViewModel(requireContext().app, month)
            }
        }
    }

    private var _binding: InsightsFragmentBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = InsightsFragmentBinding.bind(view)

        ViewCompat.setOnApplyWindowInsetsListener(binding.scroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.content.updatePadding(top = bars.top + dp(20))
            binding.scroll.updatePadding(bottom = bars.bottom)
            insets
        }
        binding.scroll.driveStatusScrim()

        binding.topBar.topTitle.setText(R.string.insights_title)
        binding.topBar.topSubtitle.isVisible = false
        binding.topBar.topAction.isVisible = false
        binding.topBar.topBack.isVisible = true
        binding.topBar.topBack.setOnClickListener { findNavController().navigateUp() }
        binding.segSpending.setOnClickListener { viewModel.income.value = false }
        binding.segIncome.setOnClickListener { viewModel.income.value = true }
        binding.prevMonth.setOnClickListener { viewModel.previousMonth() }
        binding.nextMonth.setOnClickListener { viewModel.nextMonth() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.ui.collect { if (it != null) show(it) }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun show(ui: InsightsUi) {
        val ctx = requireContext()
        // SegmentedControl: selected = tint-strong pill, primary text
        listOf(binding.segSpending to !ui.income, binding.segIncome to ui.income).forEach { (seg, on) ->
            seg.setBackgroundResource(if (on) R.drawable.bg_segment_selected else 0)
            seg.setTextColor(ctx.getColor(if (on) R.color.text_primary else R.color.text_secondary))
        }

        binding.monthTitle.text = ui.month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH))
        // Next is disabled on the current month (MonthSwitcher)
        binding.nextMonth.isEnabled = ui.month < YearMonth.from(ui.today)

        val monthName = ui.month.format(DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH))
        val current = ui.month == YearMonth.from(ui.today)
        val empty = ui.groups.isEmpty()
        binding.amount.amountCurrency.text = ui.currency
        binding.amount.amountValue.text = MoneyFormat.amountOrHidden(ui.totalPaisa, ui.hidden)
        binding.amount.amountHelper.text = when {
            empty -> getString(R.string.insights_nothing_logged, monthName)
            ui.income -> getString(if (current) R.string.insights_came_in_so_far else R.string.insights_came_in, monthName)
            else -> {
                val n = ui.groups.first().rows.size
                getString(
                    if (current) R.string.insights_spent_so_far else R.string.insights_spent,
                    monthName,
                    resources.getQuantityString(R.plurals.insights_categories, n, n),
                )
            }
        }

        binding.empty.isVisible = empty
        binding.footer.isVisible = !empty
        if (empty) {
            val started = ui.startedOn
            binding.emptyMessage.text = if (started != null && ui.month < YearMonth.from(started)) {
                getString(
                    R.string.insights_empty_before_start,
                    started.format(DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)),
                    started.format(DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH)),
                    getString(if (ui.income) R.string.insights_word_income else R.string.insights_word_spending),
                )
            } else {
                getString(if (ui.income) R.string.insights_empty_income else R.string.insights_empty_spending, monthName)
            }
        }

        binding.cards.removeAllViews()
        ui.groups.forEach { binding.cards.addView(card(it, ui.hidden)) }
    }

    /** SectionCard (92:3402): 36 header with the title, 12, then CategoryBars 14 apart. */
    private fun card(group: InsightGroup, hidden: Boolean): View {
        val ctx = requireContext()
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_surface)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(16) }
        }
        card.addView(TextView(ctx).apply {
            setTextAppearance(R.style.TextAppearance_Tailly_HeadingH5)
            includeFontPadding = false
            gravity = android.view.Gravity.CENTER_VERTICAL
            minHeight = dp(36)
            setText(group.title)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)))

        val biggest = group.rows.maxOfOrNull { it.paisa }?.coerceAtLeast(1L) ?: 1L
        group.rows.forEachIndexed { i, row ->
            val label = row.label ?: getString(
                if (group.title == R.string.insights_by_person) R.string.insights_no_payer else R.string.insights_other,
            )
            card.addView(bar(label, row.paisa, hidden, row.paisa.toFloat() / biggest, if (i == 0) dp(12) else dp(14)).apply {
                // "Tap a row to see its entries in Activity": category rows open Activity filtered to it
                if (group.title != R.string.insights_by_person && row.id != null && row.label != null) setOnClickListener {
                    MoneyFilterRequest.categoryId = row.id
                    findNavController().navigateUp()
                }
            })
        }
        return card
    }

    /** CategoryBar (171:4173): "Food   PKR 6,200" over a 6dp sand bar, 6 apart. Fill = exact ratio to the biggest. */
    private fun bar(name: String, paisa: Long, hidden: Boolean, fraction: Float, gapAbove: Int): View {
        val ctx = requireContext()
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = gapAbove }
        }
        val top = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(TextView(ctx).apply {
            setTextAppearance(R.style.TextAppearance_Tailly_BodyMd)
            includeFontPadding = false
            androidx.core.widget.TextViewCompat.setLineHeight(this, dp(20))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            text = name
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        top.addView(TextView(ctx).apply {
            setTextAppearance(R.style.TextAppearance_Tailly_BodyMd_Medium)
            includeFontPadding = false
            androidx.core.widget.TextViewCompat.setLineHeight(this, dp(20))
            maxLines = 1
            text = MoneyFormat.money(paisa, hidden)
        })
        row.addView(top)
        val track = FrameLayout(ctx).apply { setBackgroundResource(R.drawable.bg_track) }
        row.addView(track, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(6)).apply { topMargin = dp(6) })
        track.post {
            val fill = View(ctx).apply { setBackgroundResource(R.drawable.bg_track_fill_highlight) }
            track.addView(fill, FrameLayout.LayoutParams((track.width * fraction).roundToInt().coerceAtLeast(dp(6)), dp(6)))
        }
        return row
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()
}
