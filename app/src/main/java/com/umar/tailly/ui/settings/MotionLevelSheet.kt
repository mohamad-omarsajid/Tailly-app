package com.umar.tailly.ui.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.umar.tailly.R
import com.umar.tailly.databinding.SettingsMotionSheetBinding
import com.umar.tailly.ui.common.Motion
import com.umar.tailly.ui.common.Segments
import com.umar.tailly.ui.common.TaillySheet

/**
 * Settings · Animations. The four levels sit side by side (Off · Light · Full · Auto), lowest to highest,
 * with Auto last because it picks one of the others for you. Tapping a level applies it at once, so the
 * sheet itself shows what the level feels like. The line underneath says what the level does.
 */
class MotionLevelSheet : TaillySheet() {

    /** Called after every change, so the drawer row behind the sheet shows the new level. */
    var onChanged: (() -> Unit)? = null

    private var _b: SettingsMotionSheetBinding? = null
    private val b get() = _b!!

    /** The levels in the order they are drawn. */
    private val levels = listOf(Motion.Mode.OFF, Motion.Mode.LIGHT, Motion.Mode.FULL, Motion.Mode.AUTO)

    override fun onCreateContent(inflater: LayoutInflater, container: ViewGroup): View =
        SettingsMotionSheetBinding.inflate(inflater, container, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        title = getString(R.string.settings_animations)
        val segments = listOf(b.levelOff, b.levelLight, b.levelFull, b.levelAuto)
        segments.forEachIndexed { i, segment ->
            segment.setOnClickListener {
                Motion.setMode(requireContext(), levels[i])
                show(segments)
                onChanged?.invoke()
            }
        }
        show(segments)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    /** Moves the highlight to the saved level and explains it. */
    private fun show(segments: List<android.widget.TextView>) {
        Segments.select(segments, levels.indexOf(Motion.mode))
        b.levelNote.text = when (Motion.mode) {
            Motion.Mode.OFF -> getString(R.string.settings_animations_off_option)
            Motion.Mode.LIGHT -> getString(R.string.settings_animations_light_option)
            Motion.Mode.FULL -> getString(R.string.settings_animations_full_option)
            // Auto says which level it chose on this phone
            Motion.Mode.AUTO -> getString(R.string.settings_animations_auto_option) + " " + getString(
                R.string.settings_animations_auto_now,
                getString(if (Motion.lowEnd) R.string.settings_animations_light else R.string.settings_animations_full),
            )
        }
    }
}
