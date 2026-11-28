package com.umar.tailly.ui.people

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.ContactsContract
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.os.bundleOf
import androidx.core.view.WindowCompat
import androidx.activity.addCallback
import androidx.fragment.app.DialogFragment
import com.umar.tailly.ui.common.Discard
import androidx.lifecycle.lifecycleScope
import androidx.navigation.FloatingWindow
import androidx.navigation.NavOptions
import androidx.navigation.fragment.findNavController
import com.google.android.material.snackbar.Snackbar
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.databinding.PeopleFormBinding
import com.umar.tailly.ui.common.Names
import kotlinx.coroutines.launch

/**
 * New person (Figma 209:7041). A full screen in Figma; it's a full-screen dialog here so it can also open
 * above a sheet (e.g. Add entry's person picker) without closing it.
 *
 * Opened from Money › People: saves, then shows the new person's screen with "Bilal added.".
 * Opened from a sheet: saves and returns the id as "newPersonId" in the caller's savedStateHandle.
 */
class NewPersonSheet : DialogFragment() {

    /** Same as TaillySheet: never crash when closing right as the app goes to the background. */
    override fun dismiss() {
        if (isStateSaved) dismissAllowingStateLoss() else super.dismiss()
    }

    private var _binding: PeopleFormBinding? = null
    private val binding get() = _binding!!
    private lateinit var form: PersonForm

    /** The system contact picker: Tailly only gets the one contact picked, no contacts permission. */
    private val pickContact = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.data?.let { form.fillFromContact(it) }
    }

    override fun getTheme(): Int = R.style.People_FullScreenDialog

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = PeopleFormBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onStart() {
        super.onStart()
        // Its own window: with App lock on it stays out of screenshots, like the screen behind it
        com.umar.tailly.ui.common.ScreenPrivacy.match(requireActivity().window, dialog?.window)
        dialog?.window?.let { w ->
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            WindowCompat.setDecorFitsSystemWindows(w, false)
            WindowCompat.getInsetsController(w, w.decorView).isAppearanceLightStatusBars = false
            WindowCompat.getInsetsController(w, w.decorView).isAppearanceLightNavigationBars = false
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        form = PersonForm(binding, editing = false)
        form.restoreState(savedInstanceState)
        // Back (arrow or system) asks before throwing away a typed name or phone
        val leave = {
            val typed = binding.save.isEnabled &&
                (binding.nameField.text.isNotBlank() || binding.phoneField.text.isNotBlank())
            if (typed) Discard.ask(requireContext()) { findNavController().navigateUp() } else findNavController().navigateUp()
        }
        binding.topBar.topBack.setOnClickListener { leave() }
        (dialog as? androidx.activity.ComponentDialog)?.onBackPressedDispatcher?.addCallback(viewLifecycleOwner) { leave() }
        binding.pickContact.setOnClickListener { openContacts() }
        // "Pick from contacts" was chosen before this screen opened: go to the picker right away (once)
        if (savedInstanceState == null && arguments?.getBoolean("fromContacts") == true) openContacts()
        // The opening balance amount is asked in a small sheet, not in a field that appears off screen
        form.askAmount = { title, current, onDone ->
            com.umar.tailly.ui.pickers.TaskPickers.textInput(this, title, getString(R.string.people_amount), current, getString(R.string.people_amount_done), numeric = true, onDone = onDone)
        }
        // The form was restored before the sheet was wired up: draw it again so the inline field stays hidden
        form.select(form.opening)
        binding.save.setOnClickListener { save() }
    }

    /** The phone's own contact picker. Tailly only gets the one contact picked, and needs no permission. */
    private fun openContacts() {
        try {
            pickContact.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
        } catch (e: ActivityNotFoundException) {
            Snackbar.make(binding.root, R.string.people_no_contacts_app, Snackbar.LENGTH_SHORT).show()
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
        val r = form.result() ?: return
        binding.save.isEnabled = false
        val app = requireContext().app
        val nav = findNavController()
        val fromSheet = nav.previousBackStackEntry?.destination is FloatingWindow
        lifecycleScope.launch {
            val id = app.peopleRepository.addPersonWithOpening(r.name, r.phone, r.opening, r.amountPaisa)
            if (fromSheet) {
                nav.previousBackStackEntry?.savedStateHandle?.set("newPersonId", id)
                nav.navigateUp()
            } else {
                PeopleEvents.postMessage(id, getString(R.string.people_added, Names.firstWord(r.name)))
                nav.navigate(
                    R.id.nav_person,
                    bundleOf("personId" to id),
                    NavOptions.Builder()
                        .setPopUpTo(R.id.nav_new_person, true)
                        .setEnterAnim(R.anim.fade_in).setPopExitAnim(R.anim.slide_out_right)
                        .build(),
                )
            }
        }
    }
}
