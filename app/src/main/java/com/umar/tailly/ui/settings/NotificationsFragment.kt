package com.umar.tailly.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import android.view.View
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.profile.DailyTimes
import com.umar.tailly.databinding.SettingsNotificationsBinding
import com.umar.tailly.databinding.SettingsRowBinding
import com.umar.tailly.notify.NotifyPermission
import com.umar.tailly.notify.Reminders
import com.umar.tailly.ui.common.DateText
import com.umar.tailly.ui.pickers.TaskPickers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Settings · Notifications (220:7839).
 *
 * - Four switches: which kinds of reminders are on.
 * - Daily reminder times: one row each. Tap a row to change or remove it, "Add another time" for more.
 * - "Are reminders reaching you?": what Android currently allows, and a test button.
 *
 * Only the choices are saved here. Scheduling reads them (Reminders.rescheduleAll), and every change
 * on this screen sets the alarms again straight away.
 */
class NotificationsFragment : Fragment(R.layout.settings_notifications) {

    private var _binding: SettingsNotificationsBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = SettingsNotificationsBinding.bind(view)
        val store = requireContext().app.profileStore
        settingsInsets(binding.scroll, binding.content)
        binding.topBar.settings(this, getString(R.string.settings_notifications))

        // A switch that is ON does nothing if Android isn't allowed to show notifications,
        // so turning one on also asks for that permission (it only asks when it's missing).
        fun change(on: Boolean, save: suspend () -> Unit) {
            if (on) NotifyPermission.request(this)
            saveThenReschedule(save)
        }
        binding.reminders.bind(getString(R.string.settings_task_debt_reminders)) { on -> change(on) { store.setNotifyReminders(on) } }
        binding.moneyTasks.bind(getString(R.string.settings_money_task_due)) { on -> change(on) { store.setNotifyMoneyTasks(on) } }
        binding.balanceCheck.bind(getString(R.string.settings_balance_check_day)) { on -> change(on) { store.setNotifyBalanceCheck(on) } }
        binding.night.bind(getString(R.string.settings_night_reminder)) { on -> change(on) { store.setNightReminder(on) } }
        binding.addTime.bind(R.drawable.ic_plus, getString(R.string.settings_add_time), caret = false) { addTime() }
        binding.preview.info(getString(R.string.settings_night_preview_title), getString(R.string.settings_night_preview_body))

        binding.statusAllowed.bind(R.drawable.ic_bell, getString(R.string.settings_delivery_allowed)) { NotifyPermission.request(this) }
        binding.statusExact.bind(R.drawable.ic_clock, getString(R.string.settings_delivery_exact)) { openExactAlarmSettings() }
        binding.statusBattery.bind(R.drawable.ic_lightbulb, getString(R.string.settings_delivery_battery)) { openBatterySettings() }
        binding.sendTest.setOnClickListener { sendTest() }

        collectWhileStarted(store.notifyReminders) { binding.reminders.show(it) }
        collectWhileStarted(store.notifyMoneyTasks) { binding.moneyTasks.show(it) }
        collectWhileStarted(store.notifyBalanceCheck) { binding.balanceCheck.show(it) }
        collectWhileStarted(store.nightReminder) { binding.night.show(it) }
        collectWhileStarted(store.nightReminderTimes) { showTimes(it) }

        // The switches start ON. If Android is still blocking notifications, say so as soon as this
        // screen opens (once, not again after a rotation), instead of showing switches that do nothing.
        if (savedInstanceState == null) viewLifecycleOwner.lifecycleScope.launch {
            val anyOn = store.notifyReminders.first() || store.notifyMoneyTasks.first() ||
                store.notifyBalanceCheck.first() || store.nightReminder.first()
            if (anyOn) NotifyPermission.request(this@NotificationsFragment)
        }
    }

    /** Coming back from Android's settings: the three status rows may have changed. */
    override fun onResume() {
        super.onResume()
        showDeliveryStatus()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    /** Saves a choice, then sets the alarms again so the change takes effect now, not at the next app start. */
    private fun saveThenReschedule(save: suspend () -> Unit) {
        val ctx = requireContext().applicationContext
        // lifecycleScope (not the view's): leaving the screen right after a tap must not cancel the save
        lifecycleScope.launch {
            save()
            Reminders.rescheduleAllAsync(ctx)
        }
    }

    // ───────────── Daily reminder times ─────────────

    /** One row per time: "Reminder 1 · 1:00 PM". */
    private fun showTimes(times: List<Int>) {
        val b = _binding ?: return
        b.timeRows.removeAllViews()
        times.forEachIndexed { index, minutes ->
            layoutInflater.settingsRow(b.timeRows, R.drawable.ic_clock, getString(R.string.settings_reminder_n, index + 1), DateText.time(minutes)) {
                timeOptions(times, minutes)
            }
        }
        // No point offering "add" once the day is full
        b.addTime.root.alpha = if (times.size >= DailyTimes.MAX) 0.4f else 1f
    }

    /** Tapping a time: change it, or remove it. */
    private fun timeOptions(times: List<Int>, minutes: Int) {
        TaskPickers.radio(this, DateText.time(minutes), listOf(getString(R.string.settings_change_time), getString(R.string.settings_remove_time)), -1) { choice ->
            when (choice) {
                0 -> pickTime(start = minutes) { picked -> saveTimes(times - minutes + picked, turnOn = true) }
                // Removing the last time is the same as switching the daily reminder off
                1 -> saveTimes(times - minutes, turnOn = false)
            }
        }
    }

    private fun addTime() {
        val store = requireContext().app.profileStore
        viewLifecycleOwner.lifecycleScope.launch {
            val times = store.nightReminderTimes.first()
            if (times.size >= DailyTimes.MAX) {
                settingsSnackbar(getString(R.string.settings_times_full, DailyTimes.MAX))
                return@launch
            }
            pickTime(start = DailyTimes.suggestNext(times)) { picked ->
                if (picked in times) settingsSnackbar(getString(R.string.settings_time_taken))
                else saveTimes(times + picked, turnOn = true)
            }
        }
    }

    private fun saveTimes(times: List<Int>, turnOn: Boolean) {
        val store = requireContext().app.profileStore
        saveThenReschedule {
            store.setNightReminderTimes(times)
            if (times.isEmpty()) store.setNightReminder(false) else if (turnOn) store.setNightReminder(true)
        }
    }

    /** Android's own clock picker (286:19321), 12 or 24 hour to match the phone. */
    private fun pickTime(start: Int, onPicked: (Int) -> Unit) {
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(if (DateFormat.is24HourFormat(requireContext())) TimeFormat.CLOCK_24H else TimeFormat.CLOCK_12H)
            .setHour(start / 60)
            .setMinute(start % 60)
            .setTitleText(R.string.settings_night_reminder)
            .build()
        picker.addOnPositiveButtonClickListener { onPicked(picker.hour * 60 + picker.minute) }
        picker.show(childFragmentManager, "reminderTime")
    }

    // ───────────── Are reminders reaching you? ─────────────

    /**
     * Three things can stop a reminder, and none of them is visible from inside an app unless we say so:
     * 1. notifications are not allowed, so nothing can be shown;
     * 2. exact timing is not allowed (Android 12+), so a reminder can arrive minutes late;
     * 3. the phone's battery saver closes Tailly in the background, so the alarm never rings.
     * Each row shows the current answer in green or red and opens the place to fix it.
     */
    private fun showDeliveryStatus() {
        val b = _binding ?: return
        val ctx = requireContext()
        status(b.statusAllowed, NotifyPermission.enabled(ctx), R.string.settings_status_allowed, R.string.settings_status_blocked)
        status(b.statusExact, Reminders.exactTimingAllowed(ctx), R.string.settings_status_exact_on, R.string.settings_status_exact_off)
        status(b.statusBattery, Reminders.batteryUnrestricted(ctx), R.string.settings_status_battery_ok, R.string.settings_status_battery_limited)
    }

    private fun status(row: SettingsRowBinding, ok: Boolean, good: Int, bad: Int) {
        row.setValue(getString(if (ok) good else bad))
        row.rowValue.setTextColor(ContextCompat.getColor(requireContext(), if (ok) R.color.text_secondary else R.color.status_error_text))
    }

    private fun sendTest() {
        val sent = Reminders.postTest(requireContext())
        settingsSnackbar(getString(if (sent) R.string.settings_test_sent else R.string.settings_test_blocked))
    }

    /** Android 12+: the screen where the user lets Tailly ring at the exact minute. Older phones always can. */
    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT < 31) return
        open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + requireContext().packageName)))
    }

    /** The list where the user tells the battery saver to leave Tailly alone. */
    private fun openBatterySettings() {
        open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }

    /** Some phones don't have one of these screens: fall back to Tailly's own page in Android settings. */
    private fun open(intent: Intent) {
        val ctx = requireContext()
        val appPage = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))
        runCatching { startActivity(intent) }.onFailure { runCatching { startActivity(appPage) } }
    }
}
