package com.umar.tailly.ui.common

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.os.Build
import android.os.PersistableBundle
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.umar.tailly.R
import com.umar.tailly.data.local.AccountColour
import com.umar.tailly.data.money.AccountBalance
import com.umar.tailly.databinding.ViewAccountCardBinding
import com.umar.tailly.databinding.ViewAccountCardDetailBinding
import java.time.LocalDate

/** Builds AccountCard views (Figma 33:188) for Home's card stack and the Cards screen. */
object AccountCards {

    /** Cards in the Home stack sit 16dp below each other. */
    private const val STACK_STEP_DP = 16

    /**
     * The one card order used by Home's stack (front to back) and the Cards carousel (left to right), so
     * both show the cards the same way: [frontId] first (the card opened or in front), then the biggest
     * balance first, equal balances by the order they were added (stable: they never swap places).
     */
    fun order(accounts: List<AccountBalance>, frontId: Long?): List<AccountBalance> {
        val sorted = accounts.sortedWith(compareByDescending<AccountBalance> { it.balancePaisa }.thenBy { it.account.id })
        val front = sorted.firstOrNull { it.account.id == frontId } ?: return sorted
        return listOf(front) + (sorted - front)
    }

    /**
     * Home's card stack. Tapping a card opens it; dragging a card sideways moves it with the finger, and
     * letting go after a real drag opens it too (a short drag springs back). Either way [onOpen] gets the
     * card's view, which glides into its spot on Cards ([bringOut]) as Cards opens.
     * [frontId]: the card last opened stays in front of the stack while the app is open.
     */
    fun fillStack(
        stack: FrameLayout,
        accounts: List<AccountBalance>,
        today: LocalDate,
        frontId: Long? = null,
        onOpen: ((AccountBalance, android.view.View) -> Unit)? = null,
    ) {
        stack.removeAllViews()
        stack.setTag(R.id.motion_target, false)
        val step = stack.dp(STACK_STEP_DP)
        // Front card first in [order]; added back to front, so the front card is the last child (drawn on top)
        val shown = order(accounts, frontId).take(4).reversed()
        shown.forEachIndexed { index, balance ->
            val card = bind(LayoutInflater.from(stack.context), stack, balance, today)
            // No shadow in the stack: four overlapping shadows were redrawn on every scroll frame (and are
            // invisible on the dark page). A dragged card still lifts with a shadow (translationZ).
            (card as? com.google.android.material.card.MaterialCardView)?.cardElevation = 0f
            card.setTag(R.id.stack_account, balance)
            val params = FrameLayout.LayoutParams(card.layoutParams).apply { topMargin = index * step }
            stack.addView(card, params)
            if (onOpen != null) {
                card.setOnClickListener { onOpen(balance, card) }
                card.pressFeedback()
                card.setOnTouchListener(DragToOpen(stack) { onOpen(balance, card) })
            }
        }
        if (onOpen != null) keepSwipesFromBackGesture(stack)
    }

    /**
     * Sideways drag on a card: the card comes to the front and follows the finger (with a small tilt that
     * leans with the drag). Let go after more than 40dp, or with a quick flick, and it opens ([open]: the
     * card glides on from where the finger left it); a shorter drag springs it back into the stack.
     * An up/down drag is left to the page so Home still scrolls, and a plain tap still works.
     */
    private class DragToOpen(
        private val stack: FrameLayout,
        private val open: () -> Unit,
    ) : android.view.View.OnTouchListener {
        private val slop = android.view.ViewConfiguration.get(stack.context).scaledTouchSlop
        private val openDistance = stack.dpF(40f)
        private var startX = 0f
        private var startY = 0f
        private var decided = false
        private var dragging = false
        private var tracker: android.view.VelocityTracker? = null

        override fun onTouch(v: android.view.View, e: android.view.MotionEvent): Boolean {
            if (stack.getTag(R.id.motion_target) == true) return true // a card is already on its way
            val wasDragging = dragging
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    startX = e.rawX; startY = e.rawY
                    decided = false; dragging = false
                    tracker?.recycle(); tracker = android.view.VelocityTracker.obtain()
                    // Hold the page still until we know which way the finger is going
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - startX
                    val dy = e.rawY - startY
                    if (!decided && (kotlin.math.abs(dx) > slop || kotlin.math.abs(dy) > slop)) {
                        decided = true
                        if (kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
                            dragging = true
                            // Not a tap any more: clear the press (and its scale) and cancel the click
                            val cancel = android.view.MotionEvent.obtain(e).apply { action = android.view.MotionEvent.ACTION_CANCEL }
                            v.onTouchEvent(cancel)
                            cancel.recycle()
                            v.scaleX = 1f; v.scaleY = 1f
                            // Drawn above the others while dragged. Not reordered now: moving a view mid-touch makes
                            // Android cancel the touch (dragging a card behind the front one just sprang back)
                            v.translationZ = stack.dpF(8f)
                            v.setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                        } else {
                            v.parent?.requestDisallowInterceptTouchEvent(false) // vertical: the page scrolls
                        }
                    }
                    if (dragging) {
                        // Follows the finger; past the right edge it resists (only a quarter of the movement)
                        v.translationX = if (dx > 0) dx * 0.25f else dx
                        v.rotation = (dx / stack.width.coerceAtLeast(1)) * 8f // leans with the drag, a few degrees
                    }
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    if (dragging) {
                        tracker?.addMovement(e); tracker?.computeCurrentVelocity(1000)
                        val velocity = tracker?.xVelocity ?: 0f
                        val dx = e.rawX - startX
                        val opens = e.actionMasked == android.view.MotionEvent.ACTION_UP &&
                            (kotlin.math.abs(dx) > openDistance || kotlin.math.abs(velocity) > stack.dpF(600f))
                        dragging = false // before open(): reordering the stack cancels this touch, ignore that
                        if (opens) open() else springBack(v)
                    }
                }
            }
            if (dragging) tracker?.addMovement(e)
            return dragging || wasDragging // a drag keeps the rest of the gesture (its release too); else a tap
        }

        private fun springBack(v: android.view.View) {
            v.animate().translationX(0f).translationY(0f).rotation(0f).translationZ(0f)
                .setDuration(Motion.duration(v, R.integer.motion_medium))
                .setInterpolator(android.view.animation.OvershootInterpolator(1.2f))
                .withEndAction { v.setLayerType(android.view.View.LAYER_TYPE_NONE, null) }
                .start()
        }
    }

    /**
     * The stack sits at the right edge, where gesture navigation's Back swipe starts. Over the stack only
     * (Android allows up to 200dp per edge), a sideways swipe belongs to the cards.
     */
    private fun keepSwipesFromBackGesture(stack: FrameLayout) {
        if (stack.getTag(R.id.segments_watched) == true) return
        stack.setTag(R.id.segments_watched, true)
        stack.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val h = minOf(v.height, v.dp(200))
            androidx.core.view.ViewCompat.setSystemGestureExclusionRects(v, listOf(android.graphics.Rect(0, 0, v.width, h)))
        }
    }

    /**
     * Makes [card] the front card (drawn on top) without moving it on screen: it keeps an offset for where
     * it was, and the cards that were in front of it step back into their new places.
     */
    private fun toFront(stack: FrameLayout, card: android.view.View) {
        if (stack.indexOfChild(card) == stack.childCount - 1) return
        val step = stack.dp(STACK_STEP_DP)
        val oldTops = (0 until stack.childCount).associate { stack.getChildAt(it) to (stack.getChildAt(it).layoutParams as FrameLayout.LayoutParams).topMargin }
        stack.removeView(card)
        stack.addView(card) // last child = drawn on top = front
        for (i in 0 until stack.childCount) {
            val child = stack.getChildAt(i)
            child.layoutParams = (child.layoutParams as FrameLayout.LayoutParams).apply { topMargin = i * step }
            child.translationY += ((oldTops[child] ?: (i * step)) - i * step).toFloat()
            if (child !== card && child.translationY != 0f) {
                child.animate().translationY(0f).setDuration(Motion.duration(child, R.integer.motion_medium))
                    .setInterpolator(Motion.move).withLayer().start()
            }
        }
    }

    /**
     * Where the card in view sits on the Cards screen (left, top on screen, in px), so a card from Home
     * can land exactly there. Measured by Cards each time it is laid out; until then, estimated.
     */
    private var cardsSpot: Pair<Int, Int>? = null

    fun rememberCardsSpot(left: Int, top: Int) { cardsSpot = left to top }

    /**
     * Brings a card out of the stack and lands it exactly where Cards shows it, so Cards can fade in
     * around it with no jump: from wherever it is (in the stack, or where the finger let go) it glides to
     * that spot at full size, its tilt easing to straight on the way. Translation and rotation only, on the
     * GPU (smooth on low-end phones). [open] runs as the flight starts, so Cards builds during it and shows
     * the moment the card lands ([whenLanded]). Lite mode: [open] at once.
     */
    /** False while a card is flying from Home to its spot on Cards. Cards waits for it before showing. */
    var landed = true
        private set
    private val onLanded = mutableListOf<() -> Unit>()

    /** Runs [action] once the card in flight has landed (straight away if none is flying). */
    fun whenLanded(action: () -> Unit) { if (landed) action() else onLanded += action }

    private fun markLanded() {
        landed = true
        onLanded.toList().also { onLanded.clear() }.forEach { it() }
    }

    fun bringOut(stack: FrameLayout, card: android.view.View, open: () -> Unit) {
        if (stack.getTag(R.id.motion_target) == true) return // one at a time
        toFront(stack, card)
        card.translationZ = 0f // now really in front (it was only lifted while dragged)
        if (!Motion.extras) { open(); return }
        stack.setTag(R.id.motion_target, true)
        card.animate().cancel()
        // Settle the tap's press bounce now: it overshot past full size while the card flew ("got bigger")
        card.stateListAnimator?.jumpToCurrentState()
        card.scaleX = 1f; card.scaleY = 1f

        // Target: the card's spot on Cards. The card's own place on screen without its current offsets.
        val stackLoc = IntArray(2).also { stack.getLocationOnScreen(it) }
        val baseLeft = stackLoc[0] + card.left
        val baseTop = stackLoc[1] + card.top
        val statusBar = androidx.core.view.ViewCompat.getRootWindowInsets(stack)
            ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars())?.top ?: 0
        // Before Cards has been seen once: its layout puts the card 87dp below the status bar, 16dp in
        val (spotLeft, spotTop) = cardsSpot ?: (stack.dp(16) to statusBar + stack.dp(87))
        val toX = (spotLeft - baseLeft).toFloat()
        val toY = (spotTop - baseTop).toFloat()
        val fromX = card.translationX
        val fromY = card.translationY
        val fromRotation = card.rotation
        // Longer trips take a little longer, like a real object: 240ms to 340ms
        val travel = kotlin.math.hypot((toX - fromX).toDouble(), (toY - fromY).toDouble()) / card.resources.displayMetrics.density
        val duration = (200 + travel * 0.35).toLong().coerceIn(240L, 340L)

        // The flight runs on its own: building Cards during it froze the card for ~3 frames. Cards opens the
        // moment the card lands (its page was built ahead of time, ViewPrewarm) and appears around the card,
        // which rests in its spot meanwhile.
        landed = false
        card.setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
        android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = duration
            interpolator = Motion.move
            addUpdateListener {
                val f = it.animatedValue as Float
                val t = it.animatedFraction
                card.translationX = fromX + (toX - fromX) * f
                card.translationY = fromY + (toY - fromY) * f
                // From its drag tilt (or none) through a slight lean, to straight as it lands
                card.rotation = fromRotation * (1f - f) - 3f * kotlin.math.sin(Math.PI * t).toFloat()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    card.rotation = 0f
                    markLanded() // landed where Cards shows it
                    open() // Cards appears around the resting card as soon as it is drawn
                    card.setLayerType(android.view.View.LAYER_TYPE_NONE, null)
                    // Home rebuilds the stack when it comes back; reset in case this view is kept
                    card.postDelayed({
                        for (i in 0 until stack.childCount) stack.getChildAt(i).apply { translationX = 0f; translationY = 0f; rotation = 0f }
                        stack.setTag(R.id.motion_target, false)
                    }, 1200) // after Cards covers Home (it shows within 1s at most), so the card never jumps back in view
                }
            })
            start()
        }
    }

    /** What a card's eye and copy buttons do. Without it (Home's stack) the card has no buttons and stays masked. */
    class Actions(val onEye: () -> Unit, val onCopy: (AccountDetail) -> Unit)

    /**
     * [revealed]: this card's details show in full (its eye was tapped). Off by default and never saved,
     * so every card opens masked ("•••• 5678").
     */
    fun bind(
        inflater: LayoutInflater,
        parent: FrameLayout,
        balance: AccountBalance,
        today: LocalDate,
        revealed: Boolean = false,
        actions: Actions? = null,
    ): android.view.View {
        val b = ViewAccountCardBinding.inflate(inflater, parent, false)
        // 350 wide (Figma), narrower on small phones so it never runs off the screen
        b.root.layoutParams = b.root.layoutParams.apply { width = cardWidth(parent.context) }
        val ctx = parent.context
        val account = balance.account
        b.cardArt.setImageBitmap(artBitmap(ctx, account.colour))
        b.cardName.text = account.name
        // The eye hides the money as well as the details. Closed by default; Home's stack (no actions) stays closed.
        val show = revealed && actions != null
        // Below zero reads "−PKR 650" (Figma "Accounts, extreme content")
        val balanceText = MoneyFormat.signedMoney(balance.balancePaisa)
        // revealed without actions (Balance check) shows the money but keeps details masked and has no buttons
        b.cardBalance.text = if (revealed) balanceText else MoneyFormat.money(0, hidden = true)
        b.cardChecked.text = account.lastCheckedOn?.let {
            ctx.getString(R.string.checked_on, DateText.daysAgo(ctx, it, today))
        }.orEmpty()

        // Light colours (teal) use dark ink so text stays readable
        val ink = ContextCompat.getColor(ctx, if (account.colour == AccountColour.TEAL) R.color.text_inverse else R.color.text_on_color)
        val inkTint = ColorStateList.valueOf(ink)
        listOf(b.cardName, b.cardBalance, b.cardNumber, b.cardChecked).forEach { it.setTextColor(ink) }

        val details = AccountDetail.of(account)
        details.forEach { d ->
            val row = ViewAccountCardDetailBinding.inflate(inflater, b.cardDetails, false)
            val label = ctx.getString(shortLabel(d.field))
            row.detailText.text = "$label ${if (show) d.value else d.masked}"
            row.detailText.setTextColor(ink)
            row.detailCopy.imageTintList = inkTint
            row.detailCopy.isVisible = actions != null
            row.detailCopy.contentDescription = ctx.getString(R.string.cards_copy_field, ctx.getString(fieldName(d.field)))
            row.detailCopy.setOnClickListener { actions?.onCopy?.invoke(d) }
            b.cardDetails.addView(row.root)
        }
        // No saved details: the plain label (e.g. "In wallet"), as before
        b.cardDetails.isVisible = details.isNotEmpty()
        b.cardNumber.isVisible = details.isEmpty() && account.numberLabel.isNotEmpty()
        b.cardNumber.text = account.numberLabel

        // No saved details: the copy button sits beside the balance and copies it (the real figure, even while hidden)
        b.cardBalanceCopy.isVisible = actions != null && details.isEmpty()
        b.cardBalanceCopy.imageTintList = inkTint
        b.cardBalanceCopy.contentDescription = ctx.getString(R.string.cards_copy_field, ctx.getString(R.string.cards_balance_label))
        b.cardBalanceCopy.setOnClickListener {
            actions?.onCopy?.invoke(AccountDetail(AccountDetail.Field.BALANCE, balanceText.replace(' ', ' ')))
        }

        // A long balance (crores, paisa) is drawn smaller to fit beside the copy button: never wrapped or cut off
        b.cardBalance.fitOneLine(
            target = b.cardBalance.parent as android.view.View, // the row with the copy button
            extra = if (b.cardBalanceCopy.isVisible) ctx.dp(25) else 0, // 36 button − 11 pulled into the edge
            alignEnd = true,
        )

        // Every card on the Cards screen has its eye, whatever it holds (even PKR 0)
        // No eye on the card itself: the eye in the top bar (and Home's) shows or hides everything at once
        b.cardEye.isVisible = false
        b.cardEye.imageTintList = inkTint
        b.cardEye.setImageResource(if (show) R.drawable.ic_eye else R.drawable.ic_eye_slash)
        b.cardEye.contentDescription = ctx.getString(if (show) R.string.cards_hide_details else R.string.cards_show_details)
        b.cardEye.setOnClickListener { actions?.onEye?.invoke() }
        return b.root
    }

    private fun shortLabel(f: AccountDetail.Field) = when (f) {
        AccountDetail.Field.MOBILE -> R.string.cards_short_mobile
        AccountDetail.Field.ACCOUNT_NUMBER -> R.string.cards_short_account
        AccountDetail.Field.IBAN -> R.string.cards_iban
        AccountDetail.Field.BALANCE -> R.string.cards_balance_label
    }

    fun fieldName(f: AccountDetail.Field) = when (f) {
        AccountDetail.Field.MOBILE -> R.string.cards_mobile_number
        AccountDetail.Field.ACCOUNT_NUMBER -> R.string.cards_account_number
        AccountDetail.Field.IBAN -> R.string.cards_iban
        AccountDetail.Field.BALANCE -> R.string.cards_balance_label
    }

    /**
     * Copies the saved value itself (never the masked text) as a sensitive clip, so Android 13+ doesn't show it
     * in its clipboard preview. Says whether it worked; a refused clipboard is reported, not hidden.
     */
    fun copy(ctx: Context, detail: AccountDetail): Boolean {
        if (detail.value.isBlank()) return false
        return runCatching {
            val clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText(ctx.getString(fieldName(detail.field)), detail.value)
            clip.description.extras = PersistableBundle().apply {
                putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
            }
            clipboard.setPrimaryClip(clip) // throws if the system refuses it
            true
        }.getOrDefault(false)
    }

    /**
     * The card artwork (base, arc pattern, 65% colour) flattened once per colour into one image, at card
     * size. The layered drawable painted three full-card layers for every card on every frame (and re-drew a
     * large vector whenever a card was built); one image is a single cheap layer, shared by all cards.
     */
    private val artCache = HashMap<AccountColour, android.graphics.Bitmap>()

    /**
     * A card's width: Figma's 350dp, or on a narrow phone (e.g. 360dp wide) the screen less 16 on the left and
     * 28 on the right, so the whole card shows with the next one peeking in. Home's stack and Cards use the same
     * width, so a card opened from Home lands exactly on the Cards one.
     */
    fun cardWidth(ctx: Context): Int = ctx.dp(minOf(350, ctx.resources.configuration.screenWidthDp - 44))

    fun artBitmap(ctx: Context, colour: AccountColour): android.graphics.Bitmap = synchronized(artCache) {
        artCache.getOrPut(colour) {
            val w = ctx.dp(350)
            val h = ctx.dp(181)
            val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            ContextCompat.getDrawable(ctx, artFor(colour))!!.apply {
                setBounds(0, 0, w, h)
                draw(android.graphics.Canvas(bmp))
            }
            bmp.prepareToDraw() // upload to the GPU now, not on the first frame it's shown
            bmp
        }
    }

    fun artFor(colour: AccountColour) = when (colour) {
        AccountColour.PURPLE -> R.drawable.card_art_purple
        AccountColour.RED -> R.drawable.card_art_red
        AccountColour.ORANGE -> R.drawable.card_art_orange
        AccountColour.TEAL -> R.drawable.card_art_teal
    }

    /**
     * A short, still recognisable name for tight spots (widgets, entry rows, reminders): drops only filler
     * words. "Meezan Bank" → "Meezan", "Bank Alfalah" → "Alfalah", "National Bank of Pakistan" → "NBP",
     * "My Salary Account" stays whole (the first word alone, "My", said nothing).
     */
    fun shortName(name: String): String {
        val t = name.trim()
        KNOWN_SHORT[t.lowercase()]?.let { return it }
        val kept = t.split(' ').filter { it.isNotBlank() }.filterNot { it.lowercase() in FILLER }
        return if (kept.isEmpty()) t else kept.joinToString(" ")
    }

    private val FILLER = setOf("bank", "pakistan", "limited", "ltd", "ltd.", "of")
    private val KNOWN_SHORT = mapOf(
        "national bank of pakistan" to "NBP",
        "standard chartered pakistan" to "Standard Chartered",
        "bank al habib" to "Al Habib",
        "js bank" to "JS Bank",
        "mcb bank" to "MCB",
        "united bank" to "UBL",
        "habib bank" to "HBL",
    )
}
