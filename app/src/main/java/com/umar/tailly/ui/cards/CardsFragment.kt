package com.umar.tailly.ui.cards

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavOptions
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.MarginPageTransformer
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.snackbar.Snackbar
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.money.AccountBalance
import com.umar.tailly.data.money.MoneyMath
import com.umar.tailly.databinding.CardsFragmentBinding
import com.umar.tailly.ui.common.AccountCards
import com.umar.tailly.ui.common.EntryRows
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.Routes
import com.umar.tailly.ui.common.driveStatusScrim
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt

/**
 * Cards (Figma 162:1732): swipe between account cards; the card in view drives the summary,
 * the actions and its recent entries. Argument accountId picks the first card in view (-1 = first).
 */
class CardsFragment : Fragment(R.layout.cards_fragment) {

    private val viewModel: CardsViewModel by viewModels {
        viewModelFactory { initializer { CardsViewModel(requireContext().app) } }
    }

    private var _binding: CardsFragmentBinding? = null
    private val binding get() = _binding!!

    private val adapter = CardAdapter()
    private var ui: CardsUi? = null
    private var recentTotal = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (viewModel.focusedId == -1L) viewModel.focusedId = arguments?.getLong(ARG_ACCOUNT_ID, -1L) ?: -1L
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = CardsFragmentBinding.bind(view)

        ViewCompat.setOnApplyWindowInsetsListener(binding.scroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.content.updatePadding(top = bars.top + dp(20))
            binding.scroll.updatePadding(bottom = bars.bottom + dp(16))
            insets
        }
        binding.scroll.driveStatusScrim()

        binding.topBar.topBack.isVisible = true
        binding.topBar.topBack.setOnClickListener { findNavController().navigateUp() }
        binding.topBar.topTitle.setText(R.string.cards_title)
        binding.topBar.topAction.contentDescription = getString(R.string.cards_add_account)
        binding.topBar.topAction.setOnClickListener { Routes.addAccount(this) }

        setUpPager()

        binding.checkNow.setOnClickListener { Routes.balanceCheck(this, focused()?.account?.id ?: -1L) }
        binding.addEntry.setOnClickListener { focused()?.let { Routes.addEntry(this, accountId = it.account.id) } }
        binding.transfer.setOnClickListener {
            focused()?.let { Routes.addEntry(this, type = EntryType.TRANSFER, accountId = it.account.id) }
        }
        binding.edit.setOnClickListener { focused()?.let { openEdit(it.account.id) } }
        binding.seeAll.paintFlags = binding.seeAll.paintFlags or Paint.UNDERLINE_TEXT_FLAG
        binding.seeAll.setOnClickListener {
            if (recentTotal > RECENT_COUNT) viewModel.showAll = !viewModel.showAll
            showDetails()
        }

        // "Account updated." from Edit account, with a real Undo
        parentFragmentManager.setFragmentResultListener(EditAccountFragment.RESULT_UPDATED, viewLifecycleOwner) { _, result ->
            val before = EditAccountFragment.accountFrom(result) ?: return@setFragmentResultListener
            Snackbar.make(binding.root, R.string.cards_account_updated, Snackbar.LENGTH_LONG)
                .setAction(R.string.cards_undo) { viewModel.restore(before) }
                .show()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.ui.collect { if (it != null) show(it) }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
        ui = null
    }

    // ── Carousel ──

    private fun setUpPager() {
        val pager = binding.pager
        val recycler = pager.getChildAt(0) as RecyclerView
        recycler.clipToPadding = false
        recycler.clipChildren = false
        recycler.overScrollMode = View.OVER_SCROLL_NEVER
        // Each page is a 350 card, 16 from the left; the next card peeks in on the right.
        // Padding is set before the adapter so the first layout already has the right page width.
        val screen = resources.displayMetrics.widthPixels
        recycler.setPadding(dp(16), 0, (screen - dp(16) - dp(CARD_WIDTH)).coerceAtLeast(dp(16)), 0)
        pager.doOnLayout {
            val end = (pager.width - dp(16) - dp(CARD_WIDTH)).coerceAtLeast(dp(16))
            if (recycler.paddingEnd != end) recycler.setPadding(dp(16), 0, end, 0)
        }
        pager.offscreenPageLimit = 2
        pager.adapter = adapter
        pager.setPageTransformer(MarginPageTransformer(dp(12)))
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                val id = adapter.items.getOrNull(position)?.account?.id ?: return
                if (id != viewModel.focusedId) {
                    viewModel.focusedId = id
                    viewModel.showAll = false
                }
                // onPageSelected can fire inside ViewPager2's own layout pass; views added then never get
                // laid out (the recent rows stayed 0x0). Run after the pass instead.
                binding.root.post {
                    if (_binding == null) return@post
                    drawDots()
                    showDetails()
                }
            }
        })
    }

    private fun show(ui: CardsUi) {
        this.ui = ui
        val balances = ui.balances
        if (balances.isEmpty()) {
            // The last account was archived or deleted: nothing to show here
            val nav = findNavController()
            if (nav.currentDestination?.id == R.id.cardsFragment) nav.navigateUp()
            return
        }
        binding.topBar.topSubtitle.text = resources.getQuantityString(
            R.plurals.cards_subtitle, balances.size, balances.size, MoneyFormat.withCode(CardsText.number(ui.total, ui.hidden)),
        )

        adapter.submit(balances, ui.today, ui.hidden)
        val index = balances.indexOfFirst { it.account.id == viewModel.focusedId }.takeIf { it >= 0 } ?: 0
        viewModel.focusedId = balances[index].account.id
        if (binding.pager.currentItem != index) binding.pager.setCurrentItem(index, false)

        drawDots()
        showDetails()
    }

    private fun focused(): AccountBalance? = ui?.balances?.firstOrNull { it.account.id == viewModel.focusedId }

    /** PageDots: hidden for a single account. */
    private fun drawDots() {
        val count = adapter.itemCount
        val dots = binding.dots
        dots.isVisible = count > 1
        dots.removeAllViews()
        if (count <= 1) return
        val current = binding.pager.currentItem
        repeat(count) { i ->
            val active = i == current
            dots.addView(View(requireContext()).apply {
                setBackgroundResource(if (active) R.drawable.cards_dot_active else R.drawable.cards_dot)
            }, LinearLayout.LayoutParams(dp(if (active) 18 else 6), dp(6)).apply { if (i > 0) marginStart = dp(6) })
        }
    }

    // ── The card in view ──

    private fun showDetails() {
        val ui = ui ?: return
        val balance = focused() ?: return
        val account = balance.account
        val ctx = requireContext()

        binding.balanceLabel.text = getString(R.string.cards_balance_in, account.name)
        binding.balanceValue.text = CardsText.number(balance.balancePaisa, ui.hidden)
        binding.lastCheck.text = CardsText.lastCheck(ctx, account, ui.today)

        // This month: spending and income only, the same rule as Home, Money and Insights.
        // Transfers, lending, repayments and balance adjustments move money but aren't spending or earning.
        val month = YearMonth.from(ui.today)
        var out = 0L
        var `in` = 0L
        val mine = ui.entries.filter { it.accountId == account.id || it.toAccountId == account.id }
        mine.filter { YearMonth.from(it.date) == month && (it.type == EntryType.EXPENSE || it.type == EntryType.INCOME) }.forEach {
            val effect = MoneyMath.effectOn(account.id, it)
            if (effect < 0) out -= effect else `in` += effect
        }
        binding.outValue.text = CardsText.number(out, ui.hidden)
        binding.inValue.text = CardsText.number(`in`, ui.hidden)

        binding.recentTitle.text = getString(R.string.cards_recent_in, recentName(account.name))
        val shown = if (viewModel.showAll) mine else mine.take(RECENT_COUNT)
        // Always shown, as in Figma; it only expands when there is more to show
        binding.seeAll.isVisible = true
        recentTotal = mine.size
        binding.seeAll.setText(if (viewModel.showAll && mine.size > RECENT_COUNT) R.string.cards_show_less else R.string.cards_see_all)
        binding.recentRows.removeAllViews()
        shown.forEach { entry ->
            binding.recentRows.addView(
                EntryRows.create(layoutInflater, binding.recentRows, entry, ui.names, ui.hidden) { Routes.entryDetail(this, it.id) },
            )
        }
        binding.recentRows.isVisible = shown.isNotEmpty()
        binding.recentEmpty.isVisible = shown.isEmpty()
    }

    private fun openEdit(accountId: Long) {
        val options = NavOptions.Builder()
            .setEnterAnim(R.anim.slide_in_right).setExitAnim(R.anim.fade_out)
            .setPopEnterAnim(R.anim.fade_in).setPopExitAnim(R.anim.slide_out_right)
            .build()
        val nav = findNavController()
        if (nav.currentDestination?.id != R.id.cardsFragment) return
        nav.navigate(R.id.editAccountFragment, bundleOf(EditAccountFragment.ARG_ACCOUNT_ID to accountId), options)
    }

    private fun copyNumber(label: String) {
        if (label.isBlank()) {
            Snackbar.make(binding.root, R.string.cards_no_number, Snackbar.LENGTH_SHORT).show()
            return
        }
        val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.cards_number_copied), label))
        // Android 13+ shows its own "Copied" confirmation
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Snackbar.make(binding.root, R.string.cards_number_copied, Snackbar.LENGTH_SHORT).show()
        }
    }

    /** "Meezan Bank" → "Meezan", "Meezan Salary" stays (Figma 162:1732, 284:19230). */
    private fun recentName(name: String): String = name.trim().removeSuffix(" Bank").ifBlank { name }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    private inner class CardAdapter : RecyclerView.Adapter<CardAdapter.Holder>() {
        var items: List<AccountBalance> = emptyList()
            private set
        private var today: LocalDate = LocalDate.now()
        private var hidden = false

        inner class Holder(val frame: FrameLayout) : RecyclerView.ViewHolder(frame)

        fun submit(list: List<AccountBalance>, today: LocalDate, hidden: Boolean) {
            if (list == items && today == this.today && hidden == this.hidden) return
            items = list
            this.today = today
            this.hidden = hidden
            @Suppress("NotifyDataSetChanged")
            notifyDataSetChanged()
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(LayoutInflater.from(parent.context).inflate(R.layout.cards_page_item, parent, false) as FrameLayout)

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val balance = items[position]
            holder.frame.removeAllViews()
            val card = AccountCards.bind(LayoutInflater.from(holder.frame.context), holder.frame, balance, today, hidden)
            holder.frame.addView(card)
            card.findViewById<View>(R.id.cardCopy).setOnClickListener { copyNumber(balance.account.numberLabel) }
            card.setOnClickListener { binding.pager.setCurrentItem(holder.bindingAdapterPosition, true) }
        }
    }

    companion object {
        const val ARG_ACCOUNT_ID = "accountId"
        private const val CARD_WIDTH = 350
        private const val RECENT_COUNT = 3
    }
}
