package com.umar.tailly.ui.balance

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.databinding.BalanceOptionRowBinding
import com.umar.tailly.databinding.BalanceScheduleBinding
import com.umar.tailly.ui.common.driveStatusScrim
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import kotlin.math.roundToInt

/**
 * Settings · Balance check schedule (Figma 206:6828): how often, which weekday, remind me.
 * Saved through ProfileStore.balanceCheckDay (packed, see [BalanceSchedule]) and notifyBalanceCheck.
 */
class BalanceScheduleFragment : Fragment(R.layout.balance_schedule) {

    private var _binding: BalanceScheduleBinding? = null
    private val binding get() = _binding!!

    private val profile get() = requireContext().app.profileStore

    /** The weekday picked while "Off" is selected (Off itself doesn't store a day). */
    private var day: DayOfWeek = BalanceSchedule.DEFAULT_DAY
    private var schedule = BalanceSchedule(CheckFrequency.OFF, BalanceSchedule.DEFAULT_DAY)

    private val frequencies = listOf(
        CheckFrequency.WEEKLY to R.string.balance_weekly,
        CheckFrequency.MONTHLY to R.string.balance_monthly,
        CheckFrequency.WEEKLY_AND_MONTHLY to R.string.balance_weekly_and_monthly,
        CheckFrequency.OFF to R.string.balance_off,
    )
    private val rows = mutableListOf<BalanceOptionRowBinding>()
    private val dayChips = mutableListOf<TextView>()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = BalanceScheduleBinding.bind(view)

        ViewCompat.setOnApplyWindowInsetsListener(binding.scroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.content.updatePadding(top = bars.top + dp(20))
            binding.scroll.updatePadding(bottom = bars.bottom)
            insets
        }
        binding.scroll.driveStatusScrim()

        binding.topBar.topTitle.setText(R.string.balance_title)
        binding.topBar.topSubtitle.isVisible = false
        binding.topBar.topAction.isVisible = false
        binding.topBar.topBack.isVisible = true
        binding.topBar.topBack.setOnClickListener { findNavController().navigateUp() }

        rows.clear()
        frequencies.forEach { (freq, label) ->
            val row = BalanceOptionRowBinding.inflate(layoutInflater, binding.options, false)
            row.optionLabel.setText(label)
            row.root.setOnClickListener { save(BalanceSchedule(freq, day)) }
            binding.options.addView(row.root)
            rows += row
        }

        dayChips.clear()
        val names = resources.getStringArray(R.array.balance_weekdays)
        DayOfWeek.values().forEachIndexed { i, d ->
            val chip = TextView(requireContext()).apply {
                text = names[i]
                gravity = Gravity.CENTER
                setPadding(dp(12), 0, dp(12), 0)
                setTextAppearance(R.style.TextAppearance_Tailly_BodySm)
                includeFontPadding = false
                maxLines = 1
                setOnClickListener {
                    day = d
                    save(if (schedule.frequency == CheckFrequency.OFF) BalanceSchedule(CheckFrequency.WEEKLY, d) else schedule.copy(day = d))
                }
            }
            binding.days.addView(chip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT).apply {
                if (i > 0) marginStart = dp(6)
            })
            dayChips += chip
        }

        binding.remind.setOnClickListener {
            val on = !binding.remindSwitch.isChecked
            binding.remindSwitch.setChecked(on)
            viewLifecycleOwner.lifecycleScope.launch { profile.setNotifyBalanceCheck(on) }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(profile.balanceCheckDay, profile.notifyBalanceCheck, requireContext().app.moneyRepository.activeAccounts) { d, n, a ->
                    Triple(d, n, a.size)
                }.collect { (value, notify, accounts) -> show(BalanceSchedule.decode(value), notify, accounts) }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
        rows.clear()
        dayChips.clear()
    }

    private fun save(new: BalanceSchedule) {
        if (new.frequency != CheckFrequency.OFF) day = new.day
        show(new, binding.remindSwitch.isChecked, lastAccounts)
        viewLifecycleOwner.lifecycleScope.launch { profile.setBalanceCheckDay(new.encode()) }
    }

    private var lastAccounts = 0
    private var firstShow = true

    private fun show(s: BalanceSchedule, notify: Boolean, accounts: Int) {
        schedule = s
        lastAccounts = accounts
        if (s.frequency != CheckFrequency.OFF) day = s.day
        val ctx = requireContext()

        rows.forEachIndexed { i, row ->
            val on = frequencies[i].first == s.frequency
            row.optionRadio.setImageResource(if (on) R.drawable.balance_radio_on else R.drawable.balance_radio_off)
            row.root.isSelected = on
        }

        val off = s.frequency == CheckFrequency.OFF
        DayOfWeek.values().forEachIndexed { i, d ->
            val chip = dayChips[i]
            val selected = !off && d == day
            chip.setBackgroundResource(if (selected) R.drawable.bg_pill_white else R.drawable.bg_chip)
            chip.setTextColor(ctx.getColor(if (selected) R.color.text_inverse else R.color.text_secondary))
            chip.isSelected = selected
        }
        binding.days.alpha = if (off) 0.4f else 1f
        binding.dayLabel.alpha = if (off) 0.4f else 1f

        binding.remindSwitch.setChecked(notify, animate = !firstShow)
        firstShow = false

        binding.note.text = if (accounts <= 0) getString(R.string.balance_schedule_note_none) else {
            val minutes = ((accounts + 1) / 2).coerceAtLeast(1)
            getString(
                R.string.balance_schedule_note,
                resources.getQuantityString(R.plurals.balance_schedule_accounts, accounts, numberWord(ctx, accounts, capital = true)),
                resources.getQuantityString(R.plurals.balance_schedule_minutes, minutes, numberWord(ctx, minutes)),
            )
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()
}
