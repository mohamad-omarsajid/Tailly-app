package com.umar.tailly.ui.cards

import android.graphics.Paint
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.os.bundleOf
import androidx.core.view.doOnPreDraw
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
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.CompositePageTransformer
import androidx.viewpager2.widget.MarginPageTransformer
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.snackbar.Snackbar
import com.umar.tailly.R
import com.umar.tailly.ui.common.staggerIn
import com.umar.tailly.app
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.money.AccountBalance
import com.umar.tailly.data.money.MoneyMath
import com.umar.tailly.databinding.CardsFragmentBinding
import com.umar.tailly.ui.common.AccountCards
import com.umar.tailly.ui.common.AccountDetail
import com.umar.tailly.ui.common.dp
import com.umar.tailly.ui.common.EntryRows
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.Routes
import com.umar.tailly.ui.common.driveStatusScrim
import com.umar.tailly.ui.common.setTextFaded
import com.umar.tailly.ui.common.fitLabel
import com.umar.tailly.ui.common.countUpTo
import com.umar.tailly.ui.common.pressFeedback
import com.umar.tailly.ui.common.Motion
import com.umar.tailly.ui.common.pop
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Cards (Figma 162:1732): swipe between account cards; the card in view drives the summary,
 * the actions and its recent entries. Argument accountId picks the first card in view (-1 = first).
 */
class CardsFragment : Fragment(R.layout.cards_fragment) {

    private val viewModel: CardsViewModel by viewModels {
        viewModelFactory { initializer { CardsViewModel(requireContext().app) } }
    }

    /** The sections already rose in (only the first time this screen opens). */
    private var entered = false
    /** This view's first data has been drawn (the page animation was released). */
    private var firstDrawn = false

    private var _binding: CardsFragmentBinding? = null
    private val binding get() = _binding!!

    private val adapter = CardAdapter()
    private var ui: CardsUi? = null
    private var recentTotal = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (viewModel.focusedId == -1L) {
            viewModel.focusedId = arguments?.getLong(ARG_ACCOUNT_ID, -1L) ?: -1L
            viewModel.frontId = viewModel.focusedId // the opened card leads, as it does in Home's stack
        }
    }

    /** Opened from a card on Home (it already slid out there): this screen just fades in, no entrance of its own. */
    private val fromHomeCard get() = arguments?.getBoolean(ARG_FROM_HOME_CARD) == true

    /** The page built ahead of time while Home was idle (ViewPrewarm), or built now if none is ready. */
    override fun onCreateView(inflater: android.view.LayoutInflater, container: android.view.ViewGroup?, savedInstanceState: Bundle?): View? =
        com.umar.tailly.ui.common.ViewPrewarm.take(activity, R.layout.cards_fragment)
            ?: super.onCreateView(inflater, container, savedInstanceState)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = CardsFragmentBinding.bind(view)
        // The screen shows only once its data is drawn and (opened from a Home card) that card has landed in
        // its spot: it builds during the flight, then appears at once. 1s at most, so it can never hang
        postponeEnterTransition(1000, java.util.concurrent.TimeUnit.MILLISECONDS)
        firstDrawn = false
        requireActivity().lifecycle.addObserver(hideOnLeave)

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
        // The app-wide eye, right here: no need to go back to Home to show or hide amounts
        com.umar.tailly.ui.common.EyeButton.attach(this, binding.topBar.topEye)
        binding.topBar.topAction.contentDescription = getString(R.string.cards_add_account)
        binding.topBar.topAction.setOnClickListener { Routes.addAccount(this) }

        setUpPager()

        binding.checkNow.setOnClickListener { Routes.balanceCheck(this, focused()?.account?.id ?: -1L) }
        binding.addEntry.setOnClickListener { focused()?.let { Routes.addEntry(this, accountId = it.account.id) } }
        binding.transfer.setOnClickListener {
            focused()?.let { Routes.addEntry(this, type = EntryType.TRANSFER, accountId = it.account.id) }
        }
        binding.edit.setOnClickListener { focused()?.let { openEdit(it.account.id) } }
        // With large system text the labels shrink to fit their buttons instead of being cut ("Add entry" → "Add")
        val actionLabels = listOf(binding.addEntryLabel, binding.transferLabel, binding.editLabel)
        actionLabels.forEach { it.fitLabel() }
        // ...and all three use the size of the one that had to shrink most, so they match ("Add entry" was smaller)
        binding.addEntry.doOnLayout { it.post {
            if (_binding == null) return@post
            val size = actionLabels.minOf { l -> l.textSize }
            actionLabels.forEach { l -> if (l.textSize != size) l.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size) }
        } }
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

    /**
     * Leaving the APP (Home, app switcher, screen off) hides every card again, so nothing revealed is left
     * showing when it is reopened. Watches the activity, not this screen: opening Edit account and coming
     * back keeps what you revealed. Rotation keeps it too.
     */
    private val hideOnLeave = object : androidx.lifecycle.DefaultLifecycleObserver {
        override fun onStop(owner: androidx.lifecycle.LifecycleOwner) {
            if (requireActivity().isChangingConfigurations || viewModel.revealed.isEmpty()) return
            viewModel.revealed.clear()
            if (_binding == null) return
            @Suppress("NotifyDataSetChanged")
            adapter.notifyDataSetChanged()
            showDetails()
            ui?.let { showSubtitle(it) }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        requireActivity().lifecycle.removeObserver(hideOnLeave)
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
        recycler.setPadding(dp(16), 0, (screen - dp(16) - AccountCards.cardWidth(requireContext())).coerceAtLeast(dp(16)), 0)
        // Where the card in view sits on screen: a card opened from Home lands exactly here (no jump)
        pager.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val loc = IntArray(2).also { v.getLocationOnScreen(it) }
            AccountCards.rememberCardsSpot(loc[0] + recycler.paddingLeft, loc[1] + dp(4)) // 4 = the page's top padding
        }
        pager.doOnLayout {
            val end = (pager.width - dp(16) - AccountCards.cardWidth(requireContext())).coerceAtLeast(dp(16))
            if (recycler.paddingEnd != end) recycler.setPadding(dp(16), 0, end, 0)
        }
        // With gesture navigation, a swipe starting at the RIGHT edge (where the next card peeks in) was taken
        // as Back and left the screen: over the carousel's right half, swipes belong to the cards. The left
        // edge keeps Android's Back swipe, so swiping in from the left goes Home as everywhere else.
        pager.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            ViewCompat.setSystemGestureExclusionRects(v, listOf(android.graphics.Rect(v.width / 2, 0, v.width, v.height)))
        }
        // Drag the card DOWN (page at its top) to put it back and return Home: the reverse of pulling it out
        // of Home's stack. It follows the finger, shrinking a little while the rest fades; let go past 96dp
        // (or flick) and Home comes back, otherwise it springs into place.
        binding.cardsHost.canPullDown = { binding.scroll.scrollY == 0 }
        binding.cardsHost.pullDown = object : com.umar.tailly.ui.common.NestedScrollableHost.PullDown {
            override fun onPull(dy: Float) {
                val b = _binding ?: return
                val p = (dy / dp(240)).coerceIn(0f, 1f)
                b.pager.translationY = dy * 0.85f
                b.pager.scaleX = 1f - 0.14f * p
                b.pager.scaleY = 1f - 0.14f * p
                b.details.alpha = 1f - p
            }

            override fun onRelease(dy: Float, velocityY: Float, cancelled: Boolean) {
                val b = _binding ?: return
                val goHome = !cancelled && (dy > dp(96) || (velocityY > dp(900) && dy > dp(24)))
                if (goHome) {
                    b.root.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                    findNavController().navigateUp()
                    return
                }
                b.pager.animate().translationY(0f).scaleX(1f).scaleY(1f).setDuration(280)
                    .setInterpolator(android.view.animation.OvershootInterpolator(1.1f)).start()
                b.details.animate().alpha(1f).setDuration(200).start()
            }
        }
        // On the FIRST card, swiping right (there is no card before it) puts it back: it slides right, towards
        // where Home's stack sits, tilting a little like a card being tucked away, and Home returns. The
        // reverse of pulling it out of the stack. Short drags spring back.
        binding.cardsHost.canPullRight = { binding.pager.currentItem == 0 && binding.scroll.scrollY == 0 }
        binding.cardsHost.pullRight = object : com.umar.tailly.ui.common.NestedScrollableHost.PullDown {
            override fun onPull(dy: Float) {
                val b = _binding ?: return
                val p = (dy / dp(260)).coerceIn(0f, 1f)
                b.pager.translationX = dy
                b.pager.rotation = 6f * p
                b.pager.scaleX = 1f - 0.08f * p
                b.pager.scaleY = 1f - 0.08f * p
                b.details.alpha = 1f - p
            }

            override fun onRelease(dy: Float, velocityY: Float, cancelled: Boolean) {
                val b = _binding ?: return
                val goHome = !cancelled && (dy > dp(96) || (velocityY > dp(900) && dy > dp(24)))
                if (goHome) {
                    b.root.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                    // Finish the slide off the right edge (quick, GPU layer), then back to Home
                    b.pager.animate().translationX(b.root.width.toFloat()).rotation(10f).setDuration(160)
                        .setInterpolator(Motion.exit).withLayer()
                        .withEndAction { if (_binding != null) findNavController().navigateUp() }.start()
                    b.details.animate().alpha(0f).setDuration(120).start()
                    return
                }
                b.pager.animate().translationX(0f).rotation(0f).scaleX(1f).scaleY(1f).setDuration(280)
                    .setInterpolator(android.view.animation.OvershootInterpolator(1.1f)).start()
                b.details.animate().alpha(1f).setDuration(200).start()
            }
        }
        // The card beside the one in view is ready (it peeks in); further ones are made when swiped to.
        // 2 built up to 5 cards before Cards could appear, which stalled the card slide into it.
        pager.offscreenPageLimit = 1
        pager.adapter = adapter
        // 12 between cards; a card off to the side sits at 94% and grows to full size as it reaches the
        // centre, following the finger (scale only: drawn on the GPU, no re-layout)
        pager.setPageTransformer(CompositePageTransformer().apply {
            addTransformer(MarginPageTransformer(dp(12)))
            addTransformer { page, position ->
                val scale = 1f - SIDE_SHRINK * abs(position).coerceAtMost(1f)
                page.scaleX = scale
                page.scaleY = scale
            }
        })
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            // The dots follow the finger: the active pill stretches across to the next dot while swiping
            override fun onPageScrolled(position: Int, offset: Float, offsetPixels: Int) {
                if (_binding != null) updateDots(position, offset)
            }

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

    /** "3 accounts · PKR 2,238,150": hidden whenever the cards are (the cards' eye, or Home's), never shown alone. */
    private fun showSubtitle(ui: CardsUi) {
        val balances = ui.balances
        binding.topBar.topSubtitle.text = resources.getQuantityString(
            R.plurals.cards_subtitle, balances.size, balances.size,
            MoneyFormat.withCode(CardsText.number(ui.total, ui.hidden || viewModel.revealed.isEmpty())),
        )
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
        showSubtitle(ui)

        adapter.submit(balances, ui.today, ui.hidden)
        // The app-wide eye (Home, Settings, here): every card follows it
        syncReveal(ui.hidden)
        val index = balances.indexOfFirst { it.account.id == viewModel.focusedId }.takeIf { it >= 0 } ?: 0
        viewModel.focusedId = balances[index].account.id
        if (binding.pager.currentItem != index) binding.pager.setCurrentItem(index, false)

        drawDots()
        showDetails()
        // First data on this screen: its sections rise in one after another (once). Opened from a card on
        // Home, the screen fades in quickly instead (less work at that moment), so no second entrance.
        if (!entered) { entered = true; if (!fromHomeCard) binding.details.staggerIn() }
        if (!firstDrawn) {
            firstDrawn = true

            binding.root.doOnPreDraw { AccountCards.whenLanded { if (isAdded) startPostponedEnterTransition() } }
        }
    }

    private fun focused(): AccountBalance? = ui?.balances?.firstOrNull { it.account.id == viewModel.focusedId }

    /** PageDots: hidden for a single account. The dots are made once per count, then only resized. */
    private fun drawDots() {
        val count = adapter.itemCount
        val dots = binding.dots
        dots.isVisible = count > 1
        if (count <= 1) { dots.removeAllViews(); return }
        if (dots.childCount != count) {
            dots.removeAllViews()
            repeat(count) { i ->
                dots.addView(View(requireContext()), LinearLayout.LayoutParams(dp(6), dp(6)).apply { if (i > 0) marginStart = dp(6) })
            }
        }
        updateDots(binding.pager.currentItem, 0f)
    }

    /**
     * Active dot 18 wide, others 6. Between pages ([offset] 0..1 towards [position] + 1) the active width
     * moves smoothly from one dot to the next, and the colour switches half way.
     */
    private fun updateDots(position: Int, offset: Float) {
        val dots = binding.dots
        val wide = dp(18)
        val narrow = dp(6)
        val activeIndex = if (offset < 0.5f) position else position + 1
        for (i in 0 until dots.childCount) {
            val dot = dots.getChildAt(i)
            val width = when (i) {
                position -> (wide - (wide - narrow) * offset).roundToInt()
                position + 1 -> (narrow + (wide - narrow) * offset).roundToInt()
                else -> narrow
            }
            if (dot.layoutParams.width != width) dot.layoutParams = dot.layoutParams.apply { this.width = width }
            val active = i == activeIndex
            if (dot.isActivated != active || dot.background == null) {
                dot.isActivated = active
                dot.setBackgroundResource(if (active) R.drawable.cards_dot_active else R.drawable.cards_dot)
            }
        }
    }

    // ── The card in view ──

    private fun showDetails() {
        val ui = ui ?: return
        val balance = focused() ?: return
        val account = balance.account
        val ctx = requireContext()

        binding.balanceLabel.text = getString(R.string.cards_balance_in, account.name)
        // The money of the card in view follows its eye, like the card itself: closed until tapped
        val moneyHidden = account.id !in viewModel.revealed
        // Opening the eye counts the balance up from 0; anything else (swiping cards, closing) cross-fades
        if (!moneyHidden && binding.balanceValue.text.toString() == MoneyFormat.HIDDEN) {
            binding.balanceValue.alpha = 1f
            binding.balanceValue.countUpTo(balance.balancePaisa) { CardsText.number(it, false) }
        } else binding.balanceValue.setTextFaded(CardsText.number(balance.balancePaisa, moneyHidden))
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
        binding.outValue.setTextFaded(CardsText.number(out, moneyHidden))
        binding.inValue.setTextFaded(CardsText.number(`in`, moneyHidden))

        binding.recentTitle.text = getString(R.string.cards_recent_in, recentName(account.name))
        val shown = if (viewModel.showAll) mine else mine.take(RECENT_COUNT)
        // Always shown, as in Figma; it only expands when there is more to show
        binding.seeAll.isVisible = true
        recentTotal = mine.size
        binding.seeAll.setText(if (viewModel.showAll && mine.size > RECENT_COUNT) R.string.cards_show_less else R.string.cards_see_all)
        binding.recentRows.removeAllViews()
        shown.forEach { entry ->
            binding.recentRows.addView(
                EntryRows.create(layoutInflater, binding.recentRows, entry, ui.names, moneyHidden) { Routes.entryDetail(this, it.id) },
            )
        }
        binding.recentRows.isVisible = shown.isNotEmpty()
        binding.recentEmpty.isVisible = shown.isEmpty()
    }

    private fun openEdit(accountId: Long) {
        val nav = findNavController()
        if (nav.currentDestination?.id != R.id.cardsFragment) return
        nav.navigate(R.id.editAccountFragment, bundleOf(EditAccountFragment.ARG_ACCOUNT_ID to accountId), Routes.slide)
    }

    /** Copies the card's saved value (not what is on screen, which may be masked) and says how it went. */
    private fun copyDetail(detail: AccountDetail) {
        val ok = AccountCards.copy(requireContext(), detail)
        val message = if (ok) getString(R.string.cards_field_copied, getString(AccountCards.fieldName(detail.field)))
        else getString(R.string.cards_copy_failed)
        Snackbar.make(binding.root, message, Snackbar.LENGTH_SHORT).show()
    }

    /**
     * Any card's eye is THE app's eye: it shows or hides every amount and account detail everywhere (Home,
     * Cards, Money, widgets), same as Home's eye and Settings › Hide amounts. Leaving the app hides again.
     */
    @Suppress("UNUSED_PARAMETER")
    private fun toggleReveal(accountId: Long, holder: CardAdapter.Holder) {
        val show = viewModel.revealed.isEmpty()
        // Shown at once here, then saved for the whole app (Home etc. follow; show() below then has nothing to do)
        applyReveal(show)
        val store = requireContext().app.profileStore
        androidx.lifecycle.ProcessLifecycleOwner.get().lifecycleScope.launch { store.setAmountsHidden(!show) }
    }

    /** The app-wide eye changed (here, on Home, in Settings): reveal or hide every card to match. */
    private fun syncReveal(hidden: Boolean) {
        val shown = viewModel.revealed.isNotEmpty()
        if (shown == !hidden) return
        applyReveal(!hidden)
    }

    private fun applyReveal(show: Boolean) {
        viewModel.revealed.clear()
        if (show) adapter.items.forEach { viewModel.revealed.add(it.account.id) }
        ui?.let { showSubtitle(it) }
        // Redraw the cards on screen in place. notifyItemChanged made ViewPager2 re-layout its pages and
        // sometimes jump to another card; the pages themselves don't change here, only what they show.
        val recycler = binding.pager.getChildAt(0) as RecyclerView
        // Cards built but off screen are kept ready and reused without being redrawn: mark those changed,
        // so they show the new state when swiped to (only the ones not on screen, so nothing jumps)
        val onScreen = (0 until recycler.childCount).mapNotNull {
            recycler.getChildViewHolder(recycler.getChildAt(it))?.bindingAdapterPosition
        }.toSet()
        for (pos in 0 until adapter.itemCount) if (pos !in onScreen) adapter.notifyItemChanged(pos)
        for (i in 0 until recycler.childCount) {
            val h = recycler.getChildViewHolder(recycler.getChildAt(i)) as? CardAdapter.Holder ?: continue
            val pos = h.bindingAdapterPosition
            if (pos == RecyclerView.NO_POSITION) continue
            adapter.fill(h, pos)
            // The new values fade in where the dots were; the eye blinks
            h.frame.getChildAt(0)?.let { card ->
                listOf(R.id.cardBalance, R.id.cardDetails).forEach { id ->
                    card.findViewById<View>(id)?.apply {
                        alpha = 0.15f
                        animate().alpha(1f).setDuration(Motion.duration(this, R.integer.motion_short)).setInterpolator(Motion.enter).start()
                    }
                }
                card.findViewById<View>(R.id.cardEye)?.pop()
            }
        }
        showDetails()
    }

    /** "Meezan Bank" → "Meezan", "Meezan Salary" stays (Figma 162:1732, 284:19230). */
    private fun recentName(name: String): String = name.trim().removeSuffix(" Bank").ifBlank { name }


    private inner class CardAdapter : RecyclerView.Adapter<CardAdapter.Holder>() {
        var items: List<AccountBalance> = emptyList()
            private set
        private var today: LocalDate = LocalDate.now()
        private var hidden = false

        inner class Holder(val frame: FrameLayout) : RecyclerView.ViewHolder(frame)

        fun submit(list: List<AccountBalance>, today: LocalDate, hidden: Boolean) {
            // Only the eye changed: the cards are redrawn in place (applyReveal), not rebuilt (that made the
            // carousel jump to another card)
            if (list == items && today == this.today) { this.hidden = hidden; return }
            items = list
            this.today = today
            this.hidden = hidden
            @Suppress("NotifyDataSetChanged")
            notifyDataSetChanged()
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(LayoutInflater.from(parent.context).inflate(R.layout.cards_page_item, parent, false) as FrameLayout)

        override fun onBindViewHolder(holder: Holder, position: Int) = fill(holder, position)

        fun fill(holder: Holder, position: Int) {
            val balance = items[position]
            holder.frame.removeAllViews()
            val id = balance.account.id
            val actions = AccountCards.Actions(
                onEye = { toggleReveal(id, holder) },
                onCopy = { copyDetail(it) },
            )
            val card = AccountCards.bind(
                LayoutInflater.from(holder.frame.context), holder.frame, balance, today,
                revealed = id in viewModel.revealed, actions = actions,
            )
            holder.frame.addView(card)
            card.pressFeedback() // the card dips slightly when pressed
            // Tapping a card that peeks in from the side brings it into view
            card.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && pos != binding.pager.currentItem) binding.pager.setCurrentItem(pos, true)
            }
        }
    }

    companion object {
        const val ARG_ACCOUNT_ID = "accountId"
        const val ARG_FROM_HOME_CARD = "fromHomeCard"
        /** How much smaller a card is when it sits beside the one in view. */
        private const val SIDE_SHRINK = 0.06f
        private const val RECENT_COUNT = 3
    }
}
