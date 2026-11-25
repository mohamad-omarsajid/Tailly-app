package com.umar.tailly.ui.auth

import com.umar.tailly.data.profile.PinCheckResult
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.databinding.ActivityCreatePinBinding
import com.umar.tailly.security.AppLock
import com.umar.tailly.security.Biometrics
import com.umar.tailly.ui.common.edgeToEdgeDark
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Create the App lock PIN. Two uses, one screen:
 * - Settings · Set up app lock (Figma 194:6562, mismatch 253:11394). Settings opens it by class name
 *   and gets RESULT_OK once the PIN is saved and App lock is on.
 * - Forgot PIN, after the phone's screen lock confirmed the owner: Set a new PIN (281:16668, 281:16731).
 *
 * Two rounds: type a PIN, then type it again. A mismatch stays on round two with a red message.
 */
class AppLockSetupActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_IS_RESET = "is_reset"

        /** Settings › App lock › Change PIN: only the PIN changes. Sent by SettingsUi.openAppLockSetup. */
        const val EXTRA_CHANGE_PIN = "changePin"

        /** Settings › App lock › switch off: asks for the current PIN, then turns the lock off. */
        const val EXTRA_TURN_OFF = "turnOff"

        /** Opening this screen after Forgot PIN (no back button: the lock screen comes back instead). */
        fun forReset(context: Context): Intent =
            Intent(context, AppLockSetupActivity::class.java).putExtra(EXTRA_IS_RESET, true)
    }

    private lateinit var binding: ActivityCreatePinBinding
    private lateinit var pinPad: PinPad
    private var isReset = false

    /** Changing an existing PIN (not setting the lock up for the first time). */
    private var isChange = false

    /** Turning the lock off (no new PIN is asked for). */
    private var isTurnOff = false

    /**
     * Changing the PIN or turning the lock off starts by asking for the CURRENT PIN.
     * Without that, anyone holding the unlocked phone for a moment could remove the lock for good.
     * False = that question is still open. (First-time setup and Forgot PIN have nothing to ask.)
     */
    private var provedCurrentPin = true

    /** The first PIN typed, waiting to be confirmed. null = we're on the first round. */
    private var firstPin: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        edgeToEdgeDark()
        binding = ActivityCreatePinBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applyAuthInsets(gapAboveBottomDp = 24)

        isReset = intent.getBooleanExtra(EXTRA_IS_RESET, false)
        isChange = intent.getBooleanExtra(EXTRA_CHANGE_PIN, false)
        isTurnOff = intent.getBooleanExtra(EXTRA_TURN_OFF, false)
        provedCurrentPin = savedInstanceState?.getBoolean("proved_current_pin") ?: !(isChange || isTurnOff)
        firstPin = savedInstanceState?.getString("first_pin")
        // PINs are typed here: keep this screen out of screenshots and the recent-apps preview
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)

        binding.topTitle.setText(if (isReset) R.string.auth_reset_top else R.string.auth_app_lock_top)
        binding.topBack.isVisible = !isReset
        binding.topBack.setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        onBackPressedDispatcher.addCallback(this) {
            if (firstPin != null) {
                // Back on round two goes to round one
                firstPin = null
                pinPad.clear()
                showRound()
            } else {
                setResult(Activity.RESULT_CANCELED)
                finish()
            }
        }

        val canFingerprint = Biometrics.canUseFingerprint(this)
        // Changing the PIN doesn't ask about fingerprint again: that choice is already made in Settings
        binding.fingerprintRow.isVisible = canFingerprint && !isChange && !isTurnOff
        binding.fingerprintRow.setOnClickListener { binding.fingerprintSwitch.toggle() }
        if (isReset && savedInstanceState == null) {
            lifecycleScope.launch {
                binding.fingerprintSwitch.isChecked = app.profileStore.profile.first()?.fingerprintEnabled ?: true
            }
        }

        pinPad = PinPad(binding.pinDots, binding.pinPad) { pin -> onPinEntered(pin) }
        showRound()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("first_pin", firstPin)
        outState.putBoolean("proved_current_pin", provedCurrentPin)
    }

    private fun showRound(mismatch: Boolean = false) {
        if (!provedCurrentPin) {
            binding.pinTitle.setText(R.string.auth_pin_current_title)
            binding.pinBody.setText(if (isTurnOff) R.string.auth_pin_current_body_off else R.string.auth_pin_current_body_change)
            binding.pinBody.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            return
        }
        val confirming = firstPin != null
        binding.pinTitle.setText(
            when {
                !confirming && isReset -> R.string.auth_pin_reset_title
                !confirming -> R.string.auth_pin_create_title
                isReset -> R.string.auth_pin_reset_again_title
                else -> R.string.auth_pin_again_title
            },
        )
        binding.pinBody.setText(
            when {
                mismatch -> R.string.auth_pin_mismatch
                !confirming && isReset -> R.string.auth_pin_reset_body
                !confirming -> R.string.auth_pin_create_body
                else -> R.string.auth_pin_again_body
            },
        )
        binding.pinBody.setTextColor(
            ContextCompat.getColor(this, if (mismatch) R.color.status_error_text else R.color.text_secondary),
        )
    }

    private fun onPinEntered(pin: String) {
        if (!provedCurrentPin) {
            checkCurrentPin(pin)
            return
        }
        val first = firstPin
        when {
            // Round 1 done: remember it and ask again
            first == null -> {
                firstPin = pin
                pinPad.clear()
                showRound()
            }
            // Round 2 doesn't match: red dots, stay on round 2
            pin != first -> {
                pinPad.showError()
                showRound(mismatch = true)
            }
            // Match: save
            else -> savePin(pin)
        }
    }

    /**
     * Step zero for Change PIN and Turn off: is this the current PIN?
     * It goes through the same check as the lock screen, so wrong tries here count towards the same wait.
     */
    private fun checkCurrentPin(pin: String) {
        pinPad.isEnabled = false
        lifecycleScope.launch {
            when (val result = app.profileStore.checkPin(pin)) {
                is PinCheckResult.Correct -> {
                    provedCurrentPin = true
                    if (isTurnOff) {
                        app.profileStore.setAppLockEnabled(false)
                        setResult(Activity.RESULT_OK)
                        finish()
                    } else {
                        pinPad.isEnabled = true
                        pinPad.clear()
                        showRound()
                    }
                }
                is PinCheckResult.Wrong -> {
                    pinPad.isEnabled = true
                    pinPad.showError()
                    showError(resources.getQuantityString(R.plurals.auth_lock_wrong, result.attemptsLeft, result.attemptsLeft))
                }
                is PinCheckResult.MustWait -> {
                    // Too many wrong tries: the keypad stays off. Leaving and coming back doesn't reset the wait.
                    pinPad.showError()
                    pinPad.setLocked(true)
                    showError(getString(R.string.auth_pin_current_wait))
                }
            }
        }
    }

    private fun showError(text: CharSequence) {
        binding.pinBody.text = text
        binding.pinBody.setTextColor(ContextCompat.getColor(this, R.color.status_error_text))
    }

    private fun savePin(pin: String) {
        pinPad.isEnabled = false
        val fingerprint = binding.fingerprintRow.isVisible && binding.fingerprintSwitch.isChecked
        // lifecycleScope.launch runs this in the background and cancels it if the screen closes
        lifecycleScope.launch {
            val store = app.profileStore
            store.setPin(pin)
            store.setAppLockEnabled(true)
            // A new PIN must not quietly switch fingerprint unlock off: only first-time setup sets it
            if (!isChange) store.setFingerprintEnabled(fingerprint)
            // Just proved who you are: don't ask again until the next time away
            AppLock.unlock()
            setResult(Activity.RESULT_OK)
            finish()
        }
    }
}
