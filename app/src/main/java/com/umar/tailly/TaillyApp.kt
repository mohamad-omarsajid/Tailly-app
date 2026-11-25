package com.umar.tailly

import com.umar.tailly.data.EntrySaver
import android.app.Application
import android.content.Context
import com.umar.tailly.data.local.AppDatabase
import com.umar.tailly.data.money.MoneyRepository
import com.umar.tailly.data.people.PeopleRepository
import com.umar.tailly.data.profile.ProfileStore
import com.umar.tailly.data.tasks.TaskRepository
import com.umar.tailly.security.AppLock
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.widget.Widgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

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

    /**
     * The database. Screens never use it directly: they go through the repositories below, which are
     * the only code allowed to read and write tables. (ArchitectureTest fails the build if a screen does.)
     */
    val database: AppDatabase by lazy { AppDatabase.create(this) }
    val moneyRepository: MoneyRepository by lazy { MoneyRepository(database) }
    val peopleRepository: PeopleRepository by lazy { PeopleRepository(database) }
    val taskRepository: TaskRepository by lazy { TaskRepository(database) }

    /** Saves a new entry of any type (it needs all three repositories, so it gets all three). */
    val entrySaver: EntrySaver by lazy { EntrySaver(database, moneyRepository, peopleRepository, taskRepository) }

    /** Lives as long as the app: keeps MoneyFormat.currency in step with Settings › Currency. */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * The chosen currency code. Collecting it also updates MoneyFormat.currency before the value reaches you,
     * so a screen that adds this to its state flow redraws with the new code straight away.
     */
    val currency: Flow<String>
        get() = profileStore.currency.distinctUntilChanged().onEach { MoneyFormat.currency = it }

    override fun onCreate() {
        super.onCreate()
        profileStore = ProfileStore(this)
        AppLock.startWatching()
        com.umar.tailly.ui.common.Motion.init(this) // lite mode on low-memory phones
        // Amounts start hidden every time the app starts (Home's eye closed), like the cards. Showing them
        // with the eye lasts until the app is closed; it is never kept for the next start.
        appScope.launch {
            if (!profileStore.amountsHidden.first()) {
                profileStore.setAmountsHidden(true)
                Widgets.refresh(this@TaillyApp)
            }
        }
        appScope.launch {
            var first = true
            currency.collect {
                // Widgets draw the code too: redraw them when it changes (not on the first read)
                if (!first) Widgets.refresh(this@TaillyApp)
                first = false
            }
        }
    }
}

/** Shortcut so any screen can write `app.moneyRepository`. */
val Context.app: TaillyApp
    get() = applicationContext as TaillyApp
