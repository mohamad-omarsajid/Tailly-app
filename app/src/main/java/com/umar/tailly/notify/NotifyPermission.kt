package com.umar.tailly.notify

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.fragment.app.Fragment
import com.umar.tailly.ui.voice.PermissionPromptSheet
import com.umar.tailly.ui.voice.VoicePermission

/**
 * Notifications permission, Figma style: "Turn on reminders?" first, then Android's dialog (Android 13+).
 * When Android won't ask any more, or notifications are off in Android settings: "Reminders are blocked".
 *
 * For Settings · Notifications: call [request] when a reminder switch is turned on and [enabled] is false.
 */
object NotifyPermission {

    fun enabled(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun request(host: Fragment, onResult: (granted: Boolean) -> Unit = {}) {
        val context = host.requireContext()
        if (enabled(context)) { onResult(true); return }
        host.childFragmentManager.setFragmentResultListener(PermissionPromptSheet.RESULT_NOTIFY, host.viewLifecycleOwner) { _, result ->
            val granted = result.getBoolean(PermissionPromptSheet.KEY_GRANTED)
            if (granted) Reminders.rescheduleAllAsync(context.applicationContext)
            onResult(granted)
        }
        val canAsk = Build.VERSION.SDK_INT >= 33 && !(
            VoicePermission.wasAsked(context, PermissionPromptSheet.NOTIFY) &&
                !host.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
            )
        PermissionPromptSheet.show(host, if (canAsk) PermissionPromptSheet.Kind.NOTIFY_ASK else PermissionPromptSheet.Kind.NOTIFY_BLOCKED)
    }
}
