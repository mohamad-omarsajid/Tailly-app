package com.umar.tailly.ui.people

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.google.android.material.snackbar.Snackbar
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.local.Person
import com.umar.tailly.data.people.DebtSummary
import com.umar.tailly.databinding.PeopleFormBinding
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Edit person (Figma 259:11936): name, phone, opening balance; Archive person. */
class EditPersonFragment : Fragment(R.layout.people_form) {

    private var _binding: PeopleFormBinding? = null
    private val binding get() = _binding!!
    private lateinit var form: PersonForm

    private var person: Person? = null
    private var opening: DebtSummary? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = PeopleFormBinding.bind(view)
        form = PersonForm(binding, editing = true)
        form.askAmount = { title, current, onDone ->
            com.umar.tailly.ui.pickers.TaskPickers.textInput(this, title, getString(R.string.people_amount), current, getString(R.string.people_amount_done), numeric = true, onDone = onDone)
        }
        binding.topBar.topBack.setOnClickListener { findNavController().navigateUp() }
        binding.save.setOnClickListener { save() }
        binding.archive.setOnClickListener { archive() }

        val personId = requireArguments().getLong("personId", -1L)
        val app = requireContext().app
        viewLifecycleOwner.lifecycleScope.launch {
            val p = app.peopleRepository.person(personId) ?: run { findNavController().navigateUp(); return@launch }
            val debts = app.peopleRepository.debtsOf(personId, LocalDate.now()).first()
            person = p
            opening = debts.firstOrNull { PersonLedger.isOpening(it) }
            form.repaidOnOpening = opening?.repaidPaisa ?: 0L
            form.openingDirection = opening?.details?.debt?.direction
            if (savedInstanceState == null) {
                form.fill(p.name, p.phone, opening?.details?.debt?.direction, opening?.principalPaisa ?: 0L)
            } else {
                form.restoreState(savedInstanceState)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (_binding != null) form.saveState(outState)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun save() {
        val p = person ?: return
        val r = form.result() ?: return
        binding.save.isEnabled = false
        val app = requireContext().app
        val nav = findNavController()
        lifecycleScope.launch {
            app.peopleRepository.updatePerson(p.copy(name = r.name, phone = r.phone))
            app.peopleRepository.setOpeningBalance(p.id, opening?.details?.debt?.id, opening?.repaidPaisa ?: 0L, r.opening, r.amountPaisa)
            nav.navigateUp()
        }
    }

    /** Archive keeps their history; someone with no entries or debts at all is simply removed. */
    private fun archive() {
        val p = person ?: return
        val app = requireContext().app
        val nav = findNavController()
        val root = requireActivity().findViewById<View>(android.R.id.content)
        val anchor: View? = requireActivity().findViewById(R.id.nav)
        val deletedText = getString(R.string.people_deleted, p.name)
        val archivedText = getString(R.string.people_archived, p.name)
        val openText = getString(R.string.people_archive_open_balance, p.name)
        lifecycleScope.launch {
            val message = when (app.peopleRepository.archivePerson(p)) {
                com.umar.tailly.data.people.ArchiveResult.DELETED -> deletedText
                com.umar.tailly.data.people.ArchiveResult.ARCHIVED -> archivedText
                com.umar.tailly.data.people.ArchiveResult.HAS_OPEN_BALANCE -> {
                    // Stay on this screen: nothing was archived
                    Snackbar.make(root, openText, Snackbar.LENGTH_LONG).apply { anchor?.let { setAnchorView(it) } }.show()
                    return@launch
                }
            }
            // Leave the person's screen too
            nav.popBackStack(R.id.nav_person, true)
            Snackbar.make(root, message, Snackbar.LENGTH_SHORT)
                .apply { anchor?.let { setAnchorView(it) } }
                .show()
        }
    }
}
