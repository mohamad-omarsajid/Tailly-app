package com.umar.tailly.ui.home

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.core.content.ContextCompat
import androidx.core.view.doOnPreDraw
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.google.android.material.snackbar.Snackbar
import com.umar.tailly.R
import com.umar.tailly.ui.common.staggerIn
import com.umar.tailly.ui.common.beginRows
import com.umar.tailly.ui.common.arrive
import com.umar.tailly.app
import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.CategoryKind
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Task
import com.umar.tailly.databinding.FragmentHomeBinding
import com.umar.tailly.databinding.ItemEntryRowBinding
import com.umar.tailly.databinding.ItemTaskRowBinding
import com.umar.tailly.databinding.ViewCategoryTileBinding
import com.umar.tailly.ui.common.AccountCards
import com.umar.tailly.ui.common.pop
import com.umar.tailly.ui.common.fanIn
import com.umar.tailly.ui.common.growIn
import com.umar.tailly.ui.common.setTextFaded
import com.umar.tailly.ui.common.EntryNames
import com.umar.tailly.ui.common.EntryRows
import com.umar.tailly.ui.common.TaskRows
import com.umar.tailly.ui.common.TaskTick
import com.umar.tailly.ui.common.Routes
import com.umar.tailly.ui.common.forCategory
import com.umar.tailly.ui.entry.EntryActions
import com.umar.tailly.ui.common.show
import com.umar.tailly.ui.pickers.MoneyPickers
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.DateText
import com.umar.tailly.ui.common.Names
import com.umar.tailly.ui.common.dp
import com.umar.tailly.ui.tasks.TaskFormat
import com.umar.tailly.ui.common.moneyWithCurrency
import com.umar.tailly.ui.common.trimToLineHeight
import com.umar.tailly.ui.common.fitOneLine
import com.umar.tailly.ui.common.driveStatusScrim
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Home tab, as in Figma "Home (built from the design system)".
 * Reads a HomeUi from HomeViewModel and fills in each card. No sums happen here: they're in HomeMath.
 */
class HomeFragment : Fragment(R.layout.fragment_home) {

    private val viewModel: HomeViewModel by viewModels {
        viewModelFactory { initializer { HomeViewModel(requireContext().app) } }
    }

    /** The sections already rose in (only the first time this screen opens). */
    private var entered = false
    /** This view's first data has been drawn (the page animation was released). */
    private var firstDrawn = false
    /** The card shuffled to the front of the stack (kept while the app is open). */
    private var frontAccountId: Long? = null

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    /** What the views show now (reset with the view), so unchanged parts are not rebuilt. */
    private var shownStack: Any? = null
    private var shownHidden: Boolean? = null


    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentHomeBinding.bind(view)
        // The page animation (fade in, or the return) waits until this screen has its data drawn, so no
        // building happens while it plays; 250ms at most, so it can never hang
        postponeEnterTransition(250, java.util.concurrent.TimeUnit.MILLISECONDS)
        firstDrawn = false

        applyInsets()
        binding.scroll.driveStatusScrim()
        setUpQuickAdd()
        // Link style: underlined "See all"
        binding.recentSeeAll.paintFlags = binding.recentSeeAll.paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
        // display/balance has line height 1.0: trim Anton's extra ascent like Figma does

        binding.totalBalance.trimToLineHeight(binding.totalBalance.textSize.toInt())

        binding.hideAmounts.setOnClickListener { viewModel.toggleAmounts() }
        binding.balanceCheckLater.setOnClickListener {
            viewModel.snoozeBalanceCheck()
            // Figma "Home · Balance check moved to tomorrow (Later)"
            Snackbar.make(binding.root, R.string.home_check_moved, Snackbar.LENGTH_LONG)
                .setAction(R.string.undo) { viewModel.unsnoozeBalanceCheck() }
                .setActionTextColor(requireContext().getColor(R.color.action_primary))
                .setAnchorView(requireActivity().findViewById<View>(R.id.navRow))
                .show()
        }
        binding.todayAdd.setOnClickListener { Routes.quickAddTask(this, due = java.time.LocalDate.now()) }
        // The heading and "See all tasks" open the Tasks tab: every task, ever
        val openTasks = View.OnClickListener { requireActivity().findViewById<View>(R.id.tabTasks)?.performClick() }
        binding.todayTitle.setOnClickListener(openTasks)
        binding.todayFooter.setOnClickListener(openTasks)
        binding.spendingAdd.setOnClickListener { Routes.addEntry(this) }
        binding.balanceCheckStart.setOnClickListener { Routes.balanceCheck(this) }
        binding.avatar.setOnClickListener { Routes.drawer(this) }
        // Profile photo from Settings › Edit profile; until one is picked, the user's initials
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                val store = requireContext().app.profileStore
                kotlinx.coroutines.flow.combine(store.avatarUri, store.profile) { uri, profile -> uri to profile?.name.orEmpty() }
                    .collect { (uri, name) ->
                        val initials = { com.umar.tailly.ui.common.Avatars.forName(requireContext(), name) }
                        if (uri == null) binding.avatar.setImageDrawable(initials())
                        else {
                            binding.avatar.setImageDrawable(null)
                            runCatching { binding.avatar.setImageURI(android.net.Uri.parse(uri)) }
                            if (binding.avatar.drawable == null) binding.avatar.setImageDrawable(initials())
                        }
                    }
            }
        }
        binding.cardStack.setOnClickListener { Routes.cards(this) }

        binding.cards.setOnClickListener { Routes.cards(this) }
        binding.recentSeeAll.setOnClickListener { openTab(R.id.tabMoney) }
        binding.todayFooter.setOnClickListener { openTab(R.id.tabTasks) }
        binding.mustPays.setOnClickListener { openTab(R.id.tabTasks) }
        binding.peopleBlock.setOnClickListener { openTab(R.id.tabMoney) }
        binding.spendingRoom.setOnClickListener { Routes.spendingRoomSettings(this) }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.ui.collect { ui -> if (ui != null) show(ui) }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
        shownStack = null
        shownHidden = null
    }

    /** Top: below the status bar. Bottom: room for SmartAddBox + nav + the gesture bar. */
    private fun applyInsets() {
        val extraBottom = resources.getDimensionPixelSize(R.dimen.home_bottom_space)
        ViewCompat.setOnApplyWindowInsetsListener(binding.scroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.content.updatePadding(top = bars.top)
            binding.scroll.updatePadding(bottom = bars.bottom + extraBottom)
            insets
        }
    }

    private fun setUpQuickAdd() {
        val tiles = listOf(
            Triple(binding.tileFood, R.drawable.ic_fork_knife, R.string.tile_food),
            Triple(binding.tileTransport, R.drawable.ic_car, R.string.tile_transport),
            Triple(binding.tileBills, R.drawable.ic_lightbulb, R.string.tile_bills),
            Triple(binding.tileShopping, R.drawable.ic_shopping_bag, R.string.tile_shopping),
            Triple(binding.tileMore, R.drawable.ic_dots_three, R.string.tile_more),
        )
        tiles.forEach { (tile, icon, label) -> bindTile(tile, icon, label) }
        // The last tile has no gap after it
        binding.tileMore.root.updateLayoutParams<LinearLayout.LayoutParams> { marginEnd = 0 }
    }

    private fun bindTile(tile: ViewCategoryTileBinding, icon: Int, label: Int) {
        tile.tileIcon.setImageResource(icon)
        tile.tileLabel.setText(label)
        tile.root.setOnClickListener { quickAdd(label) }
    }

    private fun show(ui: HomeUi) {
        drawQuickTiles(ui)
        val s = ui.summary
        val hidden = ui.amountsHidden
        fun amount(paisa: Long) = if (hidden) MoneyFormat.HIDDEN else MoneyFormat.amount(paisa)

        // ── Header ──
        binding.greeting.text = getString(greetingFor(LocalTime.now()), com.umar.tailly.ui.common.Names.firstWord(ui.name)) // "Ayesha", not "Ayesha Khan"
        binding.date.text = ui.today.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH))
        // Cross-fades when the eye is tapped (or the total changes) instead of snapping
        binding.totalBalance.setTextFaded(requireContext().moneyWithCurrency(
            amount(s.totalBalancePaisa), 32, R.color.text_secondary, R.font.anton_regular,
        ))
        // Long totals (paisa, crores) shrink to fit beside the card stack instead of being cut off
        binding.totalBalance.fitOneLine()
        val across = resources.getQuantityString(R.plurals.home_across_accounts, s.accounts.size, s.accounts.size)
        binding.accountsLine.text = if (s.oldestCheck != null) {
            across + getString(R.string.dot_separator) +
                getString(R.string.home_last_checked, DateText.daysAgo(requireContext(), s.oldestCheck, ui.today))
        } else across
        binding.hideAmounts.setImageResource(if (hidden) R.drawable.ic_eye_slash else R.drawable.ic_eye)
        binding.hideAmounts.contentDescription = getString(if (hidden) R.string.home_show_amounts else R.string.home_hide_amounts)
        // A small pop on the eye when it is tapped (not on the first draw)
        if (shownHidden != null && shownHidden != hidden) binding.hideAmounts.pop()
        shownHidden = hidden

        // The stack is rebuilt only when the accounts (or the day) change, not on every refresh of Home
        val stackKey = s.accounts to ui.today
        if (stackKey != shownStack) {
            val first = shownStack == null
            shownStack = stackKey
            // Tap a card or swipe the stack: the card slides out and Cards fades in as it lands (no pause)
            AccountCards.fillStack(binding.cardStack, s.accounts, ui.today, frontAccountId) { balance, card ->
                frontAccountId = balance.account.id
                AccountCards.bringOut(binding.cardStack, card) { Routes.cardsFromCard(this, balance.account.id) }
            }
            // First time Home opens: the cards are dealt in from the right edge
            if (first && !entered) binding.cardStack.fanIn()
        }

        // ── Today ──
        // The 5 newest open tasks, whatever their date and wherever they were added (Home, Tasks, voice).
        // Late ones show in red. Everything else is one tap away: the heading or "See all tasks" opens Tasks.
        binding.todayCount.text = s.openTotal.toString()
        val rows = binding.todayRows
        rows.beginRows()
        rows.removeAllViews()
        val accounts = s.accounts.associate { it.account.id to it.account }
        s.latest.forEach { task ->
            val late = task.dueDate != null && task.dueDate < ui.today
            rows.addView(taskRow(task, ui, accounts, overdue = late).also { rows.arrive(task.id, it) })
        }
        binding.todayTomorrow.text = resources.getQuantityString(R.plurals.home_open_count, s.openTotal, s.openTotal)

        // ── Balance check ──
        binding.balanceCheckCard.isVisible = s.showBalanceCheck
        // Only the accounts still to check today (one matched already: "2 accounts")
        val n = s.accounts.count { it.account.lastCheckedOn != ui.today }.coerceAtLeast(1)
        binding.balanceCheckMeta.text = resources.getQuantityString(R.plurals.home_balance_check_meta, n, n, (n + 1) / 2)

        // ── Day one (nothing logged yet): empty Today card and "Your first entry starts the month" ──
        val dayOne = s.isDayOne
        val nothingToday = s.openTotal == 0
        // Nothing due today: the Today card is hidden, except on day one where it explains itself
        binding.todayCard.isVisible = !nothingToday || dayOne
        binding.todayCount.isVisible = !nothingToday
        binding.todayRows.isVisible = !nothingToday
        binding.todayFooter.isVisible = !nothingToday
        binding.todayEmpty.root.isVisible = nothingToday
        if (nothingToday) binding.todayEmpty.show(R.drawable.ic_check_square, R.string.home_nothing_due_title,
            R.string.home_nothing_due_message, R.string.home_add_task) { Routes.quickAddTask(this, due = ui.today) }
        if (dayOne) {
            binding.accountsLine.text = across + getString(R.string.dot_separator) + getString(R.string.home_set_up_today)
            binding.dayOneEmpty.show(R.drawable.ic_money, R.string.home_first_entry_title, R.string.home_first_entry_message)
        }
        binding.dayOneCard.isVisible = dayOne
        binding.blocksRow.isVisible = !dayOne
        binding.recentCard.isVisible = !dayOne

        // ── Spending room (limit set) or This month (no limit): Figma MoneyBlock tone=brand ──
        val room = s.spending
        binding.spendingRoom.isVisible = !dayOne
        val brandInk = R.color.text_on_brand_secondary
        if (room == null) {
            binding.spendingTitle.setText(R.string.home_this_month)
            binding.leftThisWeekLabel.setText(R.string.home_out)
            binding.leftThisMonthLabel.setText(R.string.home_in)
            binding.leftThisWeek.text = blockMoney(amount(s.monthOutPaisa), brandInk)
            binding.leftThisMonth.text = blockMoney(amount(s.monthInPaisa), brandInk)
            binding.spendingFootnote.setText(R.string.home_set_a_limit)
            drawDayBars(s.monthDays)
        } else {
            binding.spendingTitle.setText(R.string.home_spending_room)
            binding.leftThisWeekLabel.setText(R.string.home_left_this_week)
            val over = room.state == SpendingRoom.State.OVER
            binding.leftThisMonthLabel.setText(if (over) R.string.home_over_this_month else R.string.home_left_this_month)
            binding.leftThisWeek.text = blockMoney(amount(room.leftThisWeekPaisa), brandInk)
            binding.leftThisMonth.text = blockMoney(amount(kotlin.math.abs(room.leftThisMonthPaisa)), brandInk)
            binding.spendingFootnote.text = when (room.state) {
                SpendingRoom.State.OVER -> getString(R.string.home_over_by, MoneyFormat.withCode(amount(-room.leftThisMonthPaisa)))
                SpendingRoom.State.CLOSE -> if (room.mustPaysCounted) getString(R.string.home_close_to_limit, MoneyFormat.withCode(amount(room.unpaidMustPaysPaisa)))
                    else getString(R.string.home_close_plain)
                SpendingRoom.State.PLAIN -> getString(R.string.home_of_limit, MoneyFormat.withCode(amount(room.limitPaisa)))
                SpendingRoom.State.ALL_PAID -> getString(R.string.home_all_must_pays_paid)
                SpendingRoom.State.NORMAL -> getString(R.string.home_after_must_pays, MoneyFormat.withCode(amount(room.unpaidMustPaysPaisa)))
            }
            drawDayBars(room.days)
        }

        // ── Must-pays ──
        val mp = s.mustPays
        binding.mustPaysPaid.text = blockMoney(amount(mp.paidPaisa), R.color.text_on_highlight_secondary)
        drawTrack(binding.mustPaysTrack, mp.paidCount, mp.total, R.color.text_on_highlight, R.color.border_on_highlight)
        binding.mustPaysFootnote.text = if (mp.total == 0) {
            // No monthly bills due this month: say how to add one, not "0 of 0 paid"
            getString(R.string.home_must_pays_none)
        } else if (mp.left.isEmpty()) {
            getString(R.string.home_must_pays_all_paid, mp.paidCount, mp.total)
        } else {
            getString(R.string.home_must_pays_left, mp.paidCount, mp.total, mp.left.joinToString(", ") { it.title })
        }

        // ── People ──
        val p = s.people
        binding.owedToMe.text = blockMoney(amount(p.owedToMePaisa), R.color.text_secondary)
        binding.iOwe.text = blockMoney(amount(p.iOwePaisa), R.color.text_secondary)
        val peopleCount = resources.getQuantityString(R.plurals.home_people_count, p.peopleCount, p.peopleCount)
        binding.peopleFootnote.text = if (p.overdueCount > 0) {
            getString(R.string.home_people_overdue, peopleCount, p.overdueCount)
        } else peopleCount

        // ── Recent ──
        binding.recentRows.beginRows()
        binding.recentRows.removeAllViews()
        val names = EntryNames(ui.categories, accounts, ui.people)
        s.recent.forEach {
            binding.recentRows.addView(EntryRows.create(layoutInflater, binding.recentRows, it, names, hidden, onLongClick = { e, v -> EntryActions.showLongPress(this, e, v) }) { e -> Routes.entryDetail(this, e.id) }
                .also { row -> binding.recentRows.arrive(it.id, row) }) // an entry just saved slides in
        }
        // First data on this screen: its sections rise in one after another (once)
        if (!entered) { entered = true; binding.cards.staggerIn() }
        if (!firstDrawn) { firstDrawn = true; binding.root.doOnPreDraw { startPostponedEnterTransition() } }
        // Build the Cards page while Home sits idle, so pulling a card out never waits for it
        com.umar.tailly.ui.common.ViewPrewarm.schedule(requireActivity(), R.layout.cards_fragment)
    }

    // ───────────── Rows ─────────────

    private fun taskRow(task: Task, ui: HomeUi, accounts: Map<Long, Account>, overdue: Boolean): View {
        val where = task.accountId?.let { accounts[it] }?.let { Names.firstWord(it.name) } ?: ui.lists[task.listId]?.name.orEmpty()
        val second = when {
            overdue -> {
                val late = ChronoUnit.DAYS.between(task.dueDate, ui.today).toInt()
                if (late == 1) getString(R.string.one_day_late) else getString(R.string.days_late, late)
            }
            // Any date but today: its day ("Tomorrow", "Fri 13 Nov") and time if it has one
            task.dueDate != null && task.dueDate != ui.today -> listOfNotNull(
                DateText.dayLabel(requireContext(), task.dueDate, ui.today), task.dueTimeMinutes?.let { DateText.time(it) },
            ).joinToString(", ")
            task.dueTimeMinutes != null -> DateText.time(task.dueTimeMinutes)
            task.repeat != null -> getString(TaskFormat.repeatLabel(task.repeat))
            else -> null
        }
        val meta = listOfNotNull(where.ifBlank { null }, second).joinToString(getString(R.string.dot_separator))
        // Home's Today card shows no stars (Figma); ticking works the same as in Tasks
        return TaskRows.create(layoutInflater, binding.todayRows, task, meta, overdue, ui.amountsHidden, showStar = false) {
            TaskTick.tick(this, binding.root, it)
        }
    }

    // ───────────── Small pieces ─────────────

    private fun blockMoney(amount: String, @ColorRes currencyColor: Int): CharSequence =
        requireContext().moneyWithCurrency(amount, 12, currencyColor, R.font.geist_medium)

    private fun groupLabel(text: String, @ColorRes colorRes: Int): View =
        TextView(requireContext()).apply {
            setTextAppearance(R.style.TextAppearance_Tailly_BodySm_Medium)
            setTextColor(color(colorRes))
            this.text = text
        }

    private fun gap(heightDp: Int): View = View(requireContext()).apply {
        layoutParams = ViewGroup.LayoutParams(1, dp(heightDp))
    }

    /** Spending room bars: 36dp tall area, tallest day = 34dp, days still to come = 4dp track. */
    private fun drawDayBars(days: List<Long?>) {
        val container = binding.dayBars
        container.removeAllViews()
        val max = days.filterNotNull().maxOrNull()?.takeIf { it > 0 } ?: 1L
        days.forEachIndexed { index, value ->
            val height = if (value == null) dp(4) else (dp(34) * value.toFloat() / max).roundToInt().coerceAtLeast(dp(4))
            val bar = View(requireContext())
            bar.background = rounded(if (value == null) R.color.bg_on_brand_track else R.color.text_on_brand, 2)
            container.addView(bar, LinearLayout.LayoutParams(0, height, 1f).apply { if (index > 0) marginStart = dp(4) })
            // First time on screen: the days grow up from the baseline, left to right
            if (!entered && com.umar.tailly.ui.common.Motion.extras) {
                bar.pivotY = height.toFloat(); bar.scaleY = 0f
                bar.animate().scaleY(1f).setStartDelay(150L + 18L * index).setDuration(380).setInterpolator(com.umar.tailly.ui.common.Motion.move).start()
            }
        }
    }

    /** Must-pays track: one 6dp segment per must-pay, paid ones dark. */
    private fun drawTrack(container: LinearLayout, done: Int, total: Int, @ColorRes on: Int, @ColorRes off: Int) {
        container.removeAllViews()
        container.isVisible = total > 0
        repeat(total) { i ->
            val seg = View(requireContext())
            seg.background = rounded(if (i < done) on else off, 3)
            container.addView(seg, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                if (i > 0) marginStart = dp(4)
            })
            if (!entered) seg.growIn(delay = 150L + 50L * i) // first time: segments fill in left to right
        }
    }

    private fun rounded(@ColorRes colorRes: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color(colorRes))
        cornerRadius = dp(radiusDp).toFloat()
    }

    private fun greetingFor(time: LocalTime) = when {
        time.hour < 12 -> R.string.home_greeting_morning
        time.hour < 17 -> R.string.home_greeting_afternoon
        else -> R.string.home_greeting_evening
    }

    /** Switch tabs the same way the nav bar does (keeps each tab's back stack). */
    private fun openTab(tabId: Int) {
        requireActivity().findViewById<View>(tabId)?.performClick()
    }

    /**
     * The four Quick add tiles follow Settings › Categories ("Show in Quick add"), in their order.
     * Until the categories load, the Figma defaults (Food, Transport, Bills, Shopping) stay.
     */
    private fun drawQuickTiles(ui: HomeUi) {
        val picks = ui.categories.values
            .filter { it.kind == CategoryKind.EXPENSE && it.showInQuickAdd && !it.isArchived }
            .sortedWith(compareBy({ it.sortOrder }, { it.name }))
            .take(4)
        if (picks.isEmpty()) return
        val slots = listOf(binding.tileFood, binding.tileTransport, binding.tileBills, binding.tileShopping)
        slots.forEachIndexed { i, tile ->
            val category = picks.getOrNull(i)
            tile.root.isVisible = category != null
            if (category != null) {
                tile.tileIcon.setImageResource(com.umar.tailly.ui.common.Icons.forCategory(requireContext(), category))
                tile.tileLabel.text = category.name
                tile.root.setOnClickListener { Routes.addEntry(this, categoryId = category.id) }
            }
        }
    }

    /** Quick add tile → Add entry with that expense category picked; More → the category picker first. */
    private fun quickAdd(label: Int) {
        if (label == R.string.tile_more) {
            MoneyPickers.category(this, CategoryKind.EXPENSE, null) { id -> Routes.addEntry(this, categoryId = id) }
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            val id = requireContext().app.database.categoryDao().findByName(getString(label), CategoryKind.EXPENSE)?.id ?: -1L
            Routes.addEntry(this@HomeFragment, categoryId = id)
        }
    }

    private fun color(@ColorRes id: Int) = ContextCompat.getColor(requireContext(), id)
}

/** Home lists at most this many undated tasks (the rest are in Tasks; the count shows them all). */
