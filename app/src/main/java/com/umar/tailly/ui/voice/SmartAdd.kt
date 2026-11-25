package com.umar.tailly.ui.voice

import android.content.Context
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavController
import androidx.navigation.fragment.NavHostFragment
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.local.AccountType
import com.umar.tailly.data.local.CategoryKind
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.databinding.ViewSmartAddBoxBinding
import com.umar.tailly.ui.common.Routes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * Home's SmartAddBox: type or speak "Rickshaw 300" (→ Add entry, pre-filled) or "Call Ali tomorrow"
 * (→ a new task). Figma: "Home · Smart add, typing", "Home · Voice listening/review/couldn't hear",
 * "Smart add couldn't read it (snackbar)", "Smart add opens a task".
 * The API is FIXED (MainActivity calls attach); owned by the Voice area.
 *
 * Nothing is saved here: every item opens its pre-filled sheet, and only that sheet's Save saves.
 * When one sentence holds several items ("Rickshaw 300, and call Ali tomorrow") they open one after
 * the other: the next opens when the previous sheet closes and Home is back on screen.
 */
object SmartAdd {

    private var boxRef: WeakReference<ViewSmartAddBoxBinding>? = null
    private var hostRef: (() -> Fragment?)? = null
    private val queue = ArrayDeque<Pending>()
    /** Weak: a static field must not keep a screen (and its Context) alive. */
    private var listeningNav: WeakReference<NavController>? = null

    private class Pending(val item: SmartItem, val fromVoice: Boolean)

    /**
     * Remembers the bar at the bottom of the main screen and how to find the fragment on screen.
     * Both are only used to open queued sheets one after another (see [open]).
     * The typing box itself was removed from Home; voice is the way in.
     */
    fun attach(box: ViewSmartAddBoxBinding, host: () -> Fragment?) {
        boxRef = WeakReference(box)
        hostRef = host
    }

    /**
     * Opens each item's pre-filled sheet, one after the other. [host] must be the fragment on screen
     * (Home): call this after the voice sheet has been dismissed.
     */
    fun open(host: Fragment, items: List<SmartItem>, fromVoice: Boolean) {
        if (items.isEmpty()) return
        queue.clear()
        items.forEach { queue.addLast(Pending(it, fromVoice)) }
        leftHome = false
        hostDestination = runCatching { NavHostFragment.findNavController(host).currentDestination?.id }.getOrNull() ?: R.id.homeFragment
        watchNav(host)
        openNext(host)
    }

    /** True once a sheet opened from the queue is on screen; Home coming back then opens the next one. */
    private var leftHome = false

    /** The screen voice was used from (Home, Money, Tasks...): its sheets open there, one after another. */
    private var hostDestination = R.id.homeFragment

    private fun watchNav(host: Fragment) {
        val nav = runCatching { NavHostFragment.findNavController(host) }.getOrNull() ?: return
        if (listeningNav?.get() === nav) return
        listeningNav = WeakReference(nav)
        // Note: Android calls this at once with the current destination (Home) too; leftHome guards that.
        nav.addOnDestinationChangedListener { _, destination, _ ->
            if (destination.id != hostDestination) { leftHome = true; return@addOnDestinationChangedListener }
            if (queue.isEmpty() || !leftHome) return@addOnDestinationChangedListener
            leftHome = false
            val root = boxRef?.get()?.root ?: return@addOnDestinationChangedListener
            // Let the closing sheet finish before the next one opens
            root.postDelayed({ hostRef?.invoke()?.let { if (it.isResumed) openNext(it) } }, 250)
        }
    }

    private fun openNext(host: Fragment) {
        val next = queue.removeFirstOrNull() ?: return
        val context = host.context ?: return
        host.viewLifecycleOwner.lifecycleScope.launch {
            when (val item = next.item) {
                is SmartItem.TaskItem -> Routes.quickAddTask(host, title = item.title, due = item.due)
                is SmartItem.Money -> {
                    val ids = resolve(context, item)
                    Routes.addEntry(
                        host,
                        type = item.type,
                        categoryId = ids.categoryId,
                        accountId = ids.accountId,
                        personId = ids.personId,
                        amountPaisa = item.amountPaisa,
                        title = if (ids.personId != -1L) null else item.title,
                        fromVoice = next.fromVoice,
                    )
                }
            }
        }
    }

    // ───────────── Names → ids ─────────────

    class Resolved(val categoryId: Long, val accountId: Long, val personId: Long, val categoryName: String?, val accountName: String?)

    /** Finds the category, account and person a money item talks about, by name. -1 = not found. */
    suspend fun resolve(context: Context, item: SmartItem.Money): Resolved {
        val app = context.app
        val kind = when (item.type) {
            EntryType.INCOME -> CategoryKind.INCOME
            EntryType.EXPENSE -> CategoryKind.EXPENSE
            else -> null
        }
        val category = kind?.let { k ->
            val all = app.moneyRepository.allCategories.first().filter { it.kind == k && !it.isArchived }
            val titleWords = item.title.orEmpty().lowercase().split(' ')
            all.firstOrNull { it.name.equals(item.categoryHint, ignoreCase = true) }
                ?: all.firstOrNull { it.name.lowercase() in titleWords }
        }

        val accounts = app.moneyRepository.activeAccounts.first()
        val account = item.accountHint?.let { hint ->
            when (hint) {
                "cash", "wallet" -> accounts.firstOrNull { it.type == AccountType.CASH }
                    ?: accounts.firstOrNull { it.name.equals(hint, ignoreCase = true) }
                "bank", "card", "debit", "credit" -> accounts.firstOrNull { it.name.lowercase().replace(" ", "").contains(hint) }
                    ?: accounts.firstOrNull { it.type == AccountType.BANK }
                else -> accounts.firstOrNull { it.name.lowercase().replace(" ", "").contains(hint) }
            }
        }

        val person = if (item.type in DEBT_TYPES) {
            val words = item.title.orEmpty().lowercase().split(' ').toSet()
            app.peopleRepository.activePeople.first().firstOrNull { p ->
                p.name.lowercase() in words || p.name.lowercase().substringBefore(' ') in words
            }
        } else null

        return Resolved(
            categoryId = category?.id ?: -1L,
            accountId = account?.id ?: -1L,
            personId = person?.id ?: -1L,
            categoryName = category?.name,
            accountName = account?.name,
        )
    }

    private val DEBT_TYPES = setOf(EntryType.LENT, EntryType.BORROWED, EntryType.GOT_BACK, EntryType.PAID_BACK)
}
