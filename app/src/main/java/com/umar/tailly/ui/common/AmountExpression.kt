package com.umar.tailly.ui.common

import kotlin.math.roundToLong

/**
 * What's typed on the AmountKeypad: digits, one "." per number, and + − × ÷ for quick sums
 * ("300 + 150" → 450). Plain Kotlin so unit tests can check it.
 *
 * Results are in PAISA. Rules: at most 2 decimals per number, numbers up to 10 digits,
 * × and ÷ before + and − like a calculator, ÷ 0 gives no result.
 */
class AmountExpression(initialPaisa: Long? = null, private val allowZero: Boolean = false) {

    /** The tokens as typed, e.g. ["300", "+", "150"]. */
    private val tokens = mutableListOf<String>()

    init {
        if (initialPaisa != null && initialPaisa > 0) tokens += plain(initialPaisa)
    }

    val text: String get() = tokens.joinToString(" ")

    /** True when there is an operator, so the screen shows the sum line above the result. */
    val isSum: Boolean get() = tokens.any { it in OPERATORS }

    fun digit(d: Char) {
        val last = tokens.lastOrNull()
        if (last == null || last in OPERATORS) { tokens += if (d == '.') "0." else d.toString(); return }
        if (d == '.') { if ('.' !in last) tokens[tokens.lastIndex] = "$last."; return }
        val decimals = last.substringAfter('.', "")
        if ('.' in last && decimals.length >= 2) return
        if (last.substringBefore('.').length >= 10 && '.' !in last) return
        tokens[tokens.lastIndex] = if (last == "0") d.toString() else last + d
    }

    fun operator(op: String) {
        require(op in OPERATORS)
        val last = tokens.lastOrNull() ?: return
        if (last in OPERATORS) tokens[tokens.lastIndex] = op else tokens += op
    }

    fun backspace() {
        val last = tokens.lastOrNull() ?: return
        if (last.length <= 1 || last in OPERATORS) tokens.removeAt(tokens.lastIndex)
        else tokens[tokens.lastIndex] = last.dropLast(1)
    }

    fun clear() = tokens.clear()

    fun set(paisa: Long?) { tokens.clear(); if (paisa != null && paisa > 0) tokens += plain(paisa) }

    /** The result in paisa, or null if nothing (or nothing valid) is typed. Never negative. */
    fun resultPaisa(): Long? {
        val parts = tokens.toMutableList()
        if (parts.isEmpty()) return null
        if (parts.last() in OPERATORS) parts.removeAt(parts.lastIndex)
        if (parts.isEmpty()) return null
        // × and ÷ first
        val values = mutableListOf(parts[0].toDoubleOrNull() ?: return null)
        val ops = mutableListOf<String>()
        var i = 1
        while (i < parts.size) {
            val op = parts[i]; val n = parts[i + 1].toDoubleOrNull() ?: return null
            when (op) {
                "×" -> values[values.lastIndex] = values.last() * n
                "÷" -> { if (n == 0.0) return null; values[values.lastIndex] = values.last() / n }
                else -> { ops += op; values += n }
            }
            i += 2
        }
        var total = values[0]
        ops.forEachIndexed { k, op -> total = if (op == "+") total + values[k + 1] else total - values[k + 1] }
        // Over the limit (Rs 10 crore) is almost surely a typo, and it would overflow totals: not an amount
        if (total.isNaN() || total * 100 > com.umar.tailly.data.money.EntryRules.MAX_AMOUNT_PAISA) return null
        val paisa = (total * 100).roundToLong()
        return if (paisa < 0 || (paisa == 0L && !allowZero)) null else paisa
    }

    companion object {
        val OPERATORS = setOf("+", "−", "×", "÷")

        /** 45000 paisa → "450", 15050 → "150.5". For putting an amount back in the keypad. */
        fun plain(paisa: Long): String {
            val rupees = paisa / 100; val rest = paisa % 100
            return if (rest == 0L) rupees.toString() else "$rupees.${rest.toString().padStart(2, '0').trimEnd('0')}"
        }
    }
}
