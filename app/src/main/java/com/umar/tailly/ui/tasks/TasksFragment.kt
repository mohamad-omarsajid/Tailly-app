package com.umar.tailly.ui.tasks

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import com.umar.tailly.R
import com.umar.tailly.databinding.FragmentTasksBinding
import com.umar.tailly.ui.common.show

/**
 * Tasks tab.
 * Fragment(R.layout.fragment_tasks) tells Android which XML layout to show.
 * onViewCreated() runs once that layout is on screen: the right place to fill it in.
 */
class TasksFragment : Fragment(R.layout.fragment_tasks) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = FragmentTasksBinding.bind(view)

        binding.emptyState.show(
            icon = R.drawable.ic_tasks,
            title = R.string.tasks_empty_title,
            message = R.string.tasks_empty_message,
        )
    }
}
