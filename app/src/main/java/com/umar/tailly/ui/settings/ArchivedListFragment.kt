package com.umar.tailly.ui.settings

import android.os.Bundle
import android.view.View
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.databinding.SettingsArchivedBinding
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Settings · Archived people (356:20610), and the same screen for accounts, categories and lists.
 * Each row: icon, name, orange "Restore" (flips isArchived back).
 */
class ArchivedListFragment : Fragment(R.layout.settings_archived) {

    private class Item(val name: String, @DrawableRes val icon: Int, val restore: suspend () -> Unit)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = SettingsArchivedBinding.bind(view)
        val group = runCatching { ArchivedGroup.valueOf(requireArguments().getString("group") ?: "") }.getOrDefault(ArchivedGroup.PEOPLE)
        settingsInsets(binding.scroll, binding.content)
        binding.topBar.settings(
            this,
            getString(
                when (group) {
                    ArchivedGroup.ACCOUNTS -> R.string.settings_archived_accounts
                    ArchivedGroup.CATEGORIES -> R.string.settings_archived_categories
                    ArchivedGroup.PEOPLE -> R.string.settings_archived_people
                    ArchivedGroup.LISTS -> R.string.settings_archived_lists
                },
            ),
        )
        binding.note.isVisible = group == ArchivedGroup.PEOPLE
        binding.note.setText(R.string.settings_archived_people_note)
        val plural = when (group) {
            ArchivedGroup.ACCOUNTS -> R.plurals.settings_n_accounts
            ArchivedGroup.CATEGORIES -> R.plurals.settings_n_categories
            ArchivedGroup.PEOPLE -> R.plurals.settings_n_people
            ArchivedGroup.LISTS -> R.plurals.settings_n_lists
        }

        val ctx = requireContext()
        val db = ctx.app.database
        val items: Flow<List<Item>> = when (group) {
            ArchivedGroup.ACCOUNTS -> db.accountDao().observeAll().map { all ->
                all.filter { it.isArchived }.map { a ->
                    Item(a.name, SettingsUi.iconByName(ctx, a.icon) ?: R.drawable.ic_wallet) { db.accountDao().update(a.copy(isArchived = false)) }
                }
            }
            ArchivedGroup.CATEGORIES -> db.categoryDao().observeAll().map { all ->
                all.filter { it.isArchived }.sortedBy { it.name.lowercase() }.map { c ->
                    Item(c.name, SettingsUi.categoryIcon(ctx, c)) { db.categoryDao().update(c.copy(isArchived = false)) }
                }
            }
            ArchivedGroup.PEOPLE -> db.personDao().observeAll().map { all ->
                all.filter { it.isArchived }.map { p ->
                    Item(p.name, R.drawable.ic_user_circle) { db.personDao().update(p.copy(isArchived = false)) }
                }
            }
            ArchivedGroup.LISTS -> db.taskDao().observeAllLists().map { all ->
                all.filter { it.isArchived }.map { l ->
                    Item(l.name, R.drawable.ic_list_checks) { db.taskDao().updateList(l.copy(isArchived = false)) }
                }
            }
        }

        val brand = ContextCompat.getColor(ctx, R.color.text_brand)
        collectWhileStarted(items) { list ->
            binding.groupTitle.text = resources.getQuantityString(plural, list.size, list.size)
            binding.rows.removeAllViews()
            list.forEach { item ->
                val row = layoutInflater.settingsRow(binding.rows, item.icon, item.name, getString(R.string.settings_restore_item), caret = false) {
                    viewLifecycleOwner.lifecycleScope.launch {
                        item.restore()
                        settingsSnackbar(getString(R.string.settings_restored_item, item.name))
                    }
                }
                row.rowValue.setTextColor(brand)
            }
        }
    }
}
