package com.umar.tailly.ui.settings

import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.databinding.SettingsEditProfileBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Settings · Edit profile (300:19416). Tap the photo to pick a new one (copied into the app's own storage),
 * change the name, Save changes.
 */
class EditProfileFragment : Fragment(R.layout.settings_edit_profile) {

    private var _binding: SettingsEditProfileBinding? = null
    private val binding get() = _binding!!

    /** The photo picked on this screen, not saved until Save changes. */
    private var pickedPhoto: File? = null

    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) copyPhoto(uri)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = SettingsEditProfileBinding.bind(view)
        settingsInsets(binding.scroll, binding.content, binding.bottom)
        binding.topBar.settings(this, getString(R.string.settings_edit_profile))
        // The photo and its camera badge are one button: tap either to pick a new photo
        binding.avatarHolder.setOnClickListener {
            pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        binding.avatarHolder.contentDescription = getString(R.string.settings_change_photo)
        binding.save.setOnClickListener { save() }

        savedInstanceState?.getString("picked")?.let { path -> File(path).takeIf { it.exists() }?.let { pickedPhoto = it } }
        val store = requireContext().app.profileStore
        viewLifecycleOwner.lifecycleScope.launch {
            if (savedInstanceState == null) binding.nameField.setText(store.profile.first()?.name.orEmpty())
            val picked = pickedPhoto
            if (picked != null) showPhoto(Uri.fromFile(picked)) else showPhoto(store.avatarUri.first()?.let(Uri::parse))
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pickedPhoto?.let { outState.putString("picked", it.path) }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun showPhoto(uri: Uri?) {
        val avatar = binding.avatar
        val initials = com.umar.tailly.ui.common.Avatars.forName(requireContext(), binding.nameField.text?.toString().orEmpty(), 96)
        if (uri == null || (uri.scheme == "file" && !File(uri.path.orEmpty()).exists())) {
            avatar.setImageDrawable(initials)
            return
        }
        avatar.setImageDrawable(null)
        avatar.setImageURI(uri)
        if (avatar.drawable == null) avatar.setImageDrawable(initials)
    }

    private fun copyPhoto(source: Uri) {
        val ctx = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val file = withContext(Dispatchers.IO) {
                runCatching {
                    val out = File(ctx.filesDir, "avatar-${System.currentTimeMillis()}.jpg")
                    ctx.contentResolver.openInputStream(source)!!.use { input -> out.outputStream().use { input.copyTo(it) } }
                    out
                }.getOrNull()
            } ?: return@launch
            pickedPhoto?.delete()
            pickedPhoto = file
            if (_binding != null) showPhoto(Uri.fromFile(file))
        }
    }

    private fun save() {
        val name = binding.nameField.text.toString().trim()
        if (name.isEmpty()) {
            settingsSnackbar(getString(R.string.settings_name_needed))
            return
        }
        val ctx = requireContext().applicationContext
        val store = ctx.app.profileStore
        viewLifecycleOwner.lifecycleScope.launch {
            store.setName(name)
            pickedPhoto?.let { photo ->
                val old = store.avatarUri.first()?.let(Uri::parse)
                store.setAvatarUri(Uri.fromFile(photo).toString())
                pickedPhoto = null
                // Remove the photo it replaces, if it was ours
                if (old?.scheme == "file") old.path?.let { File(it) }?.takeIf { it.parentFile == ctx.filesDir }?.delete()
            }
            findNavController().navigateUp()
        }
    }
}
