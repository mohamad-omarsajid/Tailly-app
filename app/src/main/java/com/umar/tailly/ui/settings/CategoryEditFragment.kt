package com.umar.tailly.ui.settings

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.local.Category
import com.umar.tailly.data.local.CategoryKind
import com.umar.tailly.databinding.SettingsCategoryEditBinding
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Settings · Edit category (220:7742) and New category (269:14565).
 * Name, icon (12 Phosphor icons), Show in Quick add. A category with entries is archived, never deleted.
 */
class CategoryEditFragment : Fragment(R.layout.settings_category_edit) {

    private var _binding: SettingsCategoryEditBinding? = null
    private val binding get() = _binding!!

    private val categoryId by lazy { requireArguments().getLong("categoryId", -1L) }
    private val kind by lazy {
        runCatching { CategoryKind.valueOf(requireArguments().getString("kind") ?: "") }.getOrDefault(CategoryKind.EXPENSE)
    }
    private var category: Category? = null
    private var entryCount = 0
    private var selectedIcon: String = SettingsUi.categoryIcons.first()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = SettingsCategoryEditBinding.bind(view)
        val isNew = categoryId <= 0
        settingsInsets(binding.scroll, binding.content, binding.bottom)
        binding.topBar.settings(this, getString(if (isNew) R.string.settings_new_category else R.string.settings_edit_category))
        binding.quickSwitch.bind(getString(R.string.settings_show_in_quick_add)) {}
        binding.save.setText(if (isNew) R.string.settings_create_category else R.string.settings_save)
        binding.save.setOnClickListener { save() }
        binding.archive.isVisible = false
        binding.archiveNote.isVisible = false
        binding.nameField.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) { binding.nameField.clearFocus(); false } else false
        }
        savedInstanceState?.getString("icon")?.let { selectedIcon = it }

        if (isNew) {
            drawIcons()
        } else {
            viewLifecycleOwner.lifecycleScope.launch {
                val dao = requireContext().app.database.categoryDao()
                val c = dao.get(categoryId) ?: run { findNavController().navigateUp(); return@launch }
                category = c
                entryCount = dao.entryCount(c.id)
                if (savedInstanceState == null) {
                    binding.nameField.setText(c.name)
                    binding.quickSwitch.show(c.showInQuickAdd)
                    selectedIcon = c.icon ?: iconNameFor(c)
                }
                drawIcons()
                showArchive()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("icon", selectedIcon)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    /** The saved icon, or the one the category shows today by its name. */
    private fun iconNameFor(c: Category): String {
        val res = SettingsUi.categoryIcon(requireContext(), c)
        return resources.getResourceEntryName(res).removePrefix("ic_")
    }

    /** 36dp orange circle for the selected icon, 38dp charcoal for the others; 16dp icons, 10 apart. */
    private fun drawIcons() {
        val ctx = requireContext()
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).roundToInt()
        // Figma order; a category's own icon from outside the set goes first
        val set = SettingsUi.categoryIcons
        val names = if (selectedIcon in set) set else listOf(selectedIcon) + set
        binding.icons.removeAllViews()
        names.forEach { name ->
            val res = SettingsUi.iconByName(ctx, name) ?: return@forEach
            val selected = name == selectedIcon
            val size = if (selected) dp(36) else dp(38)
            val circle = FrameLayout(ctx).apply {
                setBackgroundResource(if (selected) R.drawable.bg_circle_brand else R.drawable.bg_circle_secondary)
                contentDescription = name.replace('_', ' ')
                isSelected = selected
                setOnClickListener { selectedIcon = name; drawIcons() }
                addView(ImageView(ctx).apply {
                    setImageResource(res)
                    imageTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.text_primary))
                }, FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
            }
            binding.icons.addView(circle, android.view.ViewGroup.LayoutParams(size, size))
        }
    }

    private fun showArchive() {
        binding.archive.isVisible = true
        if (entryCount > 0) {
            binding.archive.setText(R.string.settings_archive_category)
            binding.archiveNote.isVisible = true
            binding.archiveNote.text = resources.getQuantityString(R.plurals.settings_used_by_entries, entryCount, entryCount)
        } else {
            binding.archive.setText(R.string.settings_delete_category)
            binding.archiveNote.isVisible = false
        }
        binding.archive.setOnClickListener { archiveOrDelete() }
    }

    private fun save() {
        val name = binding.nameField.text.toString().trim()
        if (name.isEmpty()) {
            settingsSnackbar(getString(R.string.settings_name_needed))
            return
        }
        val quick = binding.quickSwitch.switchToggle.isChecked
        val dao = requireContext().app.database.categoryDao()
        viewLifecycleOwner.lifecycleScope.launch {
            val existing = category
            val clash = dao.findByName(name, existing?.kind ?: kind)
            if (clash != null && clash.id != existing?.id && !clash.isArchived) {
                settingsSnackbar(getString(R.string.settings_name_taken))
                return@launch
            }
            val k = existing?.kind ?: kind
            val othersQuick = dao.observe(k).first().count { it.showInQuickAdd && it.id != existing?.id }
            if (quick && k == CategoryKind.EXPENSE && othersQuick >= QUICK_LIMIT && existing?.showInQuickAdd != true) {
                settingsSnackbar(getString(R.string.settings_quick_full, QUICK_LIMIT))
                return@launch
            }
            if (existing == null) {
                dao.insert(Category(name = name, kind = kind, sortOrder = Int.MAX_VALUE / 2, icon = selectedIcon, showInQuickAdd = quick))
            } else {
                dao.update(existing.copy(name = name, icon = selectedIcon, showInQuickAdd = quick))
            }
            findNavController().navigateUp()
        }
    }

    private fun archiveOrDelete() {
        val c = category ?: return
        val app = requireContext().app
        val dao = app.database.categoryDao()
        viewLifecycleOwner.lifecycleScope.launch {
            // Counted again inside the delete: an entry may have been added since the screen opened
            if (!app.moneyRepository.deleteCategoryIfUnused(c)) dao.update(c.copy(isArchived = true, showInQuickAdd = false))
            findNavController().navigateUp()
        }
    }
}
