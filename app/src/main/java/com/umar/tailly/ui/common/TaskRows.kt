package com.umar.tailly.ui.common

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.umar.tailly.R
import com.umar.tailly.data.local.Task
import com.umar.tailly.databinding.ItemTaskRowBinding

/** TaskRow (Figma 92:3502), shared by Home › Today and the Tasks lists. Callers work out the meta text. */
object TaskRows {

    fun create(
        inflater: LayoutInflater,
        parent: ViewGroup,
        task: Task,
        meta: String,
        metaIsError: Boolean,
        hidden: Boolean,
        showStar: Boolean,
        onCheck: (Task) -> Unit,
    ): View {
        val row = ItemTaskRowBinding.inflate(inflater, parent, false)
        val ctx = parent.context
        val done = task.completedAt != null
        val subtask = task.parentId != null

        row.taskTitle.text = task.title
        row.taskMeta.text = meta
        row.taskMeta.isVisible = meta.isNotBlank()
        row.taskMeta.setTextColor(ContextCompat.getColor(ctx, when {
            done -> R.color.text_tertiary
            metaIsError -> R.color.status_error_text
            else -> R.color.text_secondary
        }))
        // Subtasks: indented 36, regular weight. Done: muted text.
        if (subtask) {
            row.root.updatePadding(left = ctx.dp(36))
            row.taskTitle.typeface = ResourcesCompat.getFont(ctx, R.font.geist_regular)
        }
        if (done) row.taskTitle.setTextColor(ContextCompat.getColor(ctx, R.color.text_tertiary))

        row.taskCheck.setBackgroundResource(if (done) R.drawable.bg_checkbox_checked else R.drawable.bg_checkbox)
        row.taskCheck.setImageResource(if (done) R.drawable.ic_check else 0)
        row.taskCheck.setOnClickListener { onCheck(task) }

        row.taskStar.isVisible = showStar && task.isStarred && !done

        val amount = task.amountPaisa
        row.taskAmount.isVisible = amount != null && !done
        if (amount != null) row.taskAmount.text = if (task.moneyIn) MoneyFormat.moneyIn(amount, hidden) else MoneyFormat.moneyOut(amount, hidden)
        return row.root
    }
}
