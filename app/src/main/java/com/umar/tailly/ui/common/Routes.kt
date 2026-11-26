package com.umar.tailly.ui.common

import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.navigation.NavOptions
import androidx.navigation.fragment.findNavController
import com.umar.tailly.R
import com.umar.tailly.data.local.EntryType
import java.time.LocalDate
import java.time.YearMonth

/**
 * Every way to open a screen from another screen. One place, so argument names never drift.
 * Each area owns its res/navigation/nav_*.xml; the argument names here must match it.
 */
object Routes {

    /**
     * The slide every pushed screen uses (Settings, Edit account, Edit person...): the new screen glides in
     * from the right while the one underneath drifts left and fades; Back plays it in reverse.
     */
    private val SLIDE: NavOptions = NavOptions.Builder()
        .setEnterAnim(R.anim.slide_in_right).setExitAnim(R.anim.slide_out_left)
        .setPopEnterAnim(R.anim.slide_in_left).setPopExitAnim(R.anim.slide_out_right)
        .build()

    /** The slide, or nothing when Settings › Animations is Off. */
    val slide: NavOptions? get() = if (Motion.off) null else SLIDE

    private fun Fragment.go(id: Int, args: android.os.Bundle? = null, animate: Boolean = true) {
        val nav = findNavController()
        // Ignore double taps that would open the same screen twice.
        if (nav.currentDestination?.parent?.id == id) return
        nav.navigate(id, args, if (animate) slide else null)
    }

    // ── Money ──
    /** [accountId]: start the check at this account (Cards "Check now"); -1 = biggest balance first. */
    fun balanceCheck(from: Fragment, accountId: Long = -1L) =
        from.go(R.id.nav_balance_check, if (accountId > 0) bundleOf("accountId" to accountId) else null)
    fun balanceSchedule(from: Fragment) = from.go(R.id.nav_balance_schedule)
    fun insights(from: Fragment, month: YearMonth? = null) = from.go(R.id.nav_insights, bundleOf("month" to month?.toString()))
    fun cards(from: Fragment, accountId: Long = -1L) = from.go(R.id.nav_cards, bundleOf("accountId" to accountId))

    /**
     * Cards opened from a card on Home: the card has already landed exactly where Cards shows it, so the
     * whole page appears at once (no slide, no fade) the moment it is drawn. Back fades it away quickly.
     */
    private val cardFade: NavOptions = NavOptions.Builder()
        .setPopExitAnim(R.anim.card_close_exit)
        .build()

    fun cardsFromCard(from: Fragment, accountId: Long) {
        val nav = from.findNavController()
        if (nav.currentDestination?.parent?.id == R.id.nav_cards) return
        nav.navigate(
            R.id.nav_cards,
            bundleOf("accountId" to accountId, com.umar.tailly.ui.cards.CardsFragment.ARG_FROM_HOME_CARD to true),
            if (Motion.off) null else if (Motion.extras) cardFade else slide,
        )
    }
    fun addAccount(from: Fragment) = from.go(R.id.nav_add_account, animate = false)
    fun entryDetail(from: Fragment, entryId: Long) = from.go(R.id.nav_entry_detail, bundleOf("entryId" to entryId))

    /**
     * The Add entry sheet. Everything optional: pre-fill from Quick add (category), smart add / voice
     * (title + amount), a person screen (personId + LENT...), a money task (taskId), a balance check difference.
     */
    fun addEntry(
        from: Fragment,
        type: EntryType = EntryType.EXPENSE,
        categoryId: Long = -1L,
        accountId: Long = -1L,
        personId: Long = -1L,
        amountPaisa: Long = 0L,
        title: String? = null,
        taskId: Long = -1L,
        fromVoice: Boolean = false,
        fromBalanceCheck: Boolean = false,
    ) = from.go(
        R.id.nav_add_entry,
        bundleOf(
            "type" to type.name, "categoryId" to categoryId, "accountId" to accountId, "personId" to personId,
            "amountPaisa" to amountPaisa, "title" to title, "taskId" to taskId,
            "fromVoice" to fromVoice, "fromBalanceCheck" to fromBalanceCheck,
        ),
        animate = false,
    )

    // ── People ──
    fun person(from: Fragment, personId: Long) = from.go(R.id.nav_person, bundleOf("personId" to personId))
    /** [fromContacts]: open the phone's contact picker straight away, then show the form filled in. */
    fun newPerson(from: Fragment, fromContacts: Boolean = false) =
        from.go(R.id.nav_new_person, bundleOf("fromContacts" to fromContacts), animate = false)

    // ── Drawer and settings ──
    fun drawer(from: Fragment) = from.go(R.id.nav_drawer, animate = false)
    fun spendingRoomSettings(from: Fragment) = from.go(R.id.nav_spending_room)

    // ── Tasks ──
    fun quickAddTask(from: Fragment, listId: Long = -1L, title: String? = null, due: LocalDate? = null) =
        from.go(R.id.nav_quick_add_task, bundleOf("listId" to listId, "title" to title, "dueEpochDay" to (due?.toEpochDay() ?: -1L)), animate = false)
    fun editTask(from: Fragment, taskId: Long) = from.go(R.id.nav_edit_task, bundleOf("taskId" to taskId))
    /** [dueDay]: the due date (epoch day) the caller was showing for this bill, or -1. An old one is refused. */
    fun logMoneyTask(from: Fragment, taskId: Long, dueDay: Long = -1L) =
        from.go(R.id.nav_log_money_task, bundleOf("taskId" to taskId, "dueDay" to dueDay), animate = false)

    // ── Voice ──
    fun voice(from: Fragment) = from.go(R.id.nav_voice, animate = false)
}
