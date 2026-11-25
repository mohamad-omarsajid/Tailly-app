package com.umar.tailly.ui.auth

import android.os.SystemClock
import android.os.Bundle
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.profile.PinCheckResult
import com.umar.tailly.databinding.ActivityLockBinding
import com.umar.tailly.security.AppLock
import com.umar.tailly.security.Biometrics
import com.umar.tailly.ui.common.edgeToEdgeDark
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The lock screen (Figma Lock · Enter PIN 194:6420, One wrong PIN 253:11336, Wrong PIN, wait 194:6492).
 * It sits ON TOP of MainActivity. When the PIN is right we simply close this screen (finish())
 * and the app underneath is revealed. Shown only when App lock is on (Settings) and a PIN exists.
 */
class LockActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLockBinding
    private lateinit var pinPad: PinPad
    private var countdown: Job? = null
    private var fingerprintReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        edgeToEdgeDark()
        binding = ActivityLockBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.content.applyAuthInsets(gapAboveBottomDp = 16, glow = binding.glow)

        // The PIN is typed here: keep this screen out of screenshots and the recent-apps preview
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)

        // Back on the lock screen must NOT reveal the app. Send the whole app to the background instead.
        onBackPressedDispatcher.addCallback(this) { moveTaskToBack(true) }

        pinPad = PinPad(binding.pinDots, binding.pinPad) { pin -> checkPin(pin) }
        binding.forgotPinButton.setOnClickListener { onForgotPin() }

        lifecycleScope.launch {
            val profile = app.profileStore.profile.first() ?: return@launch
            binding.greeting.text = getString(R.string.auth_lock_greeting, profile.name)

            fingerprintReady = profile.fingerprintEnabled && Biometrics.canUseFingerprint(this@LockActivity)
            showHint()
            if (fingerprintReady) pinPad.showFingerprintKey { askForFingerprint() }

            // If a wrong-PIN wait is still running (even after restarting the app), continue it
            val remaining = app.profileStore.waitRemainingMillis()
            if (remaining > 0) {
                startWait(remaining, app.profileStore.failedAttempts())
            } else if (fingerprintReady && savedInstanceState == null) {
                // Ask straight away on first open, so the user just touches the sensor
                askForFingerprint()
            }
        }
    }

    private fun showHint() {
        binding.message.setText(if (fingerprintReady) R.string.auth_lock_body_fingerprint else R.string.auth_lock_body)
        binding.message.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
    }

    private fun showError(text: CharSequence) {
        binding.message.text = text
        binding.message.setTextColor(ContextCompat.getColor(this, R.color.status_error_text))
    }

    private fun checkPin(pin: String) {
        pinPad.isEnabled = false
        lifecycleScope.launch {
            when (val result = app.profileStore.checkPin(pin)) {
                is PinCheckResult.Correct -> unlock()
                is PinCheckResult.Wrong -> {
                    pinPad.isEnabled = true
                    pinPad.showError()
                    showError(resources.getQuantityString(R.plurals.auth_lock_wrong, result.attemptsLeft, result.attemptsLeft))
                }
                is PinCheckResult.MustWait -> {
                    pinPad.showError()
                    startWait(result.remainingMillis, app.profileStore.failedAttempts())
                }
            }
        }
    }

    /** Dims the keypad (Locked) and counts down once a second until the wait is over. */
    private fun startWait(remainingMillis: Long, failed: Int) {
        countdown?.cancel()
        pinPad.setLocked(true)
        // Counted on the phone's "time since switched on" clock: changing the time in Settings can't shorten it
        val until = SystemClock.elapsedRealtime() + remainingMillis
        countdown = lifecycleScope.launch {
            while (true) {
                val secondsLeft = (until - SystemClock.elapsedRealtime() + 999) / 1000
                if (secondsLeft <= 0) break
                showError(getString(R.string.auth_lock_wait, failed, waitText(secondsLeft)))
                delay(1000)
            }
            pinPad.setLocked(false)
            pinPad.isError = false
            pinPad.clear()
            showHint()
        }
    }

    /** "30 seconds", "2 minutes" (rounded up), so the line reads like the Figma frame. */
    private fun waitText(secondsLeft: Long): String {
        if (secondsLeft < 60) return resources.getQuantityString(R.plurals.auth_seconds, secondsLeft.toInt(), secondsLeft.toInt())
        val minutes = ((secondsLeft + 59) / 60).toInt()
        return resources.getQuantityString(R.plurals.auth_minutes, minutes, minutes)
    }

    /** Fingerprint prompt (Figma 281:16595): Android's own BiometricPrompt. */
    private fun askForFingerprint() {
        Biometrics.askForFingerprint(
            activity = this,
            title = getString(R.string.auth_fingerprint_prompt_title),
            subtitle = getString(R.string.auth_fingerprint_prompt_subtitle),
            usePinButton = getString(R.string.auth_fingerprint_prompt_use_pin),
        ) {
            lifecycleScope.launch {
                app.profileStore.clearFailedAttempts()
                unlock()
            }
        }
    }

    /**
     * Forgot PIN: prove you own the phone with the phone's own screen lock (Figma 281:16624),
     * then set a new PIN (281:16668). Your money data is never deleted.
     */
    private fun onForgotPin() {
        if (!Biometrics.canUsePhoneLock(this)) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.auth_no_screen_lock_title)
                .setMessage(R.string.auth_no_screen_lock_body)
                .setPositiveButton(R.string.auth_ok, null)
                .show()
            return
        }
        Biometrics.askForPhoneLock(
            activity = this,
            title = getString(R.string.auth_confirm_title),
            subtitle = getString(R.string.auth_confirm_subtitle),
        ) {
            startActivity(AppLockSetupActivity.forReset(this))
            finish()
        }
    }

    private fun unlock() {
        AppLock.unlock()
        finish()
    }
}
