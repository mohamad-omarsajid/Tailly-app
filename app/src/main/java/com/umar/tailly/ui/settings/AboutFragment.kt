package com.umar.tailly.ui.settings

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import com.umar.tailly.R
import com.umar.tailly.databinding.SettingsAboutBinding

/** Settings · About Tailly (300:19640). */
class AboutFragment : Fragment(R.layout.settings_about) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = SettingsAboutBinding.bind(view)
        settingsInsets(binding.scroll, binding.content)
        binding.topBar.settings(this, getString(R.string.settings_about_tailly))
        val version = try {
            requireContext().packageManager.getPackageInfo(requireContext().packageName, 0).versionName ?: ""
        } catch (e: Exception) {
            ""
        }
        binding.version.text = getString(R.string.settings_version, version)
        val inflater = layoutInflater
        inflater.settingsRow(binding.details, R.drawable.ic_cloud_arrow_up, getString(R.string.settings_open_source), getString(R.string.settings_github))
        inflater.settingsRow(binding.details, R.drawable.ic_hard_drives, getString(R.string.settings_your_data), getString(R.string.settings_only_on_phone))
        inflater.settingsRow(binding.details, R.drawable.ic_check_circle, getString(R.string.settings_icons), getString(R.string.settings_icons_value))
        inflater.settingsRow(binding.details, R.drawable.ic_clock, getString(R.string.settings_fonts), getString(R.string.settings_fonts_value))
    }
}
