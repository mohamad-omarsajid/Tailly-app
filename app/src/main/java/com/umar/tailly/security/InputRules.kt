package com.umar.tailly.security

/**
 * Checks for what the user types on the login screens.
 * Plain Kotlin (no Android classes), so unit tests can run them on the computer.
 */
object InputRules {

    const val PIN_LENGTH = 4
    const val NAME_MAX_LENGTH = 40

    fun isValidName(name: String): Boolean = name.trim().length in 1..NAME_MAX_LENGTH

    /**
     * A simple shape check: something@something.something, no spaces.
     * It can't tell whether the address really exists. We never send email, so that's fine.
     */
    fun isValidEmail(email: String): Boolean =
        Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$").matches(email.trim())

    fun isValidPin(pin: String): Boolean = pin.length == PIN_LENGTH && pin.all { it.isDigit() }
}
