package com.umar.tailly.ui.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.umar.tailly.ui.common.Routes

/**
 * The microphone permission, Figma style: Tailly explains first ("Use the microphone?"), then Android asks.
 * Once Android stops asking (denied twice / "Don't allow"), Tailly shows "Microphone is blocked" with
 * Open settings instead.
 */
object VoicePermission {

    private const val PREFS = "voice_permissions"

    fun hasMic(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** The SmartAddBox mic: open the voice sheet, or the right prompt first. */
    fun openVoice(host: Fragment) {
        val context = host.requireContext()
        when {
            hasMic(context) -> Routes.voice(host)
            // "Blocked" and "Android will ask again" (after "Only this time", or a reset) look the same from
            // here, so always let Android try first; the prompt switches to "Microphone is blocked" only when
            // Android really refuses without asking.
            else -> PermissionPromptSheet.show(host, PermissionPromptSheet.Kind.MIC_ASK)
        }
    }

    internal fun markAsked(context: Context, which: String) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(which, true).apply()

    internal fun wasAsked(context: Context, which: String) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(which, false)
}
