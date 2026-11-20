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

    /** The slide every pushed screen uses (Settings, Edit account, Edit person...). */
    val slide: NavOptions = NavOptions.Builder()
        .setEnterAnim(R.anim.slide_in_right).setExitAnim(R.anim.fade_out)
        .setPopEnterAnim(R.anim.fade_in).setPopExitAnim(R.anim.slide_out_right)
        .build()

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
    fun newPerson(from: Fragment) = from.go(R.id.nav_new_person, animate = false)

    // ── Drawer and settings ──
    fun drawer(from: Fragment) = from.go(R.id.nav_drawer, animate = false)
    fun spendingRoomSettings(from: Fragment) = from.go(R.id.nav_spending_room)

    // ── Tasks ──
    fun quickAddTask(from: Fragment, listId: Long = -1L, title: String? = null, due: LocalDate? = null) =
        from.go(R.id.nav_quick_add_task, bundleOf("listId" to listId, "title" to title, "dueEpochDay" to (due?.toEpochDay() ?: -1L)), animate = false)
    fun editTask(from: Fragment, taskId: Long) = from.go(R.id.nav_edit_task, bundleOf("taskId" to taskId))
    fun logMoneyTask(from: Fragment, taskId: Long) = from.go(R.id.nav_log_money_task, bundleOf("taskId" to taskId), animate = false)

    // ── Voice ──
    fun voice(from: Fragment) = from.go(R.id.nav_voice, animate = false)
}
