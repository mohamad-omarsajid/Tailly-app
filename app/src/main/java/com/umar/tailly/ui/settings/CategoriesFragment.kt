package com.umar.tailly.ui.settings

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.local.Category
import com.umar.tailly.data.local.CategoryKind
import com.umar.tailly.databinding.SettingsCategoriesBinding
import com.umar.tailly.databinding.SettingsCategoryRowBinding
import com.umar.tailly.ui.common.Routes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

/**
 * Settings · Categories (220:7516). Expense / Income tabs; Quick categories (chips on Home and in Add entry)
 * in the first card, the rest under "More". The switch moves a category between the cards.
 * Drag the handle to reorder inside a card; tap a row to edit it; + makes a new one.
 */
class CategoriesFragment : Fragment(R.layout.settings_categories) {

    private var _binding: SettingsCategoriesBinding? = null
    private val binding get() = _binding!!

    private val kind = MutableStateFlow(CategoryKind.EXPENSE)
    private lateinit var quick: CategoryAdapter
    private lateinit var more: CategoryAdapter

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = SettingsCategoriesBinding.bind(view)
        savedInstanceState?.getString("kind")?.let { kind.value = CategoryKind.valueOf(it) }

        settingsInsets(binding.scroll, binding.content)
        binding.topBar.settings(this, getString(R.string.settings_categories), R.drawable.ic_plus) {
            findNavController().navigate(
                R.id.settingsCategoryEditFragment,
                bundleOf("categoryId" to -1L, "kind" to kind.value.name),
                Routes.slide,
            )
        }
        binding.topBar.topAction.contentDescription = getString(R.string.settings_new_category)
        binding.segmentExpense.setOnClickListener { kind.value = CategoryKind.EXPENSE }
        binding.segmentIncome.setOnClickListener { kind.value = CategoryKind.INCOME }

        quick = CategoryAdapter()
        more = CategoryAdapter()
        setUpList(binding.quickList, quick)
        setUpList(binding.moreList, more)

        val dao = requireContext().app.database.categoryDao()
        collectWhileStarted(kind) { showSegments(it) }
        collectWhileStarted(kind.flatMapLatest { dao.observe(it) }) { list ->
            quick.submit(list.filter { it.showInQuickAdd })
            more.submit(list.filterNot { it.showInQuickAdd })
            binding.quickCard.isVisible = quick.items.isNotEmpty()
            binding.moreCard.isVisible = more.items.isNotEmpty()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("kind", kind.value.name)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun showSegments(selected: CategoryKind) {
        fun style(view: android.widget.TextView, on: Boolean) {
            view.setBackgroundResource(if (on) R.drawable.bg_segment_selected else 0)
            view.setTextColor(ContextCompat.getColor(requireContext(), if (on) R.color.text_primary else R.color.text_secondary))
        }
        style(binding.segmentExpense, selected == CategoryKind.EXPENSE)
        style(binding.segmentIncome, selected == CategoryKind.INCOME)
    }

    private fun setUpList(list: RecyclerView, adapter: CategoryAdapter) {
        list.layoutManager = LinearLayoutManager(requireContext())
        list.adapter = adapter
        list.itemAnimator = null
        val helper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
            override fun isLongPressDragEnabled() = true
            override fun onMove(rv: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder): Boolean {
                adapter.move(from.bindingAdapterPosition, to.bindingAdapterPosition)
                return true
            }
            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit
            override fun clearView(rv: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(rv, viewHolder)
                saveOrder()
            }
        })
        helper.attachToRecyclerView(list)
        adapter.startDrag = { helper.startDrag(it) }
    }

    /** Quick ones first, then More, each in the order on screen. */
    private fun saveOrder() {
        val ordered = quick.items + more.items
        val dao = requireContext().app.database.categoryDao()
        viewLifecycleOwner.lifecycleScope.launch {
            ordered.forEachIndexed { index, c -> if (c.sortOrder != index) dao.update(c.copy(sortOrder = index)) }
        }
    }

    private fun setQuick(category: Category, on: Boolean) {
        val dao = requireContext().app.database.categoryDao()
        viewLifecycleOwner.lifecycleScope.launch {
            // Home has room for  spending tiles (plus "More"): a 5th would be on but never shown
            val quickNow = dao.observe(category.kind).first().count { it.showInQuickAdd && it.id != category.id }
            if (on && category.kind == CategoryKind.EXPENSE && quickNow >= QUICK_LIMIT) {
                quick.notifyDataSetChanged(); more.notifyDataSetChanged() // flip the switch back
                settingsSnackbar(getString(R.string.settings_quick_full, QUICK_LIMIT))
                return@launch
            }
            dao.update(category.copy(showInQuickAdd = on))
        }
    }

    private inner class CategoryAdapter : RecyclerView.Adapter<CategoryAdapter.Holder>() {
        var items: MutableList<Category> = mutableListOf()
        var startDrag: (RecyclerView.ViewHolder) -> Unit = {}

        @SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<Category>) {
            items = list.toMutableList()
            notifyDataSetChanged()
        }

        fun move(from: Int, to: Int) {
            if (from < 0 || to < 0) return
            val c = items.removeAt(from)
            items.add(to, c)
            notifyItemMoved(from, to)
        }

        inner class Holder(val row: SettingsCategoryRowBinding) : RecyclerView.ViewHolder(row.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val holder = Holder(SettingsCategoryRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))
            @Suppress("ClickableViewAccessibility")
            holder.row.categoryHandle.setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN) startDrag(holder)
                false
            }
            return holder
        }

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val c = items[position]
            val row = holder.row
            row.categoryName.text = c.name
            row.categoryIcon.setImageResource(SettingsUi.categoryIcon(row.root.context, c))
            row.categoryQuick.setOnCheckedChangeListener(null)
            row.categoryQuick.isChecked = c.showInQuickAdd
            row.categoryQuick.setOnCheckedChangeListener { _, on -> if (on != c.showInQuickAdd) setQuick(c, on) }
            row.root.setOnClickListener {
                findNavController().navigate(
                    R.id.settingsCategoryEditFragment,
                    bundleOf("categoryId" to c.id, "kind" to c.kind.name),
                    Routes.slide,
                )
            }
        }
    }
}

/** Home's Quick add row: this many spending tiles, then "More". */
const val QUICK_LIMIT = 4
