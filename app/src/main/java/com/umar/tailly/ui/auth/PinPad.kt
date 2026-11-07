package com.umar.tailly.ui.auth

import android.animation.ObjectAnimator
import android.view.View
import com.umar.tailly.R
import com.umar.tailly.databinding.ViewPinEntryBinding
import com.umar.tailly.security.InputRules

/**
 * The logic behind res/layout/view_pin_entry.xml: collects digits, fills the dots,
 * and calls [onPinEntered] when all 4 digits are in.
 *
 * It's a plain class (not an Activity or Fragment), so both the Create PIN screen and the
 * Lock screen can use it. Write once, use twice.
 */
class PinPad(
    private val binding: ViewPinEntryBinding,
    private val onPinEntered: (String) -> Unit,
) {
    private val digits = StringBuilder()
    private val dots = listOf(binding.dot1, binding.dot2, binding.dot3, binding.dot4)
    private val numberKeys = listOf(
        binding.key0, binding.key1, binding.key2, binding.key3, binding.key4,
        binding.key5, binding.key6, binding.key7, binding.key8, binding.key9,
    )

    /**
     * false = keys are disabled (while checking a PIN, or during a wrong-PIN wait).
     * Disabled buttons look faded automatically, and screen readers announce them as disabled.
     * The message above stays at full strength, because that's what the user needs to read.
     */
    var isEnabled = true
        set(value) {
            field = value
            (numberKeys + binding.keyDelete + binding.keyFingerprint).forEach { it.isEnabled = value }
        }

    init {
        // The key at position 0 types "0", position 1 types "1", and so on
        numberKeys.forEachIndexed { number, key ->
            key.setOnClickListener { addDigit(number) }
        }
        binding.keyDelete.setOnClickListener { removeDigit() }
        updateDots()
    }

    /** Shows the fingerprint key (bottom-left) and runs [onClick] when it's tapped. */
    fun showFingerprintKey(onClick: () -> Unit) {
        binding.keyFingerprint.visibility = View.VISIBLE
        binding.keyFingerprint.setOnClickListener { onClick() }
    }

    fun clear() {
        digits.clear()
        updateDots()
    }

    /** Shows a red message under the dots. Pass null to hide it. */
    fun showMessage(message: CharSequence?, shake: Boolean = false) {
        binding.pinMessage.text = message
        if (shake) shakeDots()
    }

    private fun addDigit(number: Int) {
        if (!isEnabled || digits.length == InputRules.PIN_LENGTH) return
        digits.append(number)
        updateDots()
        if (digits.length == InputRules.PIN_LENGTH) {
            onPinEntered(digits.toString())
        }
    }

    private fun removeDigit() {
        if (!isEnabled || digits.isEmpty()) return
        digits.deleteCharAt(digits.length - 1)
        updateDots()
    }

    private fun updateDots() {
        // A dot is "activated" (filled) if a digit exists at its position. See drawable/bg_pin_dot.xml
        dots.forEachIndexed { index, dot -> dot.isActivated = index < digits.length }
        val context = binding.root.context
        binding.pinDots.contentDescription =
            context.getString(R.string.pin_progress, digits.length, InputRules.PIN_LENGTH)
    }

    /** Quick left-right wiggle: the universal "that was wrong" signal. */
    private fun shakeDots() {
        val distance = 12 * binding.root.resources.displayMetrics.density
        ObjectAnimator.ofFloat(binding.pinDots, View.TRANSLATION_X, 0f, -distance, distance, -distance, distance, 0f)
            .setDuration(350)
            .start()
    }
}
