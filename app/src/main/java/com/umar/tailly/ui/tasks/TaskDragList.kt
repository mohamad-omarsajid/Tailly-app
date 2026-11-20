package com.umar.tailly.ui.tasks

import com.umar.tailly.ui.common.dpF
import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import com.umar.tailly.R

/**
 * The open tasks of a list, with drag to reorder (Figma "Tasks · Reordering" 263:12279).
 * Rows whose tag is a task id (Long) can be dragged: long-press lifts the row (bg/subtle card, tilted),
 * it follows the finger, and on release [onDrop] gets (dragged id, id of the row it was dropped on).
 * Rows without a tag (subtasks) are not draggable and are never drop targets.
 */
class TaskDragList @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {

    var onDrop: ((from: Long, to: Long) -> Unit)? = null

    /** Called when a drag ends (dropped or cancelled), so a re-render held back during the drag can run. */
    var onDragEnd: (() -> Unit)? = null

    private var dragged: View? = null
    private var lastY = 0f
    private var startY = 0f
    private var savedBackground: android.graphics.drawable.Drawable? = null

    val isDragging get() = dragged != null

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        lastY = ev.y
        return super.dispatchTouchEvent(ev)
    }

    /** Lift [row] under the finger. Call from the row's long-click listener. */
    fun startDrag(row: View) {
        if (row.tag !is Long || dragged != null) return
        dragged = row
        startY = lastY
        savedBackground = row.background
        row.setBackgroundResource(R.drawable.tasks_bg_dragging)
        row.translationZ = dpF(8f)
        row.rotation = -1.5f
        row.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        parent?.requestDisallowInterceptTouchEvent(true)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        val row = dragged ?: return super.onInterceptTouchEvent(ev)
        // Released without moving: the intercepted event never reaches onTouchEvent, so finish here.
        when (ev.actionMasked) {
            MotionEvent.ACTION_UP -> finish(row, drop = true)
            MotionEvent.ACTION_CANCEL -> finish(row, drop = false)
        }
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val row = dragged ?: return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                row.translationY = event.y - startY
            }
            MotionEvent.ACTION_UP -> finish(row, drop = true)
            MotionEvent.ACTION_CANCEL -> finish(row, drop = false)
        }
        return true
    }

    private fun finish(row: View, drop: Boolean) {
        val center = row.top + row.translationY + row.height / 2f
        dragged = null
        row.translationY = 0f
        row.translationZ = 0f
        row.rotation = 0f
        row.background = savedBackground
        val from = row.tag as Long
        if (drop) {
            val targets = (0 until childCount).map { getChildAt(it) }.filter { it.tag is Long }
            // The task (with its subtasks under it) whose block the row's centre ended up in
            val target = targets.lastOrNull { it.top <= center } ?: targets.firstOrNull()
            val to = target?.tag as? Long
            if (to != null && to != from) onDrop?.invoke(from, to)
        }
        onDragEnd?.invoke()
    }
}
