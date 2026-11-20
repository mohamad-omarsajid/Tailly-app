package com.umar.tailly.security

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Small wrapper around Android's BiometricPrompt (the system fingerprint / face / screen lock popup).
 *
 * Two uses:
 * 1. FINGERPRINT: a faster way to unlock Tailly instead of typing the PIN.
 * 2. PHONE LOCK: "Forgot PIN?" asks for the phone's own PIN, pattern or fingerprint
 *    to prove you own the phone, then lets you set a new Tailly PIN.
 */
object Biometrics {

    private const val FINGERPRINT = BIOMETRIC_WEAK
    // This combination works on every Android version we support (8.0+).
    private const val PHONE_LOCK = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    /** True when the phone has a fingerprint (or face) sensor AND at least one is set up. */
    fun canUseFingerprint(context: Context): Boolean =
        BiometricManager.from(context).canAuthenticate(FINGERPRINT) == BiometricManager.BIOMETRIC_SUCCESS

    /** True when the phone has any screen lock (PIN, pattern, password or biometrics). */
    fun canUsePhoneLock(context: Context): Boolean =
        BiometricManager.from(context).canAuthenticate(PHONE_LOCK) == BiometricManager.BIOMETRIC_SUCCESS

    fun askForFingerprint(
        activity: FragmentActivity,
        title: String,
        usePinButton: String,
        subtitle: String? = null,
        onSuccess: () -> Unit,
    ) {
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText(usePinButton) // fingerprint-only prompts must offer a way out
            .setAllowedAuthenticators(FINGERPRINT)
            .build()
        prompt(activity, onSuccess).authenticate(info)
    }

    fun askForPhoneLock(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
    ) {
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(PHONE_LOCK) // no extra button: the system shows its own Cancel
            .build()
        prompt(activity, onSuccess).authenticate(info)
    }

    private fun prompt(activity: FragmentActivity, onSuccess: () -> Unit) = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess()
            }
            // Cancel or failure: do nothing. The PIN keypad is still there.
        },
    )
}
