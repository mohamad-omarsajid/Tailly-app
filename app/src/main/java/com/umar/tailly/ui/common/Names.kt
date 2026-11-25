package com.umar.tailly.ui.common

/** How rows shorten people's and accounts' names. */
object Names {

    /** First word of a name: "Ali Raza" → "Ali", "Meezan Bank" → "Meezan". */
    fun firstWord(name: String): String = name.trim().substringBefore(' ')

    /** "Ali Raza" → "AR", "Sara" → "SA", blank → "?". */
    fun initials(name: String): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return when {
            parts.isEmpty() -> "?"
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> (parts[0].take(1) + parts[1].take(1)).uppercase()
        }
    }
}
