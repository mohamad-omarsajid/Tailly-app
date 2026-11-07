package com.umar.tailly

import android.app.Application
import android.content.Context
import com.umar.tailly.data.local.AppDatabase
import com.umar.tailly.data.money.MoneyRepository
import com.umar.tailly.data.people.PeopleRepository
import com.umar.tailly.data.profile.ProfileStore
import com.umar.tailly.data.tasks.TaskRepository
import com.umar.tailly.security.AppLock

/**
 * The Application class is created once, before any screen, and lives as long as the app.
 * It's our "container": it creates shared objects once so every screen uses the same one.
 * (Registered in AndroidManifest.xml with android:name=".TaillyApp". Forget that and this never runs.)
 *
 * "by lazy" = create it the first time someone asks for it, not at startup.
 * The database file is only opened when a screen actually needs it.
 */
class TaillyApp : Application() {

    lateinit var profileStore: ProfileStore
        private set

    val database: AppDatabase by lazy { AppDatabase.create(this) }
    val moneyRepository: MoneyRepository by lazy { MoneyRepository(database) }
    val peopleRepository: PeopleRepository by lazy { PeopleRepository(database) }
    val taskRepository: TaskRepository by lazy { TaskRepository(database) }

    override fun onCreate() {
        super.onCreate()
        profileStore = ProfileStore(this)
        AppLock.startWatching()
    }
}

/** Shortcut so any screen can write `app.moneyRepository`. */
val Context.app: TaillyApp
    get() = applicationContext as TaillyApp
