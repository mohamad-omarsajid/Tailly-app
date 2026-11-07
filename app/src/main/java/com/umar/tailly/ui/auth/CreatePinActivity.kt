package com.umar.tailly.ui.auth

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.umar.tailly.MainActivity
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.databinding.ActivityCreatePinBinding
import com.umar.tailly.security.AppLock
import com.umar.tailly.security.Biometrics
import com.umar.tailly.ui.common.padForSystemBarsAndKeyboard
import kotlinx.coroutines.launch

/**
 * Create PIN (step 2 of 2), and also "Set a new PIN" after Forgot PIN.
 *
 * Two rounds: type a PIN, then type it again. If they match, save.
 * If not, start over (a typo in a PIN you can't see would lock you out).
 */
class CreatePinActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_NAME = "name"
        private const val EXTRA_EMAIL = "email"
        private const val EXTRA_IS_RESET = "is_reset"

        /** Opening this screen for a brand-new profile. */
        fun forNewProfile(context: Context, name: String, email: String): Intent =
            Intent(context, CreatePinActivity::class.java)
                .putExtra(EXTRA_NAME, name)
                .putExtra(EXTRA_EMAIL, email)

        /** Opening this screen after Forgot PIN. */
        fun forReset(context: Context): Intent =
            Intent(context, CreatePinActivity::class.java)
                .putExtra(EXTRA_IS_RESET, true)
    }

    private lateinit var binding: ActivityCreatePinBinding
    private lateinit var pinPad: PinPad
    private var isReset = false

    /** The first PIN typed, waiting to be confirmed. null = we're on the first round. */
    private var firstPin: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityCreatePinBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBarsAndKeyboard()

        isReset = intent.getBooleanExtra(EXTRA_IS_RESET, false)
        binding.stepLabel.visibility = if (isReset) View.GONE else View.VISIBLE

        pinPad = PinPad(binding.pinEntry) { pin -> onPinEntered(pin) }
        showFirstRound()
    }

    private fun showFirstRound() {
        binding.pinTitle.setText(if (isReset) R.string.pin_reset_title else R.string.pin_create_title)
        binding.pinSubtitle.setText(R.string.pin_create_subtitle)
    }

    private fun showConfirmRound() {
        binding.pinTitle.setText(R.string.pin_confirm_title)
        binding.pinSubtitle.setText(R.string.pin_confirm_subtitle)
    }

    private fun onPinEntered(pin: String) {
        val first = firstPin
        when {
            // Round 1 done: remember it and ask again
            first == null -> {
                firstPin = pin
                pinPad.clear()
                pinPad.showMessage(null)
                showConfirmRound()
            }
            // Round 2 doesn't match: start over
            pin != first -> {
                firstPin = null
                pinPad.clear()
                pinPad.showMessage(getString(R.string.pin_mismatch), shake = true)
                showFirstRound()
            }
            // Match: save
            else -> savePin(pin)
        }
    }

    private fun savePin(pin: String) {
        pinPad.isEnabled = false
        // lifecycleScope.launch runs this in the background and cancels it if the screen closes
        lifecycleScope.launch {
            if (isReset) {
                app.profileStore.changePin(pin)
            } else {
                val name = intent.getStringExtra(EXTRA_NAME).orEmpty()
                val email = intent.getStringExtra(EXTRA_EMAIL).orEmpty()
                app.profileStore.createProfile(name, email, pin)
            }
            AppLock.unlock()

            if (!isReset && Biometrics.canUseFingerprint(this@CreatePinActivity)) {
                offerFingerprint()
            } else {
                openHome()
            }
        }
    }

    private fun offerFingerprint() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.fingerprint_offer_title)
            .setMessage(R.string.fingerprint_offer_message)
            .setCancelable(false)
            .setPositiveButton(R.string.fingerprint_offer_yes) { _, _ ->
                lifecycleScope.launch {
                    app.profileStore.setFingerprintEnabled(true)
                    openHome()
                }
            }
            .setNegativeButton(R.string.fingerprint_offer_no) { _, _ -> openHome() }
            .show()
    }

    /**
     * Opens the main app and REMOVES the login screens from the back stack (CLEAR_TASK),
     * so pressing Back on Home closes the app instead of returning to "Create PIN".
     */
    private fun openHome() {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        startActivity(intent)
    }
}
