package com.umar.tailly

import android.content.Intent

/** Release builds never add sample data. The real one is in src/debug. */
object DemoData {
    @Suppress("UNUSED_PARAMETER", "RedundantSuspendModifier")
    suspend fun seedIfRequested(app: TaillyApp, intent: Intent?): Boolean = false
}
