package com.umar.tailly.ui.common

import com.umar.tailly.R
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.core.view.isVisible
import com.umar.tailly.databinding.ViewAmountDisplayBinding
import com.umar.tailly.databinding.ViewAmountKeypadBinding
import com.umar.tailly.databinding.ViewKeypadFieldBinding

/**
 * Wires a Figma AmountKeypad (view_amount_keypad.xml) to an AmountDisplay (view_amount_display.xml).
 *
 * Usage (inside a sheet or screen that <include>s both layouts):
 *
 *   val pad = AmountKeypad(binding.keypad, binding.amount, initialPaisa = null) { paisa -> ... }
 *   pad.field(0, "Account", "Cash") { openAccountPicker() }
 *   pad.setSave("Save expense") { save(pad.paisa!!) }
 *   pad.helper = "From Cash · PKR 3,650 left after this"
 *
 * Save is disabled while there is no amount ("No amount yet" state).
 */
class AmountKeypad(
    private val keypad: ViewAmountKeypadBinding,
    private val display: ViewAmountDisplayBinding,
    initialPaisa: Long? = null,
    /** Balances (balance check, opening balance) may be 0; entries may not. */
    allowZero: Boolean = false,
    private val onChange: (Long?) -> Unit = {},
) {
    private val expression = AmountExpression(initialPaisa, allowZero)
    private var onSave: (() -> Unit)? = null

    val paisa: Long? get() = expression.resultPaisa()?.let { if (negative) -it else it }

    /** What's typed is over the app's limit: the screen should say so (see AmountExpression.isTooLarge). */
    val isTooLarge: Boolean get() = expression.isTooLarge

    /**
     * Opt-in (balance check only): the typed amount is below zero, so [paisa] and onChange get the
     * negated value and the display shows a minus. Off by default; other keypads never set it.
     */
    var negative: Boolean = false
        set(value) { field = value; refresh() }

    var helper: CharSequence?
        get() = display.amountHelper.text
        set(value) { display.amountHelper.text = value; display.amountHelper.isVisible = !value.isNullOrEmpty() }

    /** Currency code shown before the amount ("PKR"). */
    var currency: CharSequence
        get() = display.amountCurrency.text
        set(value) { display.amountCurrency.text = value }

    private val fields: List<ViewKeypadFieldBinding> = listOf(keypad.field1, keypad.field2, keypad.field3, keypad.field4)

    init {
        val digits = listOf(keypad.key0 to '0', keypad.key1 to '1', keypad.key2 to '2', keypad.key3 to '3', keypad.key4 to '4',
            keypad.key5 to '5', keypad.key6 to '6', keypad.key7 to '7', keypad.key8 to '8', keypad.key9 to '9', keypad.keyDot to '.')
        digits.forEach { (view, d) -> view.setOnClickListener { tap(it); expression.digit(d); refresh() } }
        listOf(keypad.opPlus to "+", keypad.opMinus to "−", keypad.opTimes to "×", keypad.opDivide to "÷")
            .forEach { (view, op) -> view.setOnClickListener { tap(it); expression.operator(op); refresh() } }
        keypad.keyBackspace.setOnClickListener { tap(it); expression.backspace(); refresh() }
        keypad.keyBackspace.setOnLongClickListener { expression.clear(); refresh(); true }
        keypad.save.setOnClickListener { if (paisa != null) onSave?.invoke() }
        refresh()
    }

    /** Side column key [index] 0..3: label over value; tap opens a picker. Hide with label = null. */
    fun field(index: Int, label: String?, value: String?, onClick: (() -> Unit)? = null) {
        val f = fields[index]
        f.root.visibility = if (label == null) View.INVISIBLE else View.VISIBLE
        f.fieldLabel.text = label
        f.fieldValue.text = value
        f.root.setOnClickListener(onClick?.let { c -> View.OnClickListener { c() } })
    }

    fun setSave(label: CharSequence, onClick: () -> Unit) {
        keypad.save.text = label
        onSave = onClick
    }

    fun setAmount(paisa: Long?) { expression.set(paisa); refresh() }

    /** Re-check Save (e.g. when another required field like a person is still missing). */
    fun setSaveEnabled(extraCondition: Boolean) { keypad.save.isEnabled = paisa != null && extraCondition }

    private fun refresh() {
        val result = paisa
        display.amountExpression.isVisible = expression.isSum
        display.amountExpression.text = expression.text
        val shown = when {
            expression.text.isEmpty() -> "0"
            expression.isSum -> expression.resultPaisa()?.let { MoneyFormat.amount(it) } ?: "0"
            else -> expression.text.let { t -> formatTyped(t) }
        }
        val newText = if (negative) "−$shown" else shown
        val changed = display.amountValue.text.toString() != newText
        display.amountValue.text = newText
        // Each key press: the number gives a tiny pulse (3%), so typing feels answered
        if (changed && display.amountValue.isLaidOut) {
            val v = display.amountValue
            v.animate().cancel()
            v.pivotX = v.width / 2f
            v.pivotY = v.height.toFloat()
            v.scaleX = 1.03f
            v.scaleY = 1.03f
            v.animate().scaleX(1f).scaleY(1f).setDuration(Motion.duration(v, R.integer.motion_short)).setInterpolator(Motion.enter).start()
        }
        val wasReady = keypad.save.isEnabled
        keypad.save.isEnabled = result != null
        // Save just became usable (a valid amount): it gives a small "ready" pop
        if (!wasReady && keypad.save.isEnabled && keypad.save.isLaidOut) keypad.save.readyPop(0.96f)
        onChange(result)
    }

    /** "12000.5" → "12,000.5" while typing (keeps a trailing "." visible). */
    private fun formatTyped(t: String): String {
        val whole = t.substringBefore('.')
        val grouped = whole.toLongOrNull()?.let { "%,d".format(java.util.Locale.ENGLISH, it) } ?: whole
        return if ('.' in t) grouped + "." + t.substringAfter('.') else grouped
    }

    private fun tap(v: View) = v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
}
