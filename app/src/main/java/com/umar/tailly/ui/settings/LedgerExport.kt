package com.umar.tailly.ui.settings

import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.umar.tailly.R
import com.umar.tailly.data.backup.Backup
import com.umar.tailly.data.backup.Ledger
import com.umar.tailly.data.backup.LedgerPeriod
import com.umar.tailly.ui.common.DateText
import com.umar.tailly.ui.pickers.TaskPickers
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * "Export": a ledger for a period the user picks.
 *
 * The steps: pick the period (last 7 days, last 30 days, this month, last month, or two dates),
 * then Android's save dialog, then the file is written and a message says how many entries went in.
 *
 * The drawer and the Backup screen both offer Export, so the whole flow lives here once.
 * Create it as a property of the fragment (it registers the save dialog, which must happen early):
 *
 *     private val ledgerExport = LedgerExport(this) { message -> settingsSnackbar(message) }
 *     ...
 *     button.setOnClickListener { ledgerExport.start() }
 */
class LedgerExport(private val fragment: Fragment, private val show: (String) -> Unit) {

    private val saveFile = fragment.registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val period = pending
        pending = null
        if (uri != null && period != null) write(uri, period)
    }

    /** Opens the period picker. */
    fun start() {
        val today = LocalDate.now()
        val choices = listOf(
            R.string.settings_ledger_7_days to LedgerPeriod.last7Days(today),
            R.string.settings_ledger_30_days to LedgerPeriod.last30Days(today),
            R.string.settings_ledger_this_month to LedgerPeriod.thisMonth(today),
            R.string.settings_ledger_last_month to LedgerPeriod.lastMonth(today),
        )
        val labels = choices.map { (label, period) -> fragment.getString(label) + "  ·  " + rangeText(period) } +
            fragment.getString(R.string.settings_ledger_custom)
        TaskPickers.radio(fragment, fragment.getString(R.string.settings_ledger_title), labels, -1) { index ->
            if (index < choices.size) askWhere(choices[index].second) else pickCustom(today)
        }
    }

    /** Two date pickers, one after the other: from, then to. Neither can be in the future. */
    private fun pickCustom(today: LocalDate) {
        TaskPickers.date(fragment, today.withDayOfMonth(1), allowNone = false, latest = today, title = fragment.getString(R.string.settings_ledger_from)) { from ->
            if (from == null) return@date
            // The first sheet is still closing: open the second one on the next frame
            fragment.view?.post {
                if (!fragment.isAdded) return@post
                TaskPickers.date(fragment, today, allowNone = false, latest = today, title = fragment.getString(R.string.settings_ledger_to)) { to ->
                    if (to != null) askWhere(LedgerPeriod.between(from, to))
                }
            }
        }
    }

    private fun askWhere(period: LedgerPeriod) {
        pending = period
        saveFile.launch(Ledger.fileName(period))
    }

    private fun write(uri: Uri, period: LedgerPeriod) {
        val ctx = fragment.requireContext().applicationContext
        // lifecycleScope (not the view's): the write finishes even if the screen is left meanwhile
        fragment.lifecycleScope.launch {
            val count = Backup.exportLedger(ctx, uri, period)
            if (!fragment.isAdded) return@launch
            val message = when {
                count == null -> fragment.getString(R.string.settings_export_failed)
                count == 0 -> fragment.getString(R.string.settings_ledger_empty, rangeText(period))
                else -> {
                    val place = Backup.placeName(ctx, uri) ?: fragment.getString(R.string.settings_place_folder)
                    fragment.resources.getQuantityString(R.plurals.settings_ledger_exported, count, count, place)
                }
            }
            show(message)
        }
    }

    /** "1 Nov to 26 Nov" (with the year when the two ends are in different years). */
    private fun rangeText(period: LedgerPeriod): String {
        val sameYear = period.from.year == period.to.year
        val from = if (sameYear) DateText.short(period.from) else DateText.long(period.from)
        val to = if (sameYear) DateText.short(period.to) else DateText.long(period.to)
        return fragment.getString(R.string.settings_ledger_range, from, to)
    }

    private companion object {
        /**
         * The period chosen while Android's save dialog is open. Kept here, outside the fragment, because
         * rotating the phone with the dialog open makes a new fragment, and the answer must still find it.
         */
        var pending: LedgerPeriod? = null
    }
}
