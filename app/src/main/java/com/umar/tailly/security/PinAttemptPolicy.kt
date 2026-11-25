package com.umar.tailly.security

/**
 * Rules for wrong PIN attempts.
 *
 * A 4-digit PIN has only 10,000 possibilities, so without a limit someone could try them all.
 * - The first 4 wrong tries are free.
 * - The 5th wrong try starts a 30 second wait.
 * - Each wrong try after that doubles the wait: 1 min, 2 min, 4 min, 8 min, then 15 min max.
 * A correct PIN resets the count.
 */
object PinAttemptPolicy {

    const val FREE_ATTEMPTS = 5
    private const val FIRST_WAIT_SECONDS = 30L
    private const val MAX_WAIT_SECONDS = 15 * 60L

    /** How long to wait after [failedAttempts] wrong tries in a row. 0 = no wait. */
    fun waitMillis(failedAttempts: Int): Long {
        if (failedAttempts < FREE_ATTEMPTS) return 0
        val doublings = (failedAttempts - FREE_ATTEMPTS).coerceAtMost(10) // cap so the number can't overflow
        val seconds = FIRST_WAIT_SECONDS shl doublings                    // 30, 60, 120, 240...
        return seconds.coerceAtMost(MAX_WAIT_SECONDS) * 1000
    }

    /**
     * How much of a wait is still left, in milliseconds. 0 = you may try again.
     *
     * Both times come from the phone's "time since it was switched on" counter (SystemClock.elapsedRealtime),
     * NOT the clock on the status bar. That clock can be changed in Settings; if the wait used it, moving it
     * forward 15 minutes would skip the wait. The switched-on counter only ever moves forward on its own.
     *
     * It does start again from zero when the phone restarts. Then [nowElapsed] is smaller than
     * [startedElapsed], and the whole wait starts over: restarting the phone must not be a shortcut either.
     */
    fun remainingWaitMillis(waitMillis: Long, startedElapsed: Long, nowElapsed: Long): Long {
        if (waitMillis <= 0) return 0
        if (nowElapsed < startedElapsed) return waitMillis
        return (waitMillis - (nowElapsed - startedElapsed)).coerceAtLeast(0)
    }

    /** Wrong tries left before the first wait. */
    fun attemptsLeft(failedAttempts: Int): Int = (FREE_ATTEMPTS - failedAttempts).coerceAtLeast(0)
}
