package com.umar.tailly.data.profile

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.umar.tailly.security.PinAttemptPolicy
import com.umar.tailly.security.PinHasher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** The person using the app. Only one profile per phone. */
data class Profile(
    val name: String,
    val email: String,
    val fingerprintEnabled: Boolean,
)

/** What happened when the user typed a PIN on the lock screen. */
sealed interface PinCheckResult {
    data object Correct : PinCheckResult
    data class Wrong(val attemptsLeft: Int) : PinCheckResult
    data class MustWait(val untilMillis: Long) : PinCheckResult
}

// One DataStore file per app, created the first time it's used.
private val Context.profileDataStore by preferencesDataStore(name = "profile")

/**
 * Saves and reads the profile using DataStore.
 *
 * DataStore = a small key-value file in the app's private storage (other apps can't read it).
 * Good for a handful of settings. Lists of transactions go in the Room database instead (Phase 3).
 *
 * All functions are "suspend": they run off the main thread so the screen never freezes.
 */
class ProfileStore(context: Context) {

    private val dataStore = context.applicationContext.profileDataStore

    // The names of the saved values
    private object Keys {
        val NAME = stringPreferencesKey("name")
        val EMAIL = stringPreferencesKey("email")
        val PIN_HASH = stringPreferencesKey("pin_hash")
        val PIN_SALT = stringPreferencesKey("pin_salt")
        val FINGERPRINT = booleanPreferencesKey("fingerprint_enabled")
        val FAILED_ATTEMPTS = intPreferencesKey("failed_attempts")
        val WAIT_UNTIL = longPreferencesKey("wait_until_millis")
    }

    /** The saved profile, or null if nobody has set up the app yet. Updates live when it changes. */
    val profile: Flow<Profile?> = dataStore.data.map { saved ->
        val name = saved[Keys.NAME]
        val hasPin = saved[Keys.PIN_HASH] != null
        if (name == null || !hasPin) {
            null
        } else {
            Profile(
                name = name,
                email = saved[Keys.EMAIL].orEmpty(),
                fingerprintEnabled = saved[Keys.FINGERPRINT] ?: false,
            )
        }
    }

    /**
     * Saves the whole profile in ONE edit. DataStore writes an edit completely or not at all,
     * so a crash can never leave a profile without a PIN.
     */
    suspend fun createProfile(name: String, email: String, pin: String) {
        val salt = PinHasher.newSalt()
        val hash = PinHasher.hash(pin, salt)
        dataStore.edit { saved ->
            saved[Keys.NAME] = name.trim()
            saved[Keys.EMAIL] = email.trim()
            saved[Keys.PIN_SALT] = salt
            saved[Keys.PIN_HASH] = hash
            saved[Keys.FINGERPRINT] = false
            saved[Keys.FAILED_ATTEMPTS] = 0
            saved[Keys.WAIT_UNTIL] = 0L
        }
    }

    /** Used by "Forgot PIN" after the phone's screen lock has confirmed it's the owner. */
    suspend fun changePin(newPin: String) {
        val salt = PinHasher.newSalt()
        val hash = PinHasher.hash(newPin, salt)
        dataStore.edit { saved ->
            saved[Keys.PIN_SALT] = salt
            saved[Keys.PIN_HASH] = hash
            saved[Keys.FAILED_ATTEMPTS] = 0
            saved[Keys.WAIT_UNTIL] = 0L
        }
    }

    suspend fun setFingerprintEnabled(enabled: Boolean) {
        dataStore.edit { saved -> saved[Keys.FINGERPRINT] = enabled }
    }

    /**
     * Checks a PIN typed on the lock screen and updates the wrong-try counter.
     * The counter and wait time are SAVED, so closing and reopening the app doesn't reset them.
     */
    suspend fun checkPin(pin: String, now: Long = System.currentTimeMillis()): PinCheckResult {
        var result: PinCheckResult = PinCheckResult.Wrong(0)
        dataStore.edit { saved ->
            val waitUntil = saved[Keys.WAIT_UNTIL] ?: 0L
            if (now < waitUntil) {
                result = PinCheckResult.MustWait(waitUntil)
                return@edit
            }

            val salt = saved[Keys.PIN_SALT].orEmpty()
            val hash = saved[Keys.PIN_HASH].orEmpty()
            val isCorrect = salt.isNotEmpty() && hash.isNotEmpty() && PinHasher.verify(pin, salt, hash)
            if (isCorrect) {
                saved[Keys.FAILED_ATTEMPTS] = 0
                saved[Keys.WAIT_UNTIL] = 0L
                result = PinCheckResult.Correct
                return@edit
            }

            val failed = (saved[Keys.FAILED_ATTEMPTS] ?: 0) + 1
            val wait = PinAttemptPolicy.waitMillis(failed)
            saved[Keys.FAILED_ATTEMPTS] = failed
            if (wait > 0) {
                saved[Keys.WAIT_UNTIL] = now + wait
                result = PinCheckResult.MustWait(now + wait)
            } else {
                result = PinCheckResult.Wrong(PinAttemptPolicy.attemptsLeft(failed))
            }
        }
        return result
    }

    /** When the current wrong-PIN wait ends (0 = no wait). */
    suspend fun waitUntilMillis(): Long = dataStore.data.first()[Keys.WAIT_UNTIL] ?: 0L

    /** Fingerprint unlock worked: clear the wrong-PIN counter too. */
    suspend fun clearFailedAttempts() {
        dataStore.edit { saved ->
            saved[Keys.FAILED_ATTEMPTS] = 0
            saved[Keys.WAIT_UNTIL] = 0L
        }
    }
}
