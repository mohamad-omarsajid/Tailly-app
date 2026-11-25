package com.umar.tailly.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.umar.tailly.app
import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.AccountColour
import com.umar.tailly.data.local.AccountType
import com.umar.tailly.data.local.AppDatabase
import com.umar.tailly.data.local.Category
import com.umar.tailly.data.local.DB_VERSION
import com.umar.tailly.data.local.CategoryKind
import com.umar.tailly.data.local.Debt
import com.umar.tailly.data.local.DebtDirection
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.Installment
import com.umar.tailly.data.local.Person
import com.umar.tailly.data.local.ReminderOption
import com.umar.tailly.data.local.Task
import com.umar.tailly.data.local.TaskList
import com.umar.tailly.data.profile.ProfileStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/** What a restore found in the chosen file. */
sealed interface RestoreResult {
    data object Restored : RestoreResult
    /** Figma "Restore, not a Tailly backup". */
    data object NotATaillyBackup : RestoreResult
    data class Failed(val reason: String) : RestoreResult
}

/**
 * Backup and restore (Figma "Settings · Backup and restore", "First launch · Restore from a backup").
 * One file with everything: entries, accounts, people, debts, tasks, categories and settings.
 * The API is FIXED (first launch and settings both call it). Owned by the Settings area, which implements it.
 *
 * The file is JSON: { "format": "tailly-backup", "version": 1, "dbVersion": 6, "createdAt": ..., "settings": {...},
 * "accounts": [...], "categories": [...], "people": [...], "debts": [...], "installments": [...],
 * "entries": [...], "taskLists": [...], "tasks": [...] }. Row IDs are kept, so links between rows survive.
 * A missing COLUMN gets its default, so files from older versions still load.
 * A missing accounts list, or a file with no rows at all, is refused: restoring it would only wipe the phone.
 */
object Backup {

    const val FORMAT = "tailly-backup"
    const val VERSION = 1

    /** Suggested file name for the save dialog, e.g. "Tailly backup 2026-11-20.tailly". */
    fun suggestedName(): String = "Tailly backup ${LocalDate.now()}.tailly"

    /** Suggested file name for Export CSV. */
    fun suggestedCsvName(): String = "Tailly entries ${LocalDate.now()}.csv"

    /** Writes a backup to [uri] (from ACTION_CREATE_DOCUMENT). Returns true when saved. */
    suspend fun write(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        try {
            val text = snapshot(context).toString()
            writeText(context, uri, text)
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Biggest file restore will read. Years of entries make a backup of a few MB; a photo or video
     * picked by mistake is much bigger. The text is held in memory a few times while it's read, so keep this low.
     */
    private const val MAX_BACKUP_BYTES = 10L * 1024 * 1024

    /** Replaces this phone's data with the backup at [uri] (from ACTION_OPEN_DOCUMENT). */
    suspend fun restore(context: Context, uri: Uri): RestoreResult = withContext(Dispatchers.IO) {
        // Read the whole file before touching anything.
        val text = try {
            context.contentResolver.openInputStream(uri)?.use { readLimited(it) }
        } catch (e: Exception) {
            null
        } ?: return@withContext RestoreResult.Failed("The file couldn't be read, or it is too large to be a backup.")
        restoreText(context, text)
    }

    /**
     * The copy Tailly saved just before the last restore, or null when there has never been one.
     * It lives in the app's own storage; [restoreSafetyCopy] is how the user gets it back.
     */
    fun lastSafetyCopy(context: Context): File? =
        safetyDir(context).listFiles()?.maxByOrNull { it.lastModified() }

    /** Undoes the last restore: puts back the data that was on the phone before it. */
    suspend fun restoreSafetyCopy(context: Context): RestoreResult = withContext(Dispatchers.IO) {
        val file = lastSafetyCopy(context)
            ?: return@withContext RestoreResult.Failed("There is no earlier copy to go back to.")
        val text = try {
            file.readText()
        } catch (e: Exception) {
            return@withContext RestoreResult.Failed("The earlier copy couldn't be read.")
        }
        restoreText(context, text)
    }

    /**
     * The restore itself. NonCancellable: once it starts it always finishes, even if the screen that
     * asked for it is rotated or closed, so the phone is never left half restored.
     */
    private suspend fun restoreText(context: Context, text: String): RestoreResult =
        withContext(Dispatchers.IO + NonCancellable) {
            // 1. Check the file. Nothing on the phone has been touched yet.
            val data = when (val parsed = BackupJson.parse(text)) {
                is BackupJson.Parsed.Ok -> parsed.data
                BackupJson.Parsed.NotTailly -> return@withContext RestoreResult.NotATaillyBackup
                BackupJson.Parsed.Empty -> return@withContext RestoreResult.Failed("This backup has nothing in it.")
                is BackupJson.Parsed.TooNew ->
                    return@withContext RestoreResult.Failed("It was made by a newer version of Tailly. Update the app first.")
            }

            // 2. Safety copy of what's on the phone now. No copy, no restore.
            //    A phone with nothing logged yet (first launch) has nothing worth going back to, so no copy then.
            try {
                val current = currentData(context)
                if (current.hasUserData) {
                    val dir = safetyDir(context).apply { mkdirs() }
                    val json = BackupJson.toJson(current, dbVersion = DB_VERSION, createdAt = System.currentTimeMillis())
                    File(dir, "before-restore-${System.currentTimeMillis()}.tailly").writeText(json.toString())
                    // Keep the five newest safety copies
                    dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(5)?.forEach { it.delete() }
                }
            } catch (e: Exception) {
                return@withContext RestoreResult.Failed("A copy of your current data couldn't be saved, so nothing was changed.")
            }

            // 3. Replace everything in one transaction: all or nothing.
            val db = context.app.database
            try {
                db.withTransaction { replaceAll(db, data) }
            } catch (e: Exception) {
                // The transaction rolled back: the phone still has exactly what it had before.
                return@withContext RestoreResult.Failed("Something in the file doesn't fit together, so nothing was changed.")
            }

            // 4. Settings last (DataStore, not part of the database transaction).
            try {
                applySettings(context.app.profileStore, data.settings)
            } catch (_: Exception) {
                // Data is restored; a setting that didn't apply keeps its current value.
            }
            RestoreResult.Restored
        }

    private fun safetyDir(context: Context) = File(context.filesDir, "backups")

    /** Reads a stream as text, or returns null as soon as it is bigger than [MAX_BACKUP_BYTES]. */
    private fun readLimited(stream: java.io.InputStream): String? {
        val out = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        while (true) {
            val read = stream.read(chunk)
            if (read < 0) break
            out.write(chunk, 0, read)
            if (out.size() > MAX_BACKUP_BYTES) return null
        }
        return out.toString(Charsets.UTF_8.name())
    }

    /** Figma "Export CSV": every entry as a CSV for Excel / Google Sheets. Returns true when saved. */
    suspend fun exportCsv(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val db = context.app.database
            val entries = db.entryDao().observeAll().first()
            val accounts = db.accountDao().observeAll().first().associate { it.id to it.name }
            val categories = db.categoryDao().observeAll().first().associate { it.id to it.name }
            val people = db.personDao().observeAll().first().associate { it.id to it.name }
            val text = BackupCsv.build(entries, accounts, categories, people)
            writeText(context, uri, text)
        } catch (e: Exception) {
            false
        }
    }

    /** How many entries Export CSV writes (for "Exported 312 entries to Google Drive."). */
    suspend fun entryCount(context: Context): Int = withContext(Dispatchers.IO) {
        context.app.database.entryDao().observeAll().first().size
    }

    /**
     * A short name for where a document lives, from its provider: "Google Drive", "Downloads", "This phone"...
     * null when the provider can't be named.
     */
    fun placeName(context: Context, uri: Uri): String? {
        val authority = uri.authority ?: return null
        return when {
            authority.startsWith("com.google.android.apps.docs") -> "Google Drive"
            authority == "com.android.providers.downloads.documents" -> "Downloads"
            authority == "com.android.externalstorage.documents" -> "This phone"
            else -> try {
                context.packageManager.resolveContentProvider(authority, 0)
                    ?.loadLabel(context.packageManager)?.toString()?.takeIf { it.isNotBlank() }
            } catch (e: Exception) {
                null
            }
        }
    }

    // ───────────────────────────── internals ─────────────────────────────

    private fun writeText(context: Context, uri: Uri, text: String): Boolean {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val resolver = context.contentResolver
        val stream = try {
            resolver.openOutputStream(uri, "wt")
        } catch (e: Exception) {
            // Some providers don't support truncate mode
            resolver.openOutputStream(uri, "w")
        } ?: return false
        stream.use {
            it.write(bytes)
            it.flush()
        }
        return true
    }

    /** Everything on the phone right now, as the text of a backup file (AutoBackup writes it into the folder). */
    internal suspend fun snapshotText(context: Context): String = snapshot(context).toString()

    /** Everything on the phone right now, as the backup JSON. */
    private suspend fun snapshot(context: Context): JSONObject =
        BackupJson.toJson(currentData(context), dbVersion = DB_VERSION, createdAt = System.currentTimeMillis())

    /** Everything on the phone right now, as rows. */
    private suspend fun currentData(context: Context): BackupData {
        val app = context.app
        val db = app.database
        val debts = db.debtDao().observeAll().first()
        return BackupData(
            settings = readSettings(app.profileStore),
            accounts = db.accountDao().observeAll().first(),
            categories = db.categoryDao().observeAll().first(),
            people = db.personDao().observeAll().first(),
            debts = debts.map { it.debt },
            installments = debts.flatMap { it.installments },
            entries = db.entryDao().observeAll().first(),
            taskLists = db.taskDao().observeAllLists().first(),
            tasks = db.taskDao().observeAll().first(),
        )
    }


    private suspend fun replaceAll(db: AppDatabase, data: BackupData) {
        val sql = db.openHelper.writableDatabase
        // Children first, so no foreign key is ever left pointing at nothing
        listOf("tasks", "task_lists", "entries", "installments", "debts", "people", "categories", "accounts")
            .forEach { sql.execSQL("DELETE FROM `$it`") }

        data.accounts.forEach { db.accountDao().insert(it) }
        data.categories.forEach { db.categoryDao().insert(it) }
        data.people.forEach { db.personDao().insert(it) }
        data.debts.forEach { db.debtDao().insertDebt(it) }
        if (data.installments.isNotEmpty()) db.debtDao().insertInstallments(data.installments)
        data.entries.forEach { db.entryDao().insert(it) }
        data.taskLists.forEach { db.taskDao().insertList(it) }
        BackupJson.parentsFirst(data.tasks).forEach { db.taskDao().insert(it) }
    }

    private suspend fun readSettings(store: ProfileStore): BackupSettings = BackupSettings(
        name = store.profile.first()?.name,
        currency = store.currency.first(),
        amountsHidden = store.amountsHidden.first(),
        holdBackMustPays = store.holdBackMustPays.first(),
        notifyReminders = store.notifyReminders.first(),
        notifyMoneyTasks = store.notifyMoneyTasks.first(),
        notifyBalanceCheck = store.notifyBalanceCheck.first(),
        nightReminder = store.nightReminder.first(),
        nightReminderTimes = store.nightReminderTimes.first(),
        balanceCheckDay = store.balanceCheckDay.first(),
        spendingLimitPaisa = store.spendingLimitPaisa.first(),
    )

    private suspend fun applySettings(store: ProfileStore, s: BackupSettings) {
        s.name?.takeIf { it.isNotBlank() }?.let { store.setName(it) }
        s.currency?.let { store.setCurrency(it) }
        s.amountsHidden?.let { store.setAmountsHidden(it) }
        s.holdBackMustPays?.let { store.setHoldBackMustPays(it) }
        s.notifyReminders?.let { store.setNotifyReminders(it) }
        s.notifyMoneyTasks?.let { store.setNotifyMoneyTasks(it) }
        s.notifyBalanceCheck?.let { store.setNotifyBalanceCheck(it) }
        s.nightReminder?.let { store.setNightReminder(it) }
        s.nightReminderTimes?.let { store.setNightReminderTimes(it) }
        s.balanceCheckDay?.let { store.setBalanceCheckDay(it) }
        if (s.hasSpendingLimit) store.setSpendingLimit(s.spendingLimitPaisa)
    }
}

/** Settings that travel with a backup. PIN, lock state, photo and "last backup" stay on the phone. */
data class BackupSettings(
    val name: String? = null,
    val currency: String? = null,
    val amountsHidden: Boolean? = null,
    val holdBackMustPays: Boolean? = null,
    val notifyReminders: Boolean? = null,
    val notifyMoneyTasks: Boolean? = null,
    val notifyBalanceCheck: Boolean? = null,
    val nightReminder: Boolean? = null,
    /** Minutes after midnight for each daily reminder. */
    val nightReminderTimes: List<Int>? = null,
    val balanceCheckDay: Int? = null,
    val spendingLimitPaisa: Long? = null,
    /** False when the file had no "spendingLimitPaisa" key at all (then the current limit is kept). */
    val hasSpendingLimit: Boolean = true,
)

/** Every table, as plain rows. */
data class BackupData(
    val settings: BackupSettings,
    val accounts: List<Account>,
    val categories: List<Category>,
    val people: List<Person>,
    val debts: List<Debt>,
    val installments: List<Installment>,
    val entries: List<Entry>,
    val taskLists: List<TaskList>,
    val tasks: List<Task>,
) {
    /** No rows in any table. */
    val isEmpty: Boolean
        get() = accounts.isEmpty() && categories.isEmpty() && people.isEmpty() && debts.isEmpty() &&
            installments.isEmpty() && entries.isEmpty() && taskLists.isEmpty() && tasks.isEmpty()

    /**
     * Something the user logged themselves. A brand-new install already has starter accounts,
     * categories and one task list, so those alone don't count.
     */
    val hasUserData: Boolean
        get() = entries.isNotEmpty() || people.isNotEmpty() || debts.isNotEmpty() || tasks.isNotEmpty()
}

/** JSON <-> rows. No Android context needed. */
object BackupJson {

    sealed interface Parsed {
        data class Ok(val data: BackupData) : Parsed
        data object NotTailly : Parsed
        /** A Tailly file with no accounts list or no rows at all: restoring it would only delete everything. */
        data object Empty : Parsed
        data class TooNew(val version: Int) : Parsed
    }

    fun toJson(data: BackupData, dbVersion: Int, createdAt: Long): JSONObject = JSONObject().apply {
        put("format", Backup.FORMAT)
        put("version", Backup.VERSION)
        put("dbVersion", dbVersion)
        put("createdAt", createdAt)
        put("settings", settingsJson(data.settings))
        put("accounts", JSONArray(data.accounts.map(::accountJson)))
        put("categories", JSONArray(data.categories.map(::categoryJson)))
        put("people", JSONArray(data.people.map(::personJson)))
        put("debts", JSONArray(data.debts.map(::debtJson)))
        put("installments", JSONArray(data.installments.map(::installmentJson)))
        put("entries", JSONArray(data.entries.map(::entryJson)))
        put("taskLists", JSONArray(data.taskLists.map(::taskListJson)))
        put("tasks", JSONArray(data.tasks.map(::taskJson)))
    }

    /** Reads a whole file. Anything that isn't our JSON is [Parsed.NotTailly]. */
    fun parse(text: String): Parsed {
        val root = try {
            JSONObject(text.trimStart('\uFEFF'))
        } catch (e: Exception) {
            return Parsed.NotTailly
        }
        if (root.optString("format") != Backup.FORMAT) return Parsed.NotTailly
        val version = root.optInt("version", 1)
        if (version > Backup.VERSION) return Parsed.TooNew(version)
        // Made with a newer database design than this app knows: it may hold columns we would silently drop
        val dbVersion = root.optInt("dbVersion", 1)
        if (dbVersion > DB_VERSION) return Parsed.TooNew(dbVersion)
        // Every real backup has an accounts list. Without it, restore would delete everything and add nothing.
        if (root.optJSONArray("accounts") == null) return Parsed.Empty
        return try {
            val data =
                BackupData(
                    settings = readSettings(root.optJSONObject("settings") ?: JSONObject()),
                    accounts = root.list("accounts", ::readAccount),
                    categories = root.list("categories", ::readCategory),
                    people = root.list("people", ::readPerson),
                    debts = root.list("debts", ::readDebt),
                    installments = root.list("installments", ::readInstallment),
                    entries = root.list("entries", ::readEntry),
                    taskLists = root.list("taskLists", ::readTaskList),
                    tasks = root.list("tasks", ::readTask),
                )
            if (data.isEmpty) Parsed.Empty else Parsed.Ok(data)
        } catch (e: Exception) {
            // Right format name but broken rows: still not something we can restore
            Parsed.NotTailly
        }
    }

    /** Tasks ordered so every subtask comes after its parent (foreign key on parentId). */
    fun parentsFirst(tasks: List<Task>): List<Task> {
        val ids = tasks.map { it.id }.toSet()
        val placed = HashSet<Long>()
        val out = ArrayList<Task>(tasks.size)
        var remaining = tasks
        while (remaining.isNotEmpty()) {
            val (ready, waiting) = remaining.partition { t ->
                val p = t.parentId
                p == null || p in placed || p !in ids
            }
            // A parent that never appears (or a loop): drop the link rather than lose the task
            val next = if (ready.isEmpty()) waiting.map { it.copy(parentId = null) } else ready
            next.forEach { placed += it.id; out += it }
            remaining = if (ready.isEmpty()) emptyList() else waiting
        }
        return out
    }

    // ── helpers ──

    private fun <T> JSONObject.list(key: String, read: (JSONObject) -> T): List<T> {
        val array = optJSONArray(key) ?: return emptyList()
        return (0 until array.length()).map { read(array.getJSONObject(it)) }
    }

    private fun Any?.orNull(): Any = this ?: JSONObject.NULL
    private fun JSONObject.longOrNull(key: String): Long? = if (has(key) && !isNull(key)) getLong(key) else null
    private fun JSONObject.intOrNull(key: String): Int? = if (has(key) && !isNull(key)) getInt(key) else null
    private fun JSONObject.boolOrNull(key: String): Boolean? = if (has(key) && !isNull(key)) getBoolean(key) else null
    private fun JSONObject.stringOrNull(key: String): String? = if (has(key) && !isNull(key)) getString(key) else null
    private fun JSONObject.str(key: String, default: String = ""): String = stringOrNull(key) ?: default
    private fun JSONObject.date(key: String): LocalDate? = longOrNull(key)?.let { LocalDate.ofEpochDay(it) }
    private inline fun <reified E : Enum<E>> JSONObject.enumOrNull(key: String): E? =
        stringOrNull(key)?.let { name -> enumValues<E>().firstOrNull { it.name == name } }
    private inline fun <reified E : Enum<E>> JSONObject.enum(key: String, default: E): E = enumOrNull<E>(key) ?: default

    // ── settings ──

    private fun settingsJson(s: BackupSettings) = JSONObject().apply {
        put("name", s.name.orNull())
        put("currency", s.currency.orNull())
        put("amountsHidden", s.amountsHidden.orNull())
        put("holdBackMustPays", s.holdBackMustPays.orNull())
        put("notifyReminders", s.notifyReminders.orNull())
        put("notifyMoneyTasks", s.notifyMoneyTasks.orNull())
        put("notifyBalanceCheck", s.notifyBalanceCheck.orNull())
        put("nightReminder", s.nightReminder.orNull())
        put("nightReminderTimes", s.nightReminderTimes?.let { JSONArray(it) }.orNull())
        put("balanceCheckDay", s.balanceCheckDay.orNull())
        put("spendingLimitPaisa", s.spendingLimitPaisa.orNull())
    }

    private fun readSettings(o: JSONObject) = BackupSettings(
        name = o.stringOrNull("name"),
        currency = o.stringOrNull("currency"),
        amountsHidden = o.boolOrNull("amountsHidden"),
        holdBackMustPays = o.boolOrNull("holdBackMustPays"),
        notifyReminders = o.boolOrNull("notifyReminders"),
        notifyMoneyTasks = o.boolOrNull("notifyMoneyTasks"),
        notifyBalanceCheck = o.boolOrNull("notifyBalanceCheck"),
        nightReminder = o.boolOrNull("nightReminder"),
        // Older backups have one time under "nightReminderMinutes"
        nightReminderTimes = o.optJSONArray("nightReminderTimes")?.let { a -> (0 until a.length()).map { a.getInt(it) } }
            ?: o.intOrNull("nightReminderMinutes")?.let { listOf(it) },
        balanceCheckDay = o.intOrNull("balanceCheckDay"),
        spendingLimitPaisa = o.longOrNull("spendingLimitPaisa"),
        hasSpendingLimit = o.has("spendingLimitPaisa"),
    )

    // ── tables ──

    private fun accountJson(a: Account) = JSONObject().apply {
        put("id", a.id); put("name", a.name); put("type", a.type.name)
        put("openingBalancePaisa", a.openingBalancePaisa); put("isArchived", a.isArchived)
        put("colour", a.colour.name); put("numberLabel", a.numberLabel)
        put("lastCheckedOn", a.lastCheckedOn?.toEpochDay().orNull()); put("icon", a.icon.orNull())
        put("usedFor", a.usedFor); put("note", a.note)
        put("mobileNumber", a.mobileNumber); put("accountNumber", a.accountNumber); put("iban", a.iban)
    }

    private fun readAccount(o: JSONObject) = Account(
        id = o.getLong("id"),
        name = o.str("name"),
        type = o.enum("type", AccountType.CASH),
        openingBalancePaisa = o.longOrNull("openingBalancePaisa") ?: 0,
        isArchived = o.boolOrNull("isArchived") ?: false,
        colour = o.enum("colour", AccountColour.ORANGE),
        numberLabel = o.str("numberLabel"),
        lastCheckedOn = o.date("lastCheckedOn"),
        icon = o.stringOrNull("icon"),
        usedFor = o.str("usedFor"),
        note = o.str("note"),
        mobileNumber = o.str("mobileNumber"),
        accountNumber = o.str("accountNumber"),
        iban = o.str("iban"),
    )

    private fun categoryJson(c: Category) = JSONObject().apply {
        put("id", c.id); put("name", c.name); put("kind", c.kind.name); put("sortOrder", c.sortOrder)
        put("isArchived", c.isArchived); put("icon", c.icon.orNull()); put("showInQuickAdd", c.showInQuickAdd)
    }

    private fun readCategory(o: JSONObject) = Category(
        id = o.getLong("id"),
        name = o.str("name"),
        kind = o.enum("kind", CategoryKind.EXPENSE),
        sortOrder = o.intOrNull("sortOrder") ?: 0,
        isArchived = o.boolOrNull("isArchived") ?: false,
        icon = o.stringOrNull("icon"),
        showInQuickAdd = o.boolOrNull("showInQuickAdd") ?: false,
    )

    private fun personJson(p: Person) = JSONObject().apply {
        put("id", p.id); put("name", p.name); put("phone", p.phone); put("note", p.note)
        put("isArchived", p.isArchived); put("createdAt", p.createdAt)
    }

    private fun readPerson(o: JSONObject) = Person(
        id = o.getLong("id"),
        name = o.str("name"),
        phone = o.str("phone"),
        note = o.str("note"),
        isArchived = o.boolOrNull("isArchived") ?: false,
        createdAt = o.longOrNull("createdAt") ?: 0L,
    )

    private fun debtJson(d: Debt) = JSONObject().apply {
        put("id", d.id); put("personId", d.personId); put("direction", d.direction.name)
        put("principalPaisa", d.principalPaisa); put("startDate", d.startDate.toEpochDay())
        put("frequency", d.frequency?.name.orNull()); put("reminder", d.reminder.name)
        put("note", d.note); put("createdAt", d.createdAt)
    }

    private fun readDebt(o: JSONObject) = Debt(
        id = o.getLong("id"),
        personId = o.getLong("personId"),
        direction = o.enum("direction", DebtDirection.LENT),
        principalPaisa = o.longOrNull("principalPaisa") ?: 0,
        startDate = o.date("startDate") ?: LocalDate.ofEpochDay(0),
        frequency = o.enumOrNull<Frequency>("frequency"),
        reminder = o.enum("reminder", ReminderOption.NONE),
        note = o.str("note"),
        createdAt = o.longOrNull("createdAt") ?: 0L,
    )

    private fun installmentJson(i: Installment) = JSONObject().apply {
        put("id", i.id); put("debtId", i.debtId); put("number", i.number)
        put("dueDate", i.dueDate?.toEpochDay().orNull()); put("amountPaisa", i.amountPaisa)
    }

    private fun readInstallment(o: JSONObject) = Installment(
        id = o.getLong("id"),
        debtId = o.getLong("debtId"),
        number = o.intOrNull("number") ?: 1,
        dueDate = o.date("dueDate"),
        amountPaisa = o.longOrNull("amountPaisa") ?: 0,
    )

    private fun entryJson(e: Entry) = JSONObject().apply {
        put("id", e.id); put("type", e.type.name); put("amountPaisa", e.amountPaisa)
        put("date", e.date.toEpochDay()); put("accountId", e.accountId)
        put("toAccountId", e.toAccountId.orNull()); put("categoryId", e.categoryId.orNull())
        put("personId", e.personId.orNull()); put("debtId", e.debtId.orNull())
        put("title", e.title); put("note", e.note); put("createdAt", e.createdAt)
    }

    private fun readEntry(o: JSONObject) = Entry(
        id = o.getLong("id"),
        type = o.enumOrNull<EntryType>("type") ?: error("Unknown entry type"),
        amountPaisa = o.getLong("amountPaisa"),
        date = o.date("date") ?: error("Entry without a date"),
        accountId = o.getLong("accountId"),
        toAccountId = o.longOrNull("toAccountId"),
        categoryId = o.longOrNull("categoryId"),
        personId = o.longOrNull("personId"),
        debtId = o.longOrNull("debtId"),
        title = o.str("title"),
        note = o.str("note"),
        createdAt = o.longOrNull("createdAt") ?: 0L,
    )

    private fun taskListJson(l: TaskList) = JSONObject().apply {
        put("id", l.id); put("name", l.name); put("sortOrder", l.sortOrder); put("isArchived", l.isArchived)
    }

    private fun readTaskList(o: JSONObject) = TaskList(
        id = o.getLong("id"),
        name = o.str("name"),
        sortOrder = o.intOrNull("sortOrder") ?: 0,
        isArchived = o.boolOrNull("isArchived") ?: false,
    )

    private fun taskJson(t: Task) = JSONObject().apply {
        put("id", t.id); put("listId", t.listId); put("parentId", t.parentId.orNull())
        put("title", t.title); put("notes", t.notes); put("dueDate", t.dueDate?.toEpochDay().orNull())
        put("dueTimeMinutes", t.dueTimeMinutes.orNull()); put("reminder", t.reminder.name)
        put("isStarred", t.isStarred); put("completedAt", t.completedAt.orNull())
        put("sortOrder", t.sortOrder); put("createdAt", t.createdAt)
        put("amountPaisa", t.amountPaisa.orNull()); put("accountId", t.accountId.orNull())
        put("repeat", t.repeat?.name.orNull()); put("moneyIn", t.moneyIn)
        put("categoryId", t.categoryId.orNull()); put("personId", t.personId.orNull())
        put("lastDoneAt", t.lastDoneAt.orNull())
        put("repeatDay", t.repeatDay.orNull())
    }

    private fun readTask(o: JSONObject) = Task(
        id = o.getLong("id"),
        listId = o.getLong("listId"),
        parentId = o.longOrNull("parentId"),
        title = o.str("title"),
        notes = o.str("notes"),
        dueDate = o.date("dueDate"),
        dueTimeMinutes = o.intOrNull("dueTimeMinutes"),
        reminder = o.enum("reminder", ReminderOption.NONE),
        isStarred = o.boolOrNull("isStarred") ?: false,
        completedAt = o.longOrNull("completedAt"),
        sortOrder = o.intOrNull("sortOrder") ?: 0,
        createdAt = o.longOrNull("createdAt") ?: 0L,
        amountPaisa = o.longOrNull("amountPaisa"),
        accountId = o.longOrNull("accountId"),
        repeat = o.enumOrNull<Frequency>("repeat"),
        moneyIn = o.boolOrNull("moneyIn") ?: false,
        categoryId = o.longOrNull("categoryId"),
        personId = o.longOrNull("personId"),
        lastDoneAt = o.longOrNull("lastDoneAt"),
        repeatDay = o.intOrNull("repeatDay"),
    )
}

/** Export CSV: pure text building, unit-tested. */
object BackupCsv {

    const val HEADER = "date,type,title,amount,category,account,person,note"

    fun build(
        entries: List<Entry>,
        accounts: Map<Long, String>,
        categories: Map<Long, String>,
        people: Map<Long, String>,
    ): String = buildString {
        // BOM so Excel reads Urdu and other non-English names correctly
        append('\uFEFF')
        append(HEADER).append("\r\n")
        entries.sortedWith(compareBy<Entry> { it.date }.thenBy { it.id }).forEach { e ->
            val account = accounts[e.accountId].orEmpty() +
                (e.toAccountId?.let { " → " + accounts[it].orEmpty() } ?: "")
            listOf(
                e.date.toString(),
                typeLabel(e.type),
                e.title,
                decimal(e.amountPaisa),
                e.categoryId?.let { categories[it] }.orEmpty(),
                account,
                e.personId?.let { people[it] }.orEmpty(),
                e.note,
            ).joinTo(this, ",") { field(it) }
            append("\r\n")
        }
    }

    /** "Expense", "Paid back"... */
    fun typeLabel(type: EntryType): String = when (type) {
        EntryType.INCOME -> "Income"
        EntryType.EXPENSE -> "Expense"
        EntryType.LENT -> "Lent"
        EntryType.BORROWED -> "Borrowed"
        EntryType.GOT_BACK -> "Got back"
        EntryType.PAID_BACK -> "Paid back"
        EntryType.TRANSFER -> "Transfer"
        EntryType.ADJUSTMENT_IN -> "Adjustment in"
        EntryType.ADJUSTMENT_OUT -> "Adjustment out"
    }

    /** 15050 → "150.50", 100 → "1.00", −5 → "-0.05". Plain digits, no thousands separator, so sheets read it as a number. */
    fun decimal(paisa: Long): String {
        val sign = if (paisa < 0) "-" else ""
        val p = kotlin.math.abs(paisa)
        return "$sign${p / 100}.${(p % 100).toString().padStart(2, '0')}"
    }

    /** Quotes a field when it has a comma, quote, line break or edge spaces (RFC 4180). */
    fun field(value: String): String {
        val needsQuotes = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' } ||
            value.startsWith(" ") || value.endsWith(" ")
        return if (needsQuotes) "\"" + value.replace("\"", "\"\"") + "\"" else value
    }
}
