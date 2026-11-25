package com.umar.tailly.notify

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.fragment.app.Fragment
import com.umar.tailly.MainActivity
import com.umar.tailly.ui.common.Routes

/**
 * What a notification or a home screen widget asks the app to open when tapped.
 * MainActivity must hand its launch intent here (see the lead notes in the Voice area report):
 *
 *   // onCreate, once the main screen is ready (after the profile check), and in onNewIntent:
 *   TaillyLaunch.consume(intent)?.let { (open, id) ->
 *       if (open == TaillyLaunch.Open.TASKS) /* select the Tasks tab */
 *       else TaillyLaunch.route(currentFragment, open, id)
 *   }
 */
object TaillyLaunch {

    enum class Open { HOME, TASKS, ADD_ENTRY, QUICK_ADD_TASK, EDIT_TASK, LOG_MONEY_TASK, PERSON, BALANCE_CHECK }

    const val EXTRA_OPEN = "com.umar.tailly.extra.OPEN"
    const val EXTRA_ID = "com.umar.tailly.extra.OPEN_ID"

    fun intent(context: Context, open: Open, id: Long = -1L): Intent =
        Intent(context, MainActivity::class.java)
            .setAction("com.umar.tailly.action.OPEN_${open.name}")
            .putExtra(EXTRA_OPEN, open.name)
            .putExtra(EXTRA_ID, id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun pending(context: Context, open: Open, id: Long = -1L, requestCode: Int = open.ordinal): PendingIntent =
        PendingIntent.getActivity(
            context, requestCode, intent(context, open, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Reads (and removes, so a rotation doesn't open it twice) what the launch intent asks for. */
    fun consume(intent: Intent?): Pair<Open, Long>? {
        val name = intent?.getStringExtra(EXTRA_OPEN) ?: return null
        val id = intent.getLongExtra(EXTRA_ID, -1L)
        intent.removeExtra(EXTRA_OPEN)
        intent.removeExtra(EXTRA_ID)
        return runCatching { Open.valueOf(name) }.getOrNull()?.let { it to id }
    }

    /** Opens it from [host] (the fragment on screen). Returns false for HOME / TASKS (tab switches are MainActivity's). */
    fun route(host: Fragment, open: Open, id: Long): Boolean {
        when (open) {
            Open.ADD_ENTRY -> Routes.addEntry(host)
            Open.QUICK_ADD_TASK -> Routes.quickAddTask(host)
            Open.EDIT_TASK -> if (id > 0) Routes.editTask(host, id) else return false
            Open.LOG_MONEY_TASK -> if (id > 0) Routes.logMoneyTask(host, id) else return false
            Open.PERSON -> if (id > 0) Routes.person(host, id) else return false
            Open.BALANCE_CHECK -> Routes.balanceCheck(host)
            Open.HOME, Open.TASKS -> return false
        }
        return true
    }
}
