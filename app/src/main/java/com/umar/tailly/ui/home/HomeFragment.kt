package com.umar.tailly.ui.home

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import com.umar.tailly.R
import com.umar.tailly.databinding.FragmentHomeBinding
import com.umar.tailly.ui.common.show

/**
 * Home tab.
 * Fragment(R.layout.fragment_home) tells Android which XML layout to show.
 * onViewCreated() runs once that layout is on screen: the right place to fill it in.
 */
class HomeFragment : Fragment(R.layout.fragment_home) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = FragmentHomeBinding.bind(view)

        binding.emptyState.show(
            icon = R.drawable.ic_home,
            title = R.string.home_empty_title,
            message = R.string.home_empty_message,
        )
    }
}
