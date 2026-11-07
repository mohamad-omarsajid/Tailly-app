package com.umar.tailly.ui.people

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import com.umar.tailly.R
import com.umar.tailly.databinding.FragmentPeopleBinding
import com.umar.tailly.ui.common.show

/**
 * People tab.
 * Fragment(R.layout.fragment_people) tells Android which XML layout to show.
 * onViewCreated() runs once that layout is on screen: the right place to fill it in.
 */
class PeopleFragment : Fragment(R.layout.fragment_people) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = FragmentPeopleBinding.bind(view)

        binding.emptyState.show(
            icon = R.drawable.ic_people,
            title = R.string.people_empty_title,
            message = R.string.people_empty_message,
        )
    }
}
