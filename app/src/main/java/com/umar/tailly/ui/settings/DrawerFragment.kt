package com.umar.tailly.ui.settings

import android.app.Dialog
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import androidx.activity.ComponentDialog
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.google.android.material.snackbar.Snackbar
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.backup.Backup
import com.umar.tailly.databinding.SettingsDrawerBinding
import com.umar.tailly.databinding.SettingsRowBinding
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.Routes
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

/**
 * The drawer (Figma "Drawer (avatar tap)" 168:5107), opened from Home's avatar via Routes.drawer.
 * A full-screen dialog so Home stays visible behind the scrim; the 320dp panel slides in from the left.
 * Rows open the Settings screens (which closes the drawer), except Hide amounts (toggles here)
 * and Export CSV (save dialog, then "Exported n entries to ..." snackbar, 303:20177).
 */
class DrawerFragment : DialogFragment() {

    private var _binding: SettingsDrawerBinding? = null
    private val binding get() = _binding!!

    private lateinit var accountsRow: SettingsRowBinding
    private lateinit var categoriesRow: SettingsRowBinding
    private lateinit var currencyRow: SettingsRowBinding
    private lateinit var spendingRow: SettingsRowBinding
    private lateinit var nightRow: SettingsRowBinding
    private lateinit var balanceRow: SettingsRowBinding
    private lateinit var lockRow: SettingsRowBinding
    private lateinit var hideRow: SettingsRowBinding
    private lateinit var archivedRow: SettingsRowBinding

    private var closing = false
    /** Set when we sent the user to PIN setup; on return, "App lock is on." if it worked (281:16794). */
    private var waitingForLockSetup = false

    private val exportCsv = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) export(uri)
    }

    override fun getTheme(): Int = R.style.Tailly_Settings_DrawerDialog

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState)
        (dialog as? ComponentDialog)?.onBackPressedDispatcher?.addCallback(this) { close() }
        return dialog
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.let { window ->
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        SettingsDrawerBinding.inflate(inflater, container, false).also { _binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).roundToInt()

        ViewCompat.setOnApplyWindowInsetsListener(binding.drawerScroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.drawerContent.updatePadding(top = bars.top + dp(24), bottom = bars.bottom + dp(24))
            insets
        }

        binding.scrim.setOnClickListener { close() }
        binding.profile.setOnClickListener { open(R.id.settingsEditProfileFragment) }
        buildRows()
        observe()

        if (savedInstanceState == null) {
            binding.panel.translationX = -dp(344).toFloat()
            binding.scrim.alpha = 0f
            binding.panel.animate().translationX(0f).setDuration(260).setInterpolator(DecelerateInterpolator(2f)).start()
            binding.scrim.animate().alpha(1f).setDuration(260).start()
        }
    }

    override fun onResume() {
        super.onResume()
        if (waitingForLockSetup) {
            waitingForLockSetup = false
            viewLifecycleOwner.lifecycleScope.launch {
                if (requireContext().app.profileStore.appLockEnabled.first()) snackbar(getString(R.string.settings_app_lock_on))
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun buildRows() {
        val inflater = layoutInflater
        val b = binding
        // Money
        accountsRow = inflater.settingsRow(b.groupMoney, R.drawable.ic_wallet, getString(R.string.settings_accounts_and_cards)) { Routes.cards(this) }
        categoriesRow = inflater.settingsRow(b.groupMoney, R.drawable.ic_tag, getString(R.string.settings_categories)) { open(R.id.settingsCategoriesFragment) }
        currencyRow = inflater.settingsRow(b.groupMoney, R.drawable.ic_coins, getString(R.string.settings_currency)) { open(R.id.settingsCurrencyFragment) }
        spendingRow = inflater.settingsRow(b.groupMoney, R.drawable.ic_chart_pie_slice, getString(R.string.settings_spending_room)) { Routes.spendingRoomSettings(this) }
        // Reminders
        inflater.settingsRow(b.groupReminders, R.drawable.ic_bell, getString(R.string.settings_notifications)) { open(R.id.settingsNotificationsFragment) }
        nightRow = inflater.settingsRow(b.groupReminders, R.drawable.ic_alarm, getString(R.string.settings_night_reminder)) { open(R.id.settingsNotificationsFragment) }
        balanceRow = inflater.settingsRow(b.groupReminders, R.drawable.ic_scales, getString(R.string.settings_balance_check)) { Routes.balanceSchedule(this) }
        // Privacy and data
        lockRow = inflater.settingsRow(b.groupPrivacy, R.drawable.ic_lock, getString(R.string.settings_app_lock)) { onAppLock() }
        hideRow = inflater.settingsRow(b.groupPrivacy, R.drawable.ic_eye_slash, getString(R.string.settings_hide_amounts)) { toggleHidden() }
        inflater.settingsRow(b.groupPrivacy, R.drawable.ic_cloud_arrow_up, getString(R.string.settings_backup_and_restore)) { open(R.id.settingsBackupFragment) }
        inflater.settingsRow(b.groupPrivacy, R.drawable.ic_file_csv, getString(R.string.settings_export_csv)) { exportCsv.launch(Backup.suggestedCsvName()) }
        archivedRow = inflater.settingsRow(b.groupPrivacy, R.drawable.ic_clock_counter_clockwise, getString(R.string.settings_archived)) { open(R.id.settingsArchivedFragment) }
        // About
        inflater.settingsRow(b.groupAbout, R.drawable.ic_info, getString(R.string.settings_about_tailly), getString(R.string.settings_version_short, versionName())) {
            open(R.id.settingsAboutFragment)
        }
    }

    private fun observe() {
        val app = requireContext().app
        val store = app.profileStore
        val db = app.database
        val on = getString(R.string.settings_on)
        val off = getString(R.string.settings_off)

        collectWhileStarted(store.profile) { binding.profileName.text = it?.name.orEmpty() }
        collectWhileStarted(kotlinx.coroutines.flow.combine(store.avatarUri, store.profile) { uri, p -> uri to p?.name.orEmpty() }) { (uri, name) -> showAvatar(uri, name) }
        collectWhileStarted(db.accountDao().observeActive()) { accountsRow.setValue(it.size.toString()) }
        collectWhileStarted(db.categoryDao().observeAll().map { all -> all.count { !it.isArchived } }) { categoriesRow.setValue(it.toString()) }
        collectWhileStarted(store.currency) { currencyRow.setValue(it) }
        // "Hide amounts" (Home's eye button) hides the limit too: "PKR ••••"
        collectWhileStarted(combine(store.currency, store.spendingLimitPaisa, store.amountsHidden) { c, limit, hidden -> Triple(c, limit, hidden) }) { (c, limit, hidden) ->
            spendingRow.setValue(
                when {
                    limit == null -> off
                    hidden -> c + MoneyFormat.NBSP + MoneyFormat.HIDDEN
                    else -> SettingsUi.money(c, limit)
                },
            )
        }
        collectWhileStarted(combine(store.nightReminder, store.nightReminderMinutes) { enabled, min -> if (enabled) SettingsUi.time(min) else off }) {
            nightRow.setValue(it)
        }
        collectWhileStarted(store.balanceCheckDay) { day ->
            // Figma: "Weekly, Sun"
            val s = com.umar.tailly.ui.balance.BalanceSchedule.decode(day)
            val freq = when (s.frequency) {
                com.umar.tailly.ui.balance.CheckFrequency.OFF -> null
                com.umar.tailly.ui.balance.CheckFrequency.WEEKLY -> getString(R.string.balance_weekly)
                com.umar.tailly.ui.balance.CheckFrequency.MONTHLY -> getString(R.string.balance_monthly)
                com.umar.tailly.ui.balance.CheckFrequency.WEEKLY_AND_MONTHLY -> getString(R.string.balance_weekly_and_monthly)
            }
            balanceRow.setValue(if (freq == null) off else freq + ", " + s.day.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH))
        }
        collectWhileStarted(store.appLockEnabled) { lockRow.setValue(if (it) on else off) }
        collectWhileStarted(store.amountsHidden) { hideRow.setValue(if (it) on else off) }
        val archived = combine(
            db.accountDao().observeAll(), db.categoryDao().observeAll(), db.personDao().observeAll(), db.taskDao().observeAllLists(),
        ) { a, c, p, l -> a.count { it.isArchived } + c.count { it.isArchived } + p.count { it.isArchived } + l.count { it.isArchived } }
        collectWhileStarted(archived) { archivedRow.setValue(it.toString()) }
    }

    private fun showAvatar(uri: String?, name: String) {
        val initials = com.umar.tailly.ui.common.Avatars.forName(requireContext(), name)
        val file = uri?.let { Uri.parse(it) }
        if (file != null && (file.scheme != "file" || File(file.path.orEmpty()).exists())) {
            binding.avatar.setImageDrawable(null)
            binding.avatar.setImageURI(file)
            if (binding.avatar.drawable == null) binding.avatar.setImageDrawable(initials)
        } else {
            binding.avatar.setImageDrawable(initials)
        }
    }

    private fun open(destination: Int) {
        if (closing) return
        findNavController().navigate(destination, null, SettingsUi.slide)
    }

    private fun onAppLock() {
        viewLifecycleOwner.lifecycleScope.launch {
            if (requireContext().app.profileStore.appLockEnabled.first()) {
                open(R.id.settingsAppLockFragment)
            } else if (SettingsUi.openAppLockSetup(this@DrawerFragment)) {
                waitingForLockSetup = true
            } else {
                snackbar(getString(R.string.settings_app_lock_unavailable))
            }
        }
    }

    private fun toggleHidden() {
        val store = requireContext().app.profileStore
        viewLifecycleOwner.lifecycleScope.launch { store.setAmountsHidden(!store.amountsHidden.first()) }
    }

    private fun export(uri: Uri) {
        val ctx = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val ok = Backup.exportCsv(ctx, uri)
            if (!isAdded || _binding == null) return@launch
            if (ok) {
                val count = Backup.entryCount(ctx)
                val place = Backup.placeName(ctx, uri) ?: getString(R.string.settings_place_folder)
                snackbar(getString(R.string.settings_exported, count, place))
            } else {
                snackbar(getString(R.string.settings_export_failed))
            }
        }
    }

    /** Snackbars go on the dialog's own window, or they'd sit behind it. */
    private fun snackbar(text: String) {
        val root = _binding?.root ?: return
        Snackbar.make(root, text, Snackbar.LENGTH_LONG).show()
    }

    private fun close() {
        if (closing) return
        closing = true
        val b = _binding ?: return dismissAllowingStateLoss()
        b.panel.animate().translationX(-b.panel.width.toFloat()).setDuration(200).start()
        b.scrim.animate().alpha(0f).setDuration(200).withEndAction { if (isAdded) dismissAllowingStateLoss() }.start()
    }

    private fun versionName(): String = try {
        requireContext().packageManager.getPackageInfo(requireContext().packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }

    private fun ordinal(day: Int): String {
        val suffix = if (day in 11..13) "th" else when (day % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
        return "$day$suffix"
    }
}
