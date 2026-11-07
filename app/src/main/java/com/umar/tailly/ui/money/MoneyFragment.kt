package com.umar.tailly.ui.money

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import com.umar.tailly.R
import com.umar.tailly.databinding.FragmentMoneyBinding
import com.umar.tailly.ui.common.show

/**
 * Money tab.
 * Fragment(R.layout.fragment_money) tells Android which XML layout to show.
 * onViewCreated() runs once that layout is on screen: the right place to fill it in.
 */
class MoneyFragment : Fragment(R.layout.fragment_money) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = FragmentMoneyBinding.bind(view)

        binding.emptyState.show(
            icon = R.drawable.ic_wallet,
            title = R.string.money_empty_title,
            message = R.string.money_empty_message,
        )
    }
}
