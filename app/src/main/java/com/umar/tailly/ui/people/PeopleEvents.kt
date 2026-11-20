package com.umar.tailly.ui.people

/**
 * One-shot messages between People screens ("Bilal added." is shown by the person screen New person opens).
 * Routes only carry ids, so the text waits here until that screen takes it.
 */
internal object PeopleEvents {
    private var pending: Pair<Long, String>? = null

    fun postMessage(personId: Long, message: String) {
        pending = personId to message
    }

    fun takeMessage(personId: Long): String? =
        pending?.takeIf { it.first == personId }?.second?.also { pending = null }
}
