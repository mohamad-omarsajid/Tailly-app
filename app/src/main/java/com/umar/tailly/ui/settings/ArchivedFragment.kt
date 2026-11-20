package com.umar.tailly.ui.settings

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.databinding.SettingsArchivedBinding
import com.umar.tailly.ui.common.Routes
import kotlinx.coroutines.flow.map

/** Settings · Archived (356:20551): how many accounts, categories, people and lists are archived. Tap one to restore. */
class ArchivedFragment : Fragment(R.layout.settings_archived) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = SettingsArchivedBinding.bind(view)
        settingsInsets(binding.scroll, binding.content)
        binding.topBar.settings(this, getString(R.string.settings_archived))
        binding.groupTitle.setText(R.string.settings_archived_group)
        binding.note.setText(R.string.settings_archived_note)

        fun open(group: ArchivedGroup) = findNavController().navigate(
            R.id.settingsArchivedListFragment, bundleOf("group" to group.name), Routes.slide,
        )
        val inflater = layoutInflater
        val accounts = inflater.settingsRow(binding.rows, R.drawable.ic_wallet, getString(R.string.settings_accounts)) { open(ArchivedGroup.ACCOUNTS) }
        val categories = inflater.settingsRow(binding.rows, R.drawable.ic_tag, getString(R.string.settings_categories)) { open(ArchivedGroup.CATEGORIES) }
        val people = inflater.settingsRow(binding.rows, R.drawable.ic_users, getString(R.string.settings_people)) { open(ArchivedGroup.PEOPLE) }
        val lists = inflater.settingsRow(binding.rows, R.drawable.ic_list_checks, getString(R.string.settings_lists)) { open(ArchivedGroup.LISTS) }

        val db = requireContext().app.database
        collectWhileStarted(db.accountDao().observeAll().map { l -> l.count { it.isArchived } }) { accounts.setValue(it.toString()) }
        collectWhileStarted(db.categoryDao().observeAll().map { l -> l.count { it.isArchived } }) { categories.setValue(it.toString()) }
        collectWhileStarted(db.personDao().observeAll().map { l -> l.count { it.isArchived } }) { people.setValue(it.toString()) }
        collectWhileStarted(db.taskDao().observeAllLists().map { l -> l.count { it.isArchived } }) { lists.setValue(it.toString()) }
    }
}

enum class ArchivedGroup { ACCOUNTS, CATEGORIES, PEOPLE, LISTS }
