package com.umar.tailly.ui.settings

import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.databinding.SettingsEditProfileBinding
import com.umar.tailly.ui.pickers.TaskPickers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Settings · Edit profile (300:19416).
 *
 * There is no Save button: each change saves as soon as it is made.
 * - Tap the photo: pick a new one. It is cut square, shrunk (ProfilePhoto) and saved.
 * - Tap the name (the row with the pencil): type a new one in a small sheet, saved on Done.
 */
class EditProfileFragment : Fragment(R.layout.settings_edit_profile) {

    private var _binding: SettingsEditProfileBinding? = null
    private val binding get() = _binding!!

    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) savePhoto(uri)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = SettingsEditProfileBinding.bind(view)
        settingsInsets(binding.scroll, binding.content)
        binding.topBar.settings(this, getString(R.string.settings_edit_profile))

        // The photo and its camera badge are one button: tap either to pick a new photo
        binding.avatarHolder.setOnClickListener {
            pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        binding.avatarHolder.contentDescription = getString(R.string.settings_change_photo)
        binding.nameRow.setOnClickListener { editName() }
        binding.nameRow.contentDescription = getString(R.string.settings_edit_name)

        // The screen simply shows what is saved, so it updates by itself after every change
        val store = requireContext().app.profileStore
        collectWhileStarted(combine(store.profile, store.avatarUri) { profile, uri -> profile?.name.orEmpty() to uri }) { (name, uri) ->
            binding.nameText.text = name
            showPhoto(uri?.let(Uri::parse), name)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun showPhoto(uri: Uri?, name: String) {
        val avatar = binding.avatar
        val initials = com.umar.tailly.ui.common.Avatars.forName(requireContext(), name, 96)
        if (uri == null || (uri.scheme == "file" && !File(uri.path.orEmpty()).exists())) {
            avatar.setImageDrawable(initials)
            return
        }
        avatar.setImageDrawable(null)
        avatar.setImageURI(uri)
        if (avatar.drawable == null) avatar.setImageDrawable(initials)
    }

    /** The name opens in a one-field sheet; Done saves it. An empty name is refused. */
    private fun editName() {
        val store = requireContext().app.profileStore
        viewLifecycleOwner.lifecycleScope.launch {
            val current = store.profile.first()?.name.orEmpty()
            TaskPickers.textInput(
                this@EditProfileFragment,
                getString(R.string.settings_your_name),
                getString(R.string.settings_your_name),
                current,
                getString(R.string.settings_save),
            ) { typed ->
                val name = typed.trim().take(MAX_NAME)
                if (name.isEmpty()) {
                    settingsSnackbar(getString(R.string.settings_name_needed))
                } else if (name != current) {
                    // lifecycleScope (not the view's): the sheet closing must not cancel the save
                    lifecycleScope.launch { store.setName(name) }
                }
            }
        }
    }

    /** Shrinks the picked photo, saves it, then removes the one it replaces. */
    private fun savePhoto(source: Uri) {
        val ctx = requireContext().applicationContext
        val store = ctx.app.profileStore
        lifecycleScope.launch {
            val file = withContext(Dispatchers.IO) { ProfilePhoto.save(ctx, source) }
            if (file == null) {
                if (_binding != null) settingsSnackbar(getString(R.string.settings_photo_failed))
                return@launch
            }
            val old = store.avatarUri.first()?.let(Uri::parse)
            store.setAvatarUri(Uri.fromFile(file).toString())
            // Remove the photo it replaces, if it was ours
            if (old?.scheme == "file") old.path?.let { File(it) }?.takeIf { it.parentFile == ctx.filesDir }?.delete()
        }
    }

    private companion object {
        const val MAX_NAME = 40
    }
}
