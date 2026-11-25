package com.umar.tailly.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests run on the computer (no phone needed): ./gradlew testDebugUnitTest
 * Each test sets up a situation, runs the code, and checks the answer.
 */
class SecurityRulesTest {

    // ---------- PinHasher ----------

    @Test
    fun correctPinVerifies() {
        val salt = PinHasher.newSalt()
        val hash = PinHasher.hash("4821", salt)
        assertTrue(PinHasher.verify("4821", salt, hash))
    }

    @Test
    fun wrongPinFails() {
        val salt = PinHasher.newSalt()
        val hash = PinHasher.hash("4821", salt)
        assertFalse(PinHasher.verify("4822", salt, hash))
        assertFalse(PinHasher.verify("", salt, hash))
    }

    @Test
    fun samePinWithDifferentSaltsGivesDifferentHashes() {
        val first = PinHasher.hash("1234", PinHasher.newSalt())
        val second = PinHasher.hash("1234", PinHasher.newSalt())
        assertNotEquals(first, second)
    }

    @Test
    fun hashNeverContainsThePin() {
        val hash = PinHasher.hash("1234", PinHasher.newSalt())
        assertFalse(hash.contains("1234"))
    }

    // ---------- PinAttemptPolicy ----------

    @Test
    fun firstFourWrongTriesHaveNoWait() {
        for (failed in 0..4) assertEquals(0L, PinAttemptPolicy.waitMillis(failed))
    }

    @Test
    fun waitStartsAt30SecondsAndDoubles() {
        assertEquals(30_000L, PinAttemptPolicy.waitMillis(5))
        assertEquals(60_000L, PinAttemptPolicy.waitMillis(6))
        assertEquals(120_000L, PinAttemptPolicy.waitMillis(7))
        assertEquals(480_000L, PinAttemptPolicy.waitMillis(9))
    }

    @Test
    fun waitNeverExceeds15Minutes() {
        assertEquals(900_000L, PinAttemptPolicy.waitMillis(10))
        assertEquals(900_000L, PinAttemptPolicy.waitMillis(1_000))
    }

    @Test
    fun attemptsLeftCountsDownToZero() {
        assertEquals(5, PinAttemptPolicy.attemptsLeft(0))
        assertEquals(1, PinAttemptPolicy.attemptsLeft(4))
        assertEquals(0, PinAttemptPolicy.attemptsLeft(9))
    }

    // ---------- InputRules ----------

    @Test
    fun validEmails() {
        assertTrue(InputRules.isValidEmail("umar@gmail.com"))
        assertTrue(InputRules.isValidEmail("  sajid.u@ibhc.ai  ")) // spaces around are trimmed
    }

    @Test
    fun invalidEmails() {
        assertFalse(InputRules.isValidEmail(""))
        assertFalse(InputRules.isValidEmail("umar"))
        assertFalse(InputRules.isValidEmail("umar@gmail"))
        assertFalse(InputRules.isValidEmail("umar @gmail.com"))
        assertFalse(InputRules.isValidEmail("@gmail.com"))
    }

    @Test
    fun nameRules() {
        assertTrue(InputRules.isValidName("Umar"))
        assertFalse(InputRules.isValidName("   "))
        assertFalse(InputRules.isValidName("x".repeat(41)))
    }

    @Test
    fun pinRules() {
        assertTrue(InputRules.isValidPin("0007"))
        assertFalse(InputRules.isValidPin("123"))
        assertFalse(InputRules.isValidPin("12a4"))
    }

    // ---------- The wrong-PIN wait can't be skipped ----------

    private val minute = 60_000L

    @Test
    fun theWaitRunsDownAsTimePasses() {
        // 15 minute wait that started when the phone had been on for 100 minutes
        assertEquals(15 * minute, PinAttemptPolicy.remainingWaitMillis(15 * minute, startedElapsed = 100 * minute, nowElapsed = 100 * minute))
        assertEquals(5 * minute, PinAttemptPolicy.remainingWaitMillis(15 * minute, startedElapsed = 100 * minute, nowElapsed = 110 * minute))
        assertEquals(0L, PinAttemptPolicy.remainingWaitMillis(15 * minute, startedElapsed = 100 * minute, nowElapsed = 115 * minute))
        assertEquals(0L, PinAttemptPolicy.remainingWaitMillis(15 * minute, startedElapsed = 100 * minute, nowElapsed = 999 * minute))
    }

    @Test
    fun restartingThePhoneStartsTheWaitAgain() {
        // After a restart the "time since switched on" counter is back near zero: less than when the wait began
        assertEquals(15 * minute, PinAttemptPolicy.remainingWaitMillis(15 * minute, startedElapsed = 100 * minute, nowElapsed = 1 * minute))
    }

    @Test
    fun noWaitMeansNoWait() {
        assertEquals(0L, PinAttemptPolicy.remainingWaitMillis(0, startedElapsed = 100 * minute, nowElapsed = 1 * minute))
    }
}
