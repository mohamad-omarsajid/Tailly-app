package com.umar.tailly.data.profile

import androidx.datastore.preferences.core.MutablePreferences
import android.os.SystemClock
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
import kotlinx.coroutines.flow.distinctUntilChanged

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
    /** Too many wrong tries: nothing is checked until [remainingMillis] have passed. */
    data class MustWait(val remainingMillis: Long) : PinCheckResult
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
        // The wrong-PIN wait: how long it is, and when it started on the phone's "time since switched on"
        // counter (see PinAttemptPolicy.remainingWaitMillis for why not the normal clock).
        val WAIT_MILLIS = longPreferencesKey("wait_millis")
        val WAIT_STARTED = longPreferencesKey("wait_started_elapsed")
        val SPENDING_LIMIT = longPreferencesKey("spending_limit_paisa")
        val CHECK_SNOOZED_UNTIL = longPreferencesKey("balance_check_snoozed_until_epoch_day")
    }

    /**
     * One value from the saved settings, sent again only when IT changes. DataStore re-sends every value on any
     * write; without this one tap on the eye made Home recalculate up to six times.
     */
    private inline fun <R> Flow<androidx.datastore.preferences.core.Preferences>.pick(
        crossinline value: (androidx.datastore.preferences.core.Preferences) -> R,
    ): Flow<R> = map { value(it) }.distinctUntilChanged()

    // ── App settings (Settings screens). Each has a Flow to read and a suspend fun to change. ──

    private fun <T> flag(key: androidx.datastore.preferences.core.Preferences.Key<T>, default: T): Flow<T> =
        dataStore.data.pick { it[key] ?: default }

    private suspend fun <T> put(key: androidx.datastore.preferences.core.Preferences.Key<T>, value: T?) {
        dataStore.edit { if (value == null) it.remove(key) else it[key] = value }
    }

    private object SettingKeys {
        val CURRENCY = stringPreferencesKey("currency_code")
        val AMOUNTS_HIDDEN = booleanPreferencesKey("amounts_hidden")
        val APP_LOCK = booleanPreferencesKey("app_lock_enabled")
        val HOLD_BACK_MUST_PAYS = booleanPreferencesKey("hold_back_must_pays")
        val NOTIFY_REMINDERS = booleanPreferencesKey("notify_task_debt_reminders")
        val NOTIFY_MONEY_TASKS = booleanPreferencesKey("notify_money_task_due")
        val NOTIFY_BALANCE_CHECK = booleanPreferencesKey("notify_balance_check_day")
        val NIGHT_REMINDER = booleanPreferencesKey("night_reminder_enabled")
        /** The old single reminder time. Only read, as the starting point for [NIGHT_REMINDER_TIMES]. */
        val NIGHT_REMINDER_MINUTES = intPreferencesKey("night_reminder_minutes")
        /** Every daily reminder time, as "780,1290" (DailyTimes.encode). */
        val NIGHT_REMINDER_TIMES = stringPreferencesKey("night_reminder_times")
        /** Balance check schedule: 1..28 = that day each month; 0 = off. */
        val CHECK_DAY = intPreferencesKey("balance_check_day_of_month")
        val LAST_BACKUP_MILLIS = longPreferencesKey("last_backup_millis")
        val LAST_BACKUP_PLACE = stringPreferencesKey("last_backup_place")
        val BACKUP_FOLDER = stringPreferencesKey("backup_folder_uri")
        val AUTO_BACKUP = booleanPreferencesKey("auto_backup_enabled")
        val LAST_AUTO_BACKUP_DAY = longPreferencesKey("last_auto_backup_day")
        val AVATAR_URI = stringPreferencesKey("avatar_uri")
    }

    /** "PKR", "USD"... Only the symbol changes; amounts are never converted. */
    val currency: Flow<String> = flag(SettingKeys.CURRENCY, "PKR")
    suspend fun setCurrency(code: String) = put(SettingKeys.CURRENCY, code)

    /** Home's eye button. Remembered across launches. */
    val amountsHidden: Flow<Boolean> = flag(SettingKeys.AMOUNTS_HIDDEN, true)
    suspend fun setAmountsHidden(hidden: Boolean) = put(SettingKeys.AMOUNTS_HIDDEN, hidden)

    /** App lock (PIN / fingerprint on open). Optional in the redesign. */
    val appLockEnabled: Flow<Boolean> = dataStore.data.pick { it[SettingKeys.APP_LOCK] ?: (it[Keys.PIN_HASH] != null) }
    suspend fun setAppLockEnabled(on: Boolean) = put(SettingKeys.APP_LOCK, on)

    /** Settings · Spending room: subtract unpaid must-pays from "Left this month". */
    val holdBackMustPays: Flow<Boolean> = flag(SettingKeys.HOLD_BACK_MUST_PAYS, true)
    suspend fun setHoldBackMustPays(on: Boolean) = put(SettingKeys.HOLD_BACK_MUST_PAYS, on)

    val notifyReminders: Flow<Boolean> = flag(SettingKeys.NOTIFY_REMINDERS, true)
    suspend fun setNotifyReminders(on: Boolean) = put(SettingKeys.NOTIFY_REMINDERS, on)
    val notifyMoneyTasks: Flow<Boolean> = flag(SettingKeys.NOTIFY_MONEY_TASKS, true)
    suspend fun setNotifyMoneyTasks(on: Boolean) = put(SettingKeys.NOTIFY_MONEY_TASKS, on)
    val notifyBalanceCheck: Flow<Boolean> = flag(SettingKeys.NOTIFY_BALANCE_CHECK, true)
    suspend fun setNotifyBalanceCheck(on: Boolean) = put(SettingKeys.NOTIFY_BALANCE_CHECK, on)
    val nightReminder: Flow<Boolean> = flag(SettingKeys.NIGHT_REMINDER, true)
    suspend fun setNightReminder(on: Boolean) = put(SettingKeys.NIGHT_REMINDER, on)
    /**
     * The times of the daily "anything to log?" reminders, as minutes after midnight, earliest first
     * (see DailyTimes). There used to be exactly one: a phone that saved only that one keeps it.
     */
    val nightReminderTimes: Flow<List<Int>> = dataStore.data.pick { saved ->
        DailyTimes.decode(saved[SettingKeys.NIGHT_REMINDER_TIMES])
            ?: listOf(saved[SettingKeys.NIGHT_REMINDER_MINUTES] ?: DailyTimes.DEFAULT)
    }
    suspend fun setNightReminderTimes(times: List<Int>) = put(SettingKeys.NIGHT_REMINDER_TIMES, DailyTimes.encode(times))

    /** Balance check schedule, encoded by ui/balance/BalanceSchedule: 0 = off, 1..7 weekly on that weekday, 11..17 monthly (first such weekday), 21..27 both. Default weekly on Sunday. */
    val balanceCheckDay: Flow<Int> = flag(SettingKeys.CHECK_DAY, 7)
    suspend fun setBalanceCheckDay(day: Int) = put(SettingKeys.CHECK_DAY, day)

    val lastBackupMillis: Flow<Long?> = dataStore.data.pick { it[SettingKeys.LAST_BACKUP_MILLIS] }
    val lastBackupPlace: Flow<String?> = dataStore.data.pick { it[SettingKeys.LAST_BACKUP_PLACE] }
    /** The folder daily backups are saved in (a tree Uri as text), or null until the user picks one. */
    val backupFolder: Flow<String?> = dataStore.data.pick { it[SettingKeys.BACKUP_FOLDER] }
    suspend fun setBackupFolder(uri: String?) = put(SettingKeys.BACKUP_FOLDER, uri)

    /** "Back up every day". On by default; it only does anything once a folder is picked. */
    val autoBackup: Flow<Boolean> = flag(SettingKeys.AUTO_BACKUP, true)
    suspend fun setAutoBackup(on: Boolean) = put(SettingKeys.AUTO_BACKUP, on)

    /** The day of the last automatic backup (days since 1970), so it runs once a day and no more. */
    val lastAutoBackupDay: Flow<Long?> = dataStore.data.pick { it[SettingKeys.LAST_AUTO_BACKUP_DAY] }
    suspend fun setLastAutoBackupDay(epochDay: Long) = put(SettingKeys.LAST_AUTO_BACKUP_DAY, epochDay)

    suspend fun setLastBackup(millis: Long, place: String) {
        dataStore.edit { it[SettingKeys.LAST_BACKUP_MILLIS] = millis; it[SettingKeys.LAST_BACKUP_PLACE] = place }
    }

    /** Profile photo picked in Edit profile (content:// uri copied to app storage), null = default avatar. */
    val avatarUri: Flow<String?> = dataStore.data.pick { it[SettingKeys.AVATAR_URI] }
    suspend fun setAvatarUri(uri: String?) = put(SettingKeys.AVATAR_URI, uri)

    suspend fun setName(name: String) = dataStore.edit { it[Keys.NAME] = name.trim() }

    /** "Later" on the Balance check card hides it until the day after this one. */
    val balanceCheckSnoozedUntil: Flow<java.time.LocalDate?> =
        dataStore.data.pick { saved -> saved[Keys.CHECK_SNOOZED_UNTIL]?.let { java.time.LocalDate.ofEpochDay(it) } }

    suspend fun snoozeBalanceCheck(until: java.time.LocalDate) {
        dataStore.edit { it[Keys.CHECK_SNOOZED_UNTIL] = until.toEpochDay() }
    }

    /**
     * The monthly spending limit behind Home's "Spending room" (Settings · Spending room).
     * null = no limit set yet.
     */
    val spendingLimitPaisa: Flow<Long?> = dataStore.data.pick { it[Keys.SPENDING_LIMIT] }

    suspend fun setSpendingLimit(paisa: Long?) {
        dataStore.edit { saved ->
            if (paisa == null) saved.remove(Keys.SPENDING_LIMIT) else saved[Keys.SPENDING_LIMIT] = paisa
        }
    }

    /**
     * The saved profile, or null if nobody has set up the app yet. Updates live when it changes.
     * A profile exists as soon as a name is saved; a PIN is optional (App lock is set up later in Settings).
     */
    val profile: Flow<Profile?> = dataStore.data.pick { saved ->
        val name = saved[Keys.NAME]
        if (name == null) {
            null
        } else {
            Profile(
                name = name,
                email = saved[Keys.EMAIL].orEmpty(),
                fingerprintEnabled = saved[Keys.FINGERPRINT] ?: false,
            )
        }
    }

    /** The lock screen shows only when App lock is on AND a PIN exists. */
    val lockRequired: Flow<Boolean> = dataStore.data.pick { saved ->
        saved[Keys.PIN_HASH] != null && (saved[SettingKeys.APP_LOCK] ?: true)
    }

    /** First launch: the profile is just a name. App lock stays off until it's set up in Settings. */
    suspend fun createProfile(name: String) {
        dataStore.edit { saved ->
            saved[Keys.NAME] = name.trim()
            saved[SettingKeys.APP_LOCK] = false
            saved[Keys.FAILED_ATTEMPTS] = 0
            saved[Keys.WAIT_MILLIS] = 0L
        }
    }

    /** Sets (or replaces) the App lock PIN and clears the wrong-PIN counter. */
    suspend fun setPin(pin: String) = changePin(pin)

    /**
     * Saves a whole profile WITH a PIN in ONE edit (debug DemoData uses this).
     * DataStore writes an edit completely or not at all.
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
            saved[Keys.WAIT_MILLIS] = 0L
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
            saved[Keys.WAIT_MILLIS] = 0L
        }
    }

    suspend fun setFingerprintEnabled(enabled: Boolean) {
        dataStore.edit { saved -> saved[Keys.FINGERPRINT] = enabled }
    }

    /**
     * Checks a PIN typed on the lock screen and updates the wrong-try counter.
     * The counter and wait time are SAVED, so closing and reopening the app doesn't reset them.
     */
    suspend fun checkPin(pin: String, nowElapsed: Long = SystemClock.elapsedRealtime()): PinCheckResult {
        var result: PinCheckResult = PinCheckResult.Wrong(0)
        dataStore.edit { saved ->
            val remaining = remainingWait(saved, nowElapsed)
            if (remaining > 0) {
                result = PinCheckResult.MustWait(remaining)
                return@edit
            }

            val salt = saved[Keys.PIN_SALT].orEmpty()
            val hash = saved[Keys.PIN_HASH].orEmpty()
            val isCorrect = salt.isNotEmpty() && hash.isNotEmpty() && PinHasher.verify(pin, salt, hash)
            if (isCorrect) {
                saved[Keys.FAILED_ATTEMPTS] = 0
                saved[Keys.WAIT_MILLIS] = 0L
                result = PinCheckResult.Correct
                return@edit
            }

            val failed = (saved[Keys.FAILED_ATTEMPTS] ?: 0) + 1
            val wait = PinAttemptPolicy.waitMillis(failed)
            saved[Keys.FAILED_ATTEMPTS] = failed
            if (wait > 0) {
                saved[Keys.WAIT_MILLIS] = wait
                saved[Keys.WAIT_STARTED] = nowElapsed
                result = PinCheckResult.MustWait(wait)
            } else {
                result = PinCheckResult.Wrong(PinAttemptPolicy.attemptsLeft(failed))
            }
        }
        return result
    }

    /** How much of the current wrong-PIN wait is left, in milliseconds (0 = no wait). */
    suspend fun waitRemainingMillis(nowElapsed: Long = SystemClock.elapsedRealtime()): Long {
        var remaining = 0L
        dataStore.edit { saved -> remaining = remainingWait(saved, nowElapsed) }
        return remaining
    }

    /**
     * What is left of the saved wait. If the phone was restarted in the middle of it, the wait starts
     * again from now, and that new start is saved so the countdown then runs down normally.
     */
    private fun remainingWait(saved: MutablePreferences, nowElapsed: Long): Long {
        val wait = saved[Keys.WAIT_MILLIS] ?: 0L
        val started = saved[Keys.WAIT_STARTED] ?: 0L
        if (wait > 0 && nowElapsed < started) saved[Keys.WAIT_STARTED] = nowElapsed
        return PinAttemptPolicy.remainingWaitMillis(wait, started, nowElapsed)
    }

    /** Wrong PINs in a row so far ("Wrong PIN 5 times. Try again in 30 seconds."). */
    suspend fun failedAttempts(): Int = dataStore.data.first()[Keys.FAILED_ATTEMPTS] ?: 0

    /** Fingerprint unlock worked: clear the wrong-PIN counter too. */
    suspend fun clearFailedAttempts() {
        dataStore.edit { saved ->
            saved[Keys.FAILED_ATTEMPTS] = 0
            saved[Keys.WAIT_MILLIS] = 0L
        }
    }
}
