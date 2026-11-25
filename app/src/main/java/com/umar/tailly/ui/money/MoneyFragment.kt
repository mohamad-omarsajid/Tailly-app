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
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.umar.tailly.R
import com.umar.tailly.ui.common.staggerIn
import com.umar.tailly.app
import com.umar.tailly.data.local.CategoryKind
import com.umar.tailly.databinding.FragmentMoneyBinding
import com.umar.tailly.ui.common.EntryRows
import com.umar.tailly.ui.common.dp
import com.umar.tailly.ui.common.Routes
import com.umar.tailly.ui.entry.EntryActions
import com.umar.tailly.ui.common.Chips
import com.umar.tailly.ui.common.driveStatusScrim
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.moneyWithCurrency
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Money tab, Activity section (Figma "Money · Activity"). Accounts and People sections come next. */
class MoneyFragment : Fragment(R.layout.fragment_money) {

    private val viewModel: MoneyViewModel by viewModels {
        viewModelFactory { initializer { MoneyViewModel(requireContext().app) } }
    }

    /** The sections already rose in (only the first time this screen opens). */
    private var entered = false

    private var _binding: FragmentMoneyBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentMoneyBinding.bind(view)

        val extraBottom = resources.getDimensionPixelSize(R.dimen.tab_bottom_space)
        ViewCompat.setOnApplyWindowInsetsListener(binding.scroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.content.updatePadding(top = bars.top + dp(20))
            binding.scroll.updatePadding(bottom = bars.bottom + extraBottom)
            insets
        }

        binding.scroll.driveStatusScrim()
        binding.topBar.topTitle.setText(R.string.tab_money)
        // The app-wide eye, right here: no need to go back to Home to show or hide amounts
        com.umar.tailly.ui.common.EyeButton.attach(this, binding.topBar.topEye)
        binding.prevMonth.setOnClickListener { viewModel.previousMonth() }
        binding.nextMonth.setOnClickListener { viewModel.nextMonth() }
        binding.insightsLink.setOnClickListener { Routes.insights(this, viewModel.currentMonth) }
        binding.topBar.topAction.setOnClickListener {
            when (section) {
                Section.ACTIVITY -> Routes.addEntry(this)
                Section.ACCOUNTS -> Routes.addAccount(this)
                Section.PEOPLE -> Routes.newPerson(this)
            }
        }
        binding.emptyMonthAdd.setOnClickListener { Routes.addEntry(this) }
        binding.segActivity.setOnClickListener { showSection(Section.ACTIVITY) }
        binding.segAccounts.setOnClickListener { showSection(Section.ACCOUNTS) }
        binding.segPeople.setOnClickListener { showSection(Section.PEOPLE) }
        showSection(savedInstanceState?.getString(KEY_SECTION)?.let { Section.valueOf(it) } ?: section)

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.ui.collect { if (it != null) show(it) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Back from Insights after tapping a category row
        MoneyFilterRequest.categoryId?.let { id ->
            MoneyFilterRequest.categoryId = null
            showSection(Section.ACTIVITY)
            viewModel.filterBy(id)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_SECTION, section.name)
    }

    private enum class Section(val fragmentClass: String?) {
        ACTIVITY(null),
        ACCOUNTS("com.umar.tailly.ui.cards.AccountsSectionFragment"),
        PEOPLE("com.umar.tailly.ui.people.PeopleSectionFragment"),
    }

    private var section = lastSection

    /**
     * Activity is drawn here; Accounts and People are child fragments in sectionHost.
     * The selected segment is a tint-strong pill with primary text (Figma SegmentedControl).
     */
    private fun showSection(s: Section) {
        section = s
        lastSection = s
        // The pill slides to the tapped section
        com.umar.tailly.ui.common.Segments.select(
            listOf(binding.segActivity, binding.segAccounts, binding.segPeople),
            listOf(Section.ACTIVITY, Section.ACCOUNTS, Section.PEOPLE).indexOf(s),
        )
        binding.activityPane.isVisible = s == Section.ACTIVITY
        binding.sectionHost.isVisible = s != Section.ACTIVITY
        val cls = s.fragmentClass ?: return
        val current = childFragmentManager.findFragmentById(R.id.sectionHost)
        if (current?.javaClass?.name == cls) return
        val child = childFragmentManager.fragmentFactory.instantiate(requireContext().classLoader, cls)
        childFragmentManager.beginTransaction().replace(R.id.sectionHost, child).commit()
    }

    private companion object {
        const val KEY_SECTION = "money_section"
        /** Coming back to the Money tab shows the segment you left it on. */
        var lastSection = Section.ACTIVITY
    }

    private fun show(ui: MoneyUi) {
        binding.topBar.topSubtitle.text = resources.getQuantityString(
            R.plurals.money_subtitle, ui.accountCount, ui.accountCount, MoneyFormat.amountOrHidden(ui.totalBalancePaisa, ui.hidden), ui.currency,
        )
        val monthName = ui.month.format(DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH))
        binding.monthTitle.text = ui.month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH))
        val isCurrent = ui.month == java.time.YearMonth.from(ui.today)
        binding.insightsTitle.text = when {
            ui.filter != null -> getString(R.string.money_filter_title, ui.filter.name, monthName)
            isCurrent -> getString(R.string.money_so_far, monthName)
            else -> monthName
        }
        drawFilter(ui)
        val empty = ui.days.isEmpty() && ui.filter == null
        binding.insights.isVisible = !empty
        binding.emptyMonthTitle.text = getString(R.string.money_empty_month, monthName)

        binding.totalOut.text = requireContext().moneyWithCurrency(MoneyFormat.amountOrHidden(ui.totals.expensePaisa, ui.hidden), 12, R.color.text_secondary, R.font.geist_medium, ui.currency)
        binding.totalIn.text = requireContext().moneyWithCurrency(MoneyFormat.amountOrHidden(ui.totals.incomePaisa, ui.hidden), 12, R.color.text_secondary, R.font.geist_medium, ui.currency)
        // Filtered to one category: only its own column means anything (Food has no "In", Salary no "Out")
        val kind = ui.filter?.kind
        binding.totalOutColumn.isVisible = kind != CategoryKind.INCOME
        binding.totalInColumn.isVisible = kind != CategoryKind.EXPENSE
        (binding.totalInColumn.layoutParams as LinearLayout.LayoutParams).let { lp ->
            val start = if (binding.totalOutColumn.isVisible) dp(16) else 0
            if (lp.marginStart != start) { lp.marginStart = start; binding.totalInColumn.layoutParams = lp }
        }

        // Top spending: the biggest category fills the track, others in proportion
        val top = binding.topCategories
        top.removeAllViews()
        val hasSpending = ui.topSpending.isNotEmpty() && ui.filter == null
        binding.insightsDivider.isVisible = hasSpending
        binding.topSpendingLabel.isVisible = hasSpending
        top.isVisible = hasSpending
        val max = ui.topSpending.maxOfOrNull { it.second }?.takeIf { it > 0 } ?: 1L
        ui.topSpending.forEachIndexed { i, (name, paisa) -> top.addView(categoryRow(name, paisa, ui.hidden, paisa.toFloat() / max, i > 0).apply {
            setOnClickListener { viewModel.filterBy(ui.topSpendingIds.getOrNull(i)) }
        }) }

        // One SectionCard per day
        val days = binding.days
        days.removeAllViews()
        ui.days.forEach { (date, entries) ->
            val card = LinearLayout(requireContext(), null, 0, R.style.Tailly_SectionCard).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(12) }
                orientation = LinearLayout.VERTICAL
            }
            val label = date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))
            val title = when (date) {
                ui.today -> getString(R.string.money_today_day, label)
                ui.today.minusDays(1) -> getString(R.string.money_yesterday_day, label)
                else -> label
            }
            card.addView(TextView(requireContext()).apply {
                setTextAppearance(R.style.TextAppearance_Tailly_HeadingH5)
                text = title
                minHeight = dp(36)
                gravity = android.view.Gravity.CENTER_VERTICAL
            })
            val rows = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(12) }
            }
            entries.forEach { rows.addView(EntryRows.create(layoutInflater, rows, it, ui.names, ui.hidden, onLongClick = { e, v -> EntryActions.showLongPress(this, e, v) }) { e -> Routes.entryDetail(this, e.id) }) }
            card.addView(rows)
            days.addView(card)
        }
        binding.emptyMonth.isVisible = empty
        // First data on this screen: its sections rise in one after another (once)
        if (!entered) { entered = true; binding.activityPane.staggerIn() }
    }

    /** "Food   PKR 6,200" over a 6dp sand bar. */
    private fun categoryRow(name: String, paisa: Long, hidden: Boolean, fraction: Float, gapAbove: Boolean): View {
        val ctx = requireContext()
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { if (gapAbove) topMargin = dp(12) }
        }
        val top = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(TextView(ctx).apply {
            setTextAppearance(R.style.TextAppearance_Tailly_BodyMd)
            text = name
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(TextView(ctx).apply {
            setTextAppearance(R.style.TextAppearance_Tailly_BodyMd_Medium)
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

    /** The white "Freelance  ×" chip; tapping it shows every entry again. */
    private fun drawFilter(ui: MoneyUi) {
        val row = binding.filterRow
        row.removeAllViews()
        row.isVisible = ui.filter != null
        val filter = ui.filter ?: return
        val chip = Chips.make(requireContext(), filter.name, selected = true) { viewModel.filterBy(null) }
        chip.contentDescription = getString(R.string.money_clear_filter)
        chip.addView(android.widget.ImageView(requireContext()).apply {
            setImageResource(R.drawable.ic_x)
            imageTintList = android.content.res.ColorStateList.valueOf(requireContext().getColor(R.color.text_inverse))
        }, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginStart = dp(12) })
        row.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }
}
