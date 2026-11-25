package com.umar.tailly.ui.auth

import com.umar.tailly.ui.common.dpF
import android.animation.ObjectAnimator
import android.view.HapticFeedbackConstants
import android.view.View
import com.umar.tailly.R
import com.umar.tailly.databinding.AuthPinDotsBinding
import com.umar.tailly.databinding.ViewPinEntryBinding
import com.umar.tailly.security.InputRules

/**
 * The logic behind PinDots (auth_pin_dots.xml) + PinPad (view_pin_entry.xml): collects digits,
 * fills the dots, and calls [onPinEntered] when all 4 digits are in.
 *
 * A plain class (not an Activity), so the Lock screen and App lock setup / reset can share it.
 */
class PinPad(
    private val dotsBinding: AuthPinDotsBinding,
    private val keys: ViewPinEntryBinding,
    private val onPinEntered: (String) -> Unit,
) {
    private val digits = StringBuilder()
    private val dots = listOf(dotsBinding.dot1, dotsBinding.dot2, dotsBinding.dot3, dotsBinding.dot4)
    private val numberKeys = listOf(
        keys.key0, keys.key1, keys.key2, keys.key3, keys.key4,
        keys.key5, keys.key6, keys.key7, keys.key8, keys.key9,
    )
    private val allKeys: List<View> get() = numberKeys + keys.keyDelete + keys.keyFingerprint

    /** Error look: all four dots soft red after a wrong PIN, until the next digit is typed. */
    var isError = false
        set(value) { field = value; updateDots() }

    /**
     * false = Locked (wrong-PIN wait, or while a PIN is being checked).
     * Figma PinPad "Locked" dims every key to 35%.
     */
    var isEnabled = true
        set(value) {
            field = value
            allKeys.forEach { it.isEnabled = value }
        }

    /** Locked look (35% keys) without changing [isEnabled] semantics for quick checks. */
    fun setLocked(locked: Boolean) {
        isEnabled = !locked
        allKeys.forEach { it.alpha = if (locked) 0.35f else 1f }
    }

    init {
        // The key at position 0 types "0", position 1 types "1", and so on
        numberKeys.forEachIndexed { number, key ->
            key.setOnClickListener { tap(it); addDigit(number) }
        }
        keys.keyDelete.setOnClickListener { tap(it); removeDigit() }
        keys.keyDelete.setOnLongClickListener { clear(); true }
        updateDots()
    }

    /** Shows the fingerprint key (bottom-left) and runs [onClick] when it's tapped. */
    fun showFingerprintKey(onClick: () -> Unit) {
        keys.keyFingerprint.visibility = View.VISIBLE
        keys.keyFingerprint.setOnClickListener { onClick() }
    }

    fun clear() {
        digits.clear()
        updateDots()
    }

    private fun addDigit(number: Int) {
        if (!isEnabled || digits.length == InputRules.PIN_LENGTH) return
        if (isError) { isError = false; digits.clear() }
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
        dots.forEachIndexed { index, dot ->
            dot.isSelected = isError
            dot.isActivated = index < digits.length
        }
        val context = dotsBinding.root.context
        dotsBinding.root.contentDescription =
            context.getString(R.string.auth_pin_progress, digits.length, InputRules.PIN_LENGTH)
    }

    /** Wrong PIN: red dots and a quick left-right wiggle. */
    fun showError() {
        digits.clear()
        isError = true
        val distance = dotsBinding.root.dpF(12f)
        ObjectAnimator.ofFloat(dotsBinding.root, View.TRANSLATION_X, 0f, -distance, distance, -distance, distance, 0f)
            .setDuration(350)
            .start()
        dotsBinding.root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun tap(v: View) = v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
}
