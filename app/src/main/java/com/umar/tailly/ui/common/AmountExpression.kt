package com.umar.tailly.ui.common

import com.umar.tailly.data.money.EntryRules
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * What's typed on the AmountKeypad: digits, one "." per number, and + − × ÷ for quick sums
 * ("300 + 150" → 450). Plain Kotlin so unit tests can check it.
 *
 * Results are in PAISA. Rules: at most 2 decimals per number, numbers up to [MAX_WHOLE_DIGITS] digits,
 * × and ÷ before + and − like a calculator, ÷ 0 gives no result.
 *
 * The sums are done with BigDecimal, never Double. A Double can't hold 0.1 exactly, so
 * 0.1 + 0.2 comes out as 0.30000000000000004. BigDecimal keeps every digit as typed, and money
 * is only rounded once, at the very end, to whole paisa.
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
        if (last.substringBefore('.').length >= MAX_WHOLE_DIGITS && '.' !in last) return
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
        val paisa = exactPaisa() ?: return null
        if (paisa > EntryRules.MAX_AMOUNT_PAISA) return null
        return if (paisa < 0 || (paisa == 0L && !allowZero)) null else paisa
    }

    /**
     * True when what's typed adds up to more than the app allows (Rs 10 crore). The screen says so,
     * instead of leaving Save greyed out with no reason.
     */
    val isTooLarge: Boolean get() = (exactPaisa() ?: 0L) > EntryRules.MAX_AMOUNT_PAISA

    /** What the tokens add up to, in paisa, with no limit applied. null when there is nothing to add up. */
    private fun exactPaisa(): Long? {
        val parts = tokens.toMutableList()
        if (parts.isEmpty()) return null
        if (parts.last() in OPERATORS) parts.removeAt(parts.lastIndex)
        if (parts.isEmpty()) return null
        // × and ÷ first, like a calculator
        val values = mutableListOf(number(parts[0]) ?: return null)
        val ops = mutableListOf<String>()
        var i = 1
        while (i < parts.size) {
            val op = parts[i]
            val n = number(parts[i + 1]) ?: return null
            when (op) {
                "×" -> values[values.lastIndex] = values.last().multiply(n)
                "÷" -> {
                    if (n.signum() == 0) return null
                    // Dividing can go on forever (10 ÷ 3): keep plenty of digits, round to paisa at the end
                    values[values.lastIndex] = values.last().divide(n, DIVIDE_SCALE, RoundingMode.HALF_UP)
                }
                else -> { ops += op; values += n }
            }
            i += 2
        }
        var total = values[0]
        ops.forEachIndexed { k, op -> total = if (op == "+") total.add(values[k + 1]) else total.subtract(values[k + 1]) }
        val paisa = total.movePointRight(2).setScale(0, RoundingMode.HALF_UP)
        // Far beyond anything real (99999999 × 99999999 × ...): still "too large", never a crash
        return if (paisa.abs() > TOO_BIG_TO_COUNT) Long.MAX_VALUE else paisa.toLong()
    }

    /** "150." and "150.5" are numbers too. */
    private fun number(token: String): BigDecimal? = token.removeSuffix(".").toBigDecimalOrNull()

    companion object {
        val OPERATORS = setOf("+", "−", "×", "÷")

        /** Rs 10 crore is 9 digits (100000000), so a 10th digit could never be saved. */
        const val MAX_WHOLE_DIGITS = 9

        private const val DIVIDE_SCALE = 10
        private val TOO_BIG_TO_COUNT = BigDecimal(Long.MAX_VALUE / 2)

        /** 45000 paisa → "450", 15050 → "150.5". For putting an amount back in the keypad. */
        fun plain(paisa: Long): String {
            val rupees = paisa / 100; val rest = paisa % 100
            return if (rest == 0L) rupees.toString() else "$rupees.${rest.toString().padStart(2, '0').trimEnd('0')}"
        }
    }
}
