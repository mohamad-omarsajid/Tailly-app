package com.umar.tailly

import android.app.Application
import android.content.Context
import com.umar.tailly.data.profile.ProfileStore
import com.umar.tailly.security.AppLock

/**
 * The Application class is created once, before any screen, and lives as long as the app.
 * It's our "container": it creates shared objects once so every screen uses the same one.
 * (Registered in AndroidManifest.xml with android:name=".TaillyApp". Forget that and this never runs.)
 */
class TaillyApp : Application() {

    lateinit var profileStore: ProfileStore
        private set

    override fun onCreate() {
        super.onCreate()
        profileStore = ProfileStore(this)
        AppLock.startWatching()
    }
}

/** Shortcut so any screen can write `app.profileStore`. */
val Context.app: TaillyApp
    get() = applicationContext as TaillyApp
