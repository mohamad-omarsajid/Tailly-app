package com.umar.tailly.ui.settings

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.databinding.SettingsAppLockBinding
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Settings · App lock (on) (361:22154). Turning it on goes through PIN setup (auth area).
 * Turning it off, and Change PIN, ask for the current PIN first. Fingerprint unlock.
 */
class AppLockFragment : Fragment(R.layout.settings_app_lock) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = SettingsAppLockBinding.bind(view)
        val store = requireContext().app.profileStore
        settingsInsets(binding.scroll, binding.content)
        binding.topBar.settings(this, getString(R.string.settings_app_lock))

        binding.lock.bind(getString(R.string.settings_app_lock)) { on ->
            if (on) {
                // Back to off until PIN setup says otherwise
                binding.lock.show(false)
                if (!SettingsUi.openAppLockSetup(this)) settingsSnackbar(getString(R.string.settings_app_lock_unavailable))
            } else {
                // Stays on until the current PIN is typed: one tap must not remove the lock
                binding.lock.show(true)
                if (!SettingsUi.openAppLockSetup(this, turnOff = true)) settingsSnackbar(getString(R.string.settings_app_lock_unavailable))
            }
        }
        binding.fingerprint.bind(getString(R.string.settings_unlock_fingerprint)) { on ->
            viewLifecycleOwner.lifecycleScope.launch { store.setFingerprintEnabled(on) }
        }
        binding.changePin.bind(R.drawable.ic_lock, getString(R.string.settings_change_pin)) {
            if (!SettingsUi.openAppLockSetup(this, changePin = true)) settingsSnackbar(getString(R.string.settings_app_lock_unavailable))
        }

        collectWhileStarted(store.appLockEnabled) { on ->
            binding.lock.show(on)
            binding.fingerprint.root.isVisible = on
        }
        collectWhileStarted(store.profile.map { it?.fingerprintEnabled ?: false }) { binding.fingerprint.show(it) }
    }
}
