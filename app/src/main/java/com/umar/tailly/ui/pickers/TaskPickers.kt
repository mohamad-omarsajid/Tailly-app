package com.umar.tailly.ui.pickers

import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.ReminderOption
import com.umar.tailly.databinding.PickerTaskDateBinding
import com.umar.tailly.databinding.PickerTaskOptionBinding
import com.umar.tailly.databinding.PickerTaskOptionsBinding
import com.umar.tailly.ui.common.TaillySheet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pickers used by task screens (Figma "12 · Pickers and prompts"): Due date, Time, Repeat, Reminder, List.
 * The API below is FIXED (other screens call it); the look is owned by the Tasks area.
 *
 * Each picker is a [TaskPickerSheet] (Figma PickerSheet 268:4869 / DatePicker 37:12665) shown from the host's
 * child fragment manager. Picking a radio card closes the sheet.
 */
object TaskPickers {

    /**
     * Figma "Picker · Due date" (269:12836). null = no date (only when [allowNone]).
     * The frame has no "clear" control: with [allowNone], tapping the selected day again clears it.
     */
    /** [latest]: days after it can't be picked (an entry can't happen in the future). */
    fun date(host: Fragment, selected: LocalDate?, allowNone: Boolean = true, latest: LocalDate? = null, title: String? = null, onPick: (LocalDate?) -> Unit) {
        TaskPickerSheet.show(host, title ?: host.getString(R.string.picker_task_due_title), dateStyle = true) { sheet, container ->
            val b = PickerTaskDateBinding.inflate(LayoutInflater.from(container.context), container, false)
            DateGrid(b, selected, allowNone, latest) { picked -> onPick(picked); sheet.dismiss() }
            b.root
        }
    }

    /** Android time picker. Minutes after midnight, null = no time. */
    fun time(host: Fragment, minutes: Int?, onPick: (Int?) -> Unit) {
        val m = minutes ?: (9 * 60)
        android.app.TimePickerDialog(host.requireContext(), { _, h, min -> onPick(h * 60 + min) }, m / 60, m % 60, false).apply {
            // "No time": back to a date-only task
            setButton(android.content.DialogInterface.BUTTON_NEUTRAL, host.getString(R.string.picker_task_no_time)) { _, _ -> onPick(null) }
        }.show()
    }

    /**
     * Figma "Picker · Repeat" (269:13373). null = Never.
     * Never, Daily, Weekly, Monthly, Yearly, as in Figma.
     */
    fun repeat(host: Fragment, selected: Frequency?, onPick: (Frequency?) -> Unit) {
        val options = listOf<Pair<Frequency?, Int>>(
            null to R.string.picker_task_never,
            Frequency.DAILY to R.string.picker_task_daily,
            Frequency.WEEKLY to R.string.picker_task_weekly,
            Frequency.MONTHLY to R.string.picker_task_monthly,
            Frequency.YEARLY to R.string.picker_task_yearly,
        )
        radio(host, host.getString(R.string.picker_task_repeat_title), options.map { host.getString(it.second) },
            options.indexOfFirst { it.first == selected }) { onPick(options[it].first) }
    }

    /** Figma "Picker · Reminder" (269:13516). */
    fun reminder(host: Fragment, selected: ReminderOption, onPick: (ReminderOption) -> Unit) {
        val options = listOf(ReminderOption.NONE, ReminderOption.AT_TIME, ReminderOption.ON_DUE_DATE, ReminderOption.DAY_BEFORE, ReminderOption.WEEK_BEFORE)
        radio(host, host.getString(R.string.picker_task_reminder_title), options.map { host.getString(reminderLabel(it)) },
            options.indexOf(selected)) { onPick(options[it]) }
    }

    /** Figma "Picker · List" (269:14463). "New list" asks for a name, creates the list and picks it. */
    fun list(host: Fragment, selectedId: Long?, onPick: (Long) -> Unit) {
        host.viewLifecycleOwner.lifecycleScope.launch {
            val lists = host.requireContext().app.taskRepository.lists.first()
            TaskPickerSheet.show(host, host.getString(R.string.picker_task_list_title)) { sheet, container ->
                val options = PickerTaskOptionsBinding.inflate(LayoutInflater.from(container.context), container, false)
                lists.forEachIndexed { i, list ->
                    addRadioCard(options.root, list.name, list.id == selectedId, first = i == 0) { onPick(list.id); sheet.dismiss() }
                }
                // "New list": Button md secondary, 38 tall, + icon 16, 8 between icon and label
                val ctx = container.context
                options.root.addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    minimumHeight = ctx.dp(38)
                    setPadding(ctx.dp(16), ctx.dp(8), ctx.dp(16), ctx.dp(8))
                    setBackgroundResource(R.drawable.bg_pill_secondary)
                    addView(android.widget.ImageView(ctx).apply {
                        setImageResource(R.drawable.ic_plus)
                        imageTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.text_primary))
                    }, LinearLayout.LayoutParams(ctx.dp(16), ctx.dp(16)).apply { marginEnd = ctx.dp(8) })
                    addView(TextView(ctx).apply {
                        setTextAppearance(R.style.TextAppearance_Tailly_ButtonMd)
                        setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                        maxLines = 1
                        text = ctx.getString(R.string.picker_task_new_list)
                    })
                    setOnClickListener {
                        sheet.dismiss()
                        textInput(host, ctx.getString(R.string.tasks_new_list_title), ctx.getString(R.string.tasks_list_name), "",
                            ctx.getString(R.string.tasks_create_list)) { name ->
                            host.viewLifecycleOwner.lifecycleScope.launch { onPick(host.requireContext().app.taskRepository.addList(name)) }
                        }
                    }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (lists.isNotEmpty()) topMargin = ctx.dp(8)
                })
                options.root
            }
        }
    }

    // ───────────── Building blocks the Tasks screens reuse ─────────────

    /** A PickerSheet of radio cards. [selected] = -1 for none. Picking closes the sheet. */
    fun radio(host: Fragment, title: String, labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
        TaskPickerSheet.show(host, title) { sheet, container ->
            val options = PickerTaskOptionsBinding.inflate(LayoutInflater.from(container.context), container, false)
            labels.forEachIndexed { i, label ->
                addRadioCard(options.root, label, i == selected, first = i == 0) { onPick(i); sheet.dismiss() }
            }
            options.root
        }
    }

    /**
     * One-field sheet (Figma "New list" 263:12135): label, TextInput, primary Button lg.
     * [numeric] switches to a decimal keyboard (amounts).
     */
    fun textInput(
        host: Fragment,
        title: String,
        label: String,
        initial: String,
        button: String,
        numeric: Boolean = false,
        onDone: (String) -> Unit,
    ) {
        TaskPickerSheet.show(host, title, keyboard = true, inset = true) { sheet, container ->
            val ctx = container.context
            val root = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(ctx.dp(16), 0, ctx.dp(16), ctx.dp(16))
            }
            val inflater = LayoutInflater.from(ctx)
            val field = inflater.inflate(R.layout.picker_task_text_field, root, false)
            root.addView(field)
            field.findViewById<TextView>(R.id.textFieldLabel).text = label
            val edit = field.findViewById<android.widget.EditText>(R.id.textFieldInput)
            edit.setText(initial)
            edit.setSelection(edit.text.length)
            if (numeric) edit.inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            val go = field.findViewById<TextView>(R.id.textFieldButton)
            go.text = button
            fun submit() {
                val text = edit.text.toString().trim()
                if (text.isEmpty()) return
                onDone(text)
                sheet.dismiss()
            }
            go.setOnClickListener { submit() }
            edit.setOnEditorActionListener { _, _, _ -> submit(); true }
            edit.requestFocus()
            root
        }
    }

    /** Two-button confirm sheet (delete a list): title, message, destructive primary + Cancel. */
    fun confirm(host: Fragment, title: String, message: String, action: String, onConfirm: () -> Unit) {
        TaskPickerSheet.show(host, title) { sheet, container ->
            sheet.description = message
            val ctx = container.context
            val inflater = LayoutInflater.from(ctx)
            val root = inflater.inflate(R.layout.picker_task_confirm, container, false)
            root.findViewById<TextView>(R.id.confirmAction).apply {
                text = action
                setOnClickListener { onConfirm(); sheet.dismiss() }
            }
            root.findViewById<TextView>(R.id.confirmCancel).setOnClickListener { sheet.dismiss() }
            root
        }
    }

    fun reminderLabel(option: ReminderOption): Int = when (option) {
        ReminderOption.NONE -> R.string.picker_task_reminder_none
        ReminderOption.AT_TIME -> R.string.picker_task_reminder_at_time
        ReminderOption.ON_DUE_DATE -> R.string.picker_task_reminder_on_due
        ReminderOption.DAY_BEFORE -> R.string.picker_task_reminder_day_before
        ReminderOption.WEEK_BEFORE -> R.string.picker_task_reminder_week_before
        ReminderOption.MONTHLY -> R.string.picker_task_reminder_monthly
    }

    fun addRadioCard(parent: LinearLayout, label: String, checked: Boolean, first: Boolean, onClick: () -> Unit) {
        val card = PickerTaskOptionBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        card.optionLabel.text = label
        card.optionRadio.setBackgroundResource(if (checked) R.drawable.tasks_bg_radio_on else R.drawable.tasks_bg_radio_off)
        card.root.isSelected = checked
        card.root.setOnClickListener { onClick() }
        parent.addView(card.root, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { if (!first) topMargin = parent.context.dp(8) })
    }
}

private fun android.content.Context.dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

/**
 * The Figma PickerSheet: TaillySheet chrome with the header flush under the handle and no gap before the options.
 * [inset] = the Quick add / New list header (inset 16, divider 16 from the edges).
 * [dateStyle] = the DatePicker look: no handle, no close X, 16 side padding in the header, radius 12 with a border.
 * Content is built by a lambda, which can't survive the activity being recreated, so a restored sheet just closes.
 */
class TaskPickerSheet : TaillySheet() {

    private var build: ((TaskPickerSheet, ViewGroup) -> View)? = null
    private var pendingTitle: String = ""
    private var dateStyle = false
    private var keyboard = false
    private var inset = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (build == null) dismissAllowingStateLoss()
    }

    override fun onCreateContent(inflater: LayoutInflater, container: ViewGroup): View =
        build?.invoke(this, container) ?: FrameLayout(container.context)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        title = pendingTitle
        val ctx = view.context
        chrome.sheetHeader.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = 0 }
        chrome.sheetContent.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = 0 }
        // The handle (grabber) is the chrome's first child: 8 above it, then the header right under it.
        val handle = (chrome.root as ViewGroup).getChildAt(0)
        if (dateStyle) {
            handle.isVisible = false
            chrome.sheetClose.isVisible = false
            chrome.sheetHeader.updatePadding(left = ctx.dp(16), right = ctx.dp(16))
            chrome.root.setBackgroundResource(R.drawable.tasks_bg_date_sheet)
        }
        if (inset) {
            // Quick add / New list look: header inset 16 with no side padding, 16 below the handle
            chrome.sheetHeader.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = ctx.dp(16); marginStart = ctx.dp(16); marginEnd = ctx.dp(16) }
            chrome.sheetHeader.updatePadding(left = 0, right = 0)
        }
        padForNavBar(chrome.root)
        if (keyboard) dialog?.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }

    /** Leave room for the gesture bar (Figma "Home indicator", 32). */
    private fun padForNavBar(root: View) {
        val start = root.paddingBottom
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars())
            v.updatePadding(bottom = start + bars.bottom)
            insets
        }
    }

    companion object {
        fun show(
            host: Fragment,
            title: String,
            dateStyle: Boolean = false,
            keyboard: Boolean = false,
            inset: Boolean = false,
            build: (TaskPickerSheet, ViewGroup) -> View,
        ) {
            if (!host.isAdded || host.childFragmentManager.isStateSaved) return
            TaskPickerSheet().apply {
                this.build = build
                this.pendingTitle = title
                this.dateStyle = dateStyle
                this.keyboard = keyboard
                this.inset = inset
            }.show(host.childFragmentManager, "task_picker")
        }
    }
}

/** Fills the DatePicker content: month header, week row, 6-week grid of 42dp tiles. */
private class DateGrid(
    private val b: PickerTaskDateBinding,
    selected: LocalDate?,
    private val allowNone: Boolean,
    private val latest: LocalDate?,
    private val onConfirm: (LocalDate?) -> Unit,
) {
    private val ctx = b.root.context
    private var picked: LocalDate? = selected
    private var month: YearMonth = YearMonth.from(selected ?: LocalDate.now())

    init {
        DayOfWeek.entries.forEach { day ->
            b.dateWeek.addView(TextView(ctx).apply {
                setTextAppearance(R.style.TextAppearance_Tailly_BodySm)
                setTextColor(ContextCompat.getColor(ctx, R.color.text_tertiary))
                gravity = Gravity.CENTER
                maxLines = 1
                text = day.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        b.datePrev.setOnClickListener { month = month.minusMonths(1); draw() }
        b.dateNext.setOnClickListener { month = month.plusMonths(1); draw() }
        b.dateConfirm.setOnClickListener { onConfirm(picked) }
        draw()
    }

    private fun draw() {
        b.dateMonthText.text = month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        b.dateYearText.text = month.year.toString()
        b.dateDays.removeAllViews()
        val first = month.atDay(1)
        var day = first.minusDays((first.dayOfWeek.value - 1).toLong())
        val last = month.atEndOfMonth()
        var row = 0
        while (row == 0 || !day.isAfter(last)) {
            val line = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            repeat(7) {
                line.addView(tile(day), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                day = day.plusDays(1)
            }
            b.dateDays.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { if (row > 0) topMargin = ctx.dp(8) })
            row++
        }
    }

    /** _DatePicker/Day: 50 wide cell, 4 side padding, 42 tile. Other months are text/disabled. */
    private fun tile(date: LocalDate): View {
        val inMonth = YearMonth.from(date) == month
        val isPicked = date == picked
        val tooLate = latest != null && date.isAfter(latest)
        val cell = FrameLayout(ctx)
        val text = TextView(ctx).apply {
            setTextAppearance(R.style.TextAppearance_Tailly_ButtonMd)
            setTextColor(ContextCompat.getColor(ctx, if ((inMonth || isPicked) && !tooLate) R.color.text_primary else R.color.tasks_text_disabled))
            gravity = Gravity.CENTER
            maxLines = 1
            text = date.dayOfMonth.toString()
            minWidth = ctx.dp(42)
            minHeight = ctx.dp(42)
            setBackgroundResource(if (isPicked) R.drawable.tasks_bg_day_selected else R.drawable.tasks_bg_day)
            setOnClickListener {
                if (tooLate) return@setOnClickListener
                picked = if (isPicked && allowNone) null else date
                if (!inMonth) month = YearMonth.from(date)
                draw()
            }
        }
        cell.addView(text, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        return cell
    }
}
