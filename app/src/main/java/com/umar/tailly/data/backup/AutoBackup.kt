package com.umar.tailly.data.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.umar.tailly.app
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Backups that happen by themselves, like a chat app's nightly backup.
 *
 * The user picks a FOLDER once (Settings › Backup and restore). From then on Tailly saves one file a day
 * into it, named by the date, and keeps the newest [KEEP]. Nothing is uploaded anywhere by Tailly: the
 * folder is on the phone (or wherever the user's file app puts it).
 *
 * Why a folder and not a file: Android only lets an app write where the user has pointed. Picking a
 * folder gives lasting permission to create and replace files inside it, so no dialog is needed again.
 */
object AutoBackup {

    /** How many daily files stay in the folder. Older ones are removed after each successful backup. */
    const val KEEP = 7

    private const val PREFIX = "Tailly backup "
    private const val SUFFIX = ".tailly"

    /** "Tailly backup 2026-11-26.tailly": one file per day, so backing up twice on a day replaces that day's file. */
    fun fileName(day: LocalDate): String = PREFIX + day + SUFFIX

    /** True for the files this feature made (never touch anything else the user keeps in the folder). */
    fun isOurs(name: String): Boolean = name.startsWith(PREFIX) && name.endsWith(SUFFIX)

    /**
     * Which of [names] to delete so that only the newest [KEEP] daily backups stay.
     * The date in the name sorts as text (2026-11-09 before 2026-11-26), so sorting names sorts by day.
     */
    fun toDelete(names: List<String>): List<String> =
        names.filter { isOurs(it) }.sortedDescending().drop(KEEP)

    /** Is a backup due? Once per calendar day. */
    fun isDue(lastBackupDay: LocalDate?, today: LocalDate): Boolean = lastBackupDay == null || lastBackupDay < today

    sealed interface Result {
        data class Saved(val folderName: String) : Result
        /** No folder has been picked yet. */
        data object NoFolder : Result
        /** The folder is gone, was moved, or Tailly lost permission to write in it. Ask the user to pick again. */
        data object FolderLost : Result
        data object Failed : Result
    }

    /** Remembers the folder the user picked and keeps permission to write in it after a restart. */
    suspend fun setFolder(context: Context, tree: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { context.contentResolver.takePersistableUriPermission(tree, flags) }
        context.app.profileStore.setBackupFolder(tree.toString())
    }

    /** The folder's name as the file app shows it ("Tailly backups", "Documents"), or null. */
    fun folderName(context: Context, folder: String?): String? {
        val tree = folder?.let(Uri::parse) ?: return null
        return runCatching {
            val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
    }

    /** The daily run: backs up only when the switch is on, a folder is set, and today has no backup yet. */
    suspend fun runIfDue(context: Context, today: LocalDate = LocalDate.now()): Result? {
        val store = context.app.profileStore
        if (!store.autoBackup.first() || store.backupFolder.first() == null) return null
        val last = store.lastAutoBackupDay.first()?.let(LocalDate::ofEpochDay)
        return if (isDue(last, today)) backUpNow(context, today) else null
    }

    /**
     * Writes today's backup into the folder now. NonCancellable: a backup that started always finishes,
     * even if the screen that asked for it closes (a half-written file would be worse than none).
     */
    suspend fun backUpNow(context: Context, today: LocalDate = LocalDate.now()): Result =
        withContext(Dispatchers.IO + NonCancellable) {
            val ctx = context.applicationContext
            val store = ctx.app.profileStore
            val tree = store.backupFolder.first()?.let(Uri::parse) ?: return@withContext Result.NoFolder
            val resolver = ctx.contentResolver
            try {
                val folderId = DocumentsContract.getTreeDocumentId(tree)
                val folder = DocumentsContract.buildDocumentUriUsingTree(tree, folderId)
                val existing = filesIn(ctx, tree)

                // Today's file: replace it if it is already there, otherwise make it
                val name = fileName(today)
                val target = existing[name]
                    ?: DocumentsContract.createDocument(resolver, folder, "application/octet-stream", name)
                    ?: return@withContext Result.FolderLost
                val text = Backup.snapshotText(ctx)
                val stream = resolver.openOutputStream(target, "wt") ?: return@withContext Result.FolderLost
                stream.use { it.write(text.toByteArray(Charsets.UTF_8)); it.flush() }

                // Tidy up: only after the new file is safely written
                toDelete((existing.keys + name).toList()).forEach { old ->
                    existing[old]?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
                }

                val shown = folderName(ctx, tree.toString()) ?: "your folder"
                store.setLastBackup(System.currentTimeMillis(), shown)
                store.setLastAutoBackupDay(today.toEpochDay())
                Result.Saved(shown)
            } catch (e: SecurityException) {
                // Permission to the folder was taken away (the folder was deleted, or storage was cleared)
                Result.FolderLost
            } catch (e: IllegalArgumentException) {
                // The folder no longer exists
                Result.FolderLost
            } catch (e: Exception) {
                Result.Failed
            }
        }

    /** The files in the folder, by name. */
    private fun filesIn(context: Context, tree: Uri): Map<String, Uri> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val found = LinkedHashMap<String, Uri>()
        context.contentResolver.query(children, columns, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                found[name] = DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
            }
        }
        return found
    }
}
