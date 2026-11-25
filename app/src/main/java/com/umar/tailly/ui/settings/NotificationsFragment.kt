package com.umar.tailly.ui.settings

import android.os.Bundle
import android.text.format.DateFormat
import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.databinding.SettingsNotificationsBinding
import com.umar.tailly.ui.common.DateText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Settings · Notifications (220:7839). Four switches, the night reminder time (Android time picker, 286:19321)
 * and a preview of the night reminder. Only the choices are saved here; scheduling reads them.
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

        fun launch(block: suspend () -> Unit) { viewLifecycleOwner.lifecycleScope.launch { block() } }
        binding.reminders.bind(getString(R.string.settings_task_debt_reminders)) { launch { store.setNotifyReminders(it) } }
        binding.moneyTasks.bind(getString(R.string.settings_money_task_due)) { launch { store.setNotifyMoneyTasks(it) } }
        binding.balanceCheck.bind(getString(R.string.settings_balance_check_day)) { launch { store.setNotifyBalanceCheck(it) } }
        binding.night.bind(getString(R.string.settings_night_reminder)) { launch { store.setNightReminder(it) } }
        binding.timeRow.bind(R.drawable.ic_clock, getString(R.string.settings_time)) { pickTime() }
        binding.preview.info(getString(R.string.settings_night_preview_title), getString(R.string.settings_night_preview_body))

        collectWhileStarted(store.notifyReminders) { binding.reminders.show(it) }
        collectWhileStarted(store.notifyMoneyTasks) { binding.moneyTasks.show(it) }
        collectWhileStarted(store.notifyBalanceCheck) { binding.balanceCheck.show(it) }
        collectWhileStarted(store.nightReminder) { binding.night.show(it) }
        collectWhileStarted(store.nightReminderMinutes) { binding.timeRow.setValue(DateText.time(it)) }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun pickTime() {
        val store = requireContext().app.profileStore
        viewLifecycleOwner.lifecycleScope.launch {
            val minutes = store.nightReminderMinutes.first()
            val picker = MaterialTimePicker.Builder()
                .setTimeFormat(if (DateFormat.is24HourFormat(requireContext())) TimeFormat.CLOCK_24H else TimeFormat.CLOCK_12H)
                .setHour(minutes / 60)
                .setMinute(minutes % 60)
                .setTitleText(R.string.settings_night_reminder)
                .build()
            picker.addOnPositiveButtonClickListener {
                val chosen = picker.hour * 60 + picker.minute
                viewLifecycleOwner.lifecycleScope.launch {
                    store.setNightReminderMinutes(chosen)
                    store.setNightReminder(true)
                }
            }
            picker.show(childFragmentManager, "nightTime")
        }
    }
}
