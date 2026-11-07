package com.umar.tailly.ui.auth

import android.os.Bundle
import android.text.format.DateUtils
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.profile.PinCheckResult
import com.umar.tailly.databinding.ActivityLockBinding
import com.umar.tailly.security.AppLock
import com.umar.tailly.security.Biometrics
import com.umar.tailly.ui.common.padForSystemBarsAndKeyboard
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The lock screen. It sits ON TOP of MainActivity. When the PIN is right we simply
 * close this screen (finish()) and the app underneath is revealed.
 */
class LockActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLockBinding
    private lateinit var pinPad: PinPad
    private var countdown: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityLockBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBarsAndKeyboard()

        // Back on the lock screen must NOT reveal the app. Send the whole app to the background instead.
        onBackPressedDispatcher.addCallback(this) { moveTaskToBack(true) }

        pinPad = PinPad(binding.pinEntry) { pin -> checkPin(pin) }
        binding.forgotPinButton.setOnClickListener { onForgotPin() }

        lifecycleScope.launch {
            val profile = app.profileStore.profile.first() ?: return@launch
            binding.greeting.text = getString(R.string.lock_greeting, profile.name)

            // If a wrong-PIN wait is still running (even after restarting the app), continue it
            val waitUntil = app.profileStore.waitUntilMillis()
            if (waitUntil > System.currentTimeMillis()) startWait(waitUntil)

            val fingerprintReady = profile.fingerprintEnabled && Biometrics.canUseFingerprint(this@LockActivity)
            if (fingerprintReady) {
                pinPad.showFingerprintKey { askForFingerprint() }
                // Ask straight away on first open, so the user just touches the sensor
                if (savedInstanceState == null) askForFingerprint()
            }
        }
    }

    private fun checkPin(pin: String) {
        pinPad.isEnabled = false
        lifecycleScope.launch {
            when (val result = app.profileStore.checkPin(pin)) {
                is PinCheckResult.Correct -> unlock()
                is PinCheckResult.Wrong -> {
                    pinPad.clear()
                    pinPad.isEnabled = true
                    val message = resources.getQuantityString(
                        R.plurals.lock_wrong_pin, result.attemptsLeft, result.attemptsLeft,
                    )
                    pinPad.showMessage(message, shake = true)
                }
                is PinCheckResult.MustWait -> {
                    pinPad.clear()
                    startWait(result.untilMillis)
                }
            }
        }
    }

    /** Disables the keypad and counts down once a second until the wait is over. */
    private fun startWait(untilMillis: Long) {
        countdown?.cancel()
        pinPad.isEnabled = false
        countdown = lifecycleScope.launch {
            while (true) {
                val secondsLeft = (untilMillis - System.currentTimeMillis() + 999) / 1000
                if (secondsLeft <= 0) break
                // formatElapsedTime turns 75 into "01:15"
                pinPad.showMessage(getString(R.string.lock_must_wait, DateUtils.formatElapsedTime(secondsLeft)))
                delay(1000)
            }
            pinPad.showMessage(null)
            pinPad.isEnabled = true
        }
    }

    private fun askForFingerprint() {
        Biometrics.askForFingerprint(
            activity = this,
            title = getString(R.string.fingerprint_prompt_title),
            usePinButton = getString(R.string.fingerprint_prompt_use_pin),
        ) {
            lifecycleScope.launch {
                app.profileStore.clearFailedAttempts()
                unlock()
            }
        }
    }

    /**
     * Forgot PIN: prove you own the phone with the phone's own screen lock, then set a new PIN.
     * Your money data is never deleted.
     */
    private fun onForgotPin() {
        if (!Biometrics.canUsePhoneLock(this)) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.forgot_no_screen_lock_title)
                .setMessage(R.string.forgot_no_screen_lock_message)
                .setPositiveButton(R.string.ok, null)
                .show()
            return
        }
        Biometrics.askForPhoneLock(
            activity = this,
            title = getString(R.string.forgot_prompt_title),
            subtitle = getString(R.string.forgot_prompt_subtitle),
        ) {
            startActivity(CreatePinActivity.forReset(this))
        }
    }

    private fun unlock() {
        AppLock.unlock()
        finish()
    }
}
