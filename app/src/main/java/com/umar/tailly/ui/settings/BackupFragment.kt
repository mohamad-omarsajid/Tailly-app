package com.umar.tailly.ui.settings

import kotlinx.coroutines.flow.first
import com.umar.tailly.data.backup.AutoBackup
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.backup.Backup
import com.umar.tailly.data.backup.RestoreResult
import com.umar.tailly.databinding.SettingsBackupBinding
import com.umar.tailly.ui.common.DateText
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Settings · Backup and restore (220:7942).
 *
 * Backup: the first "Back up now" asks where backups should be kept (a folder, picked once). After that
 * "Back up now" just saves there, and "Back up every day" lets Tailly do it by itself (AutoBackup).
 * "Save a copy somewhere else" is the old save dialog, for a one-off copy (for example to Google Drive).
 * "Backup didn't save" (253:11583), "Backup saved to ..." snackbar (284:19158).
 *
 * Restore from a file ("Restored..." 361:22224), and going back to the data from before the last restore.
 * Export: a ledger for a chosen period (LedgerExport).
 */
class BackupFragment : Fragment(R.layout.settings_backup) {

    private var _binding: SettingsBackupBinding? = null
    private val binding get() = _binding!!
    private var failed = false
    /** A restore is running: a second tap must not start another one. */
    private var restoring = false

    /** The folder picker. Picking one saves it and makes the first backup straight away. */
    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) {
            val ctx = requireContext().applicationContext
            lifecycleScope.launch {
                AutoBackup.setFolder(ctx, tree)
                backUpToFolder()
            }
        }
    }

    private val createBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) backUp(uri)
    }
    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        // Picking a file is not yet a yes: everything on the phone is replaced, so ask once
        if (uri != null) {
            com.umar.tailly.ui.pickers.TaskPickers.confirm(
                this,
                getString(R.string.settings_restore_confirm_title),
                getString(R.string.settings_restore_confirm_body, fileName(uri)),
                getString(R.string.settings_restore),
            ) { restore(uri) }
        }
    }
    private val createCsv = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) exportCsv(uri)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = SettingsBackupBinding.bind(view)
        failed = savedInstanceState?.getBoolean("failed") ?: false
        settingsInsets(binding.scroll, binding.content)
        binding.topBar.settings(this, getString(R.string.settings_backup_and_restore))

        binding.lastBackup.bind(R.drawable.ic_clock, getString(R.string.settings_last_backup), caret = false)
        binding.savedTo.bind(R.drawable.ic_cloud_arrow_up, getString(R.string.settings_saved_to)) { pickFolder.launch(null) }
        binding.daily.bind(getString(R.string.settings_backup_daily)) { on ->
            val store = requireContext().app.profileStore
            lifecycleScope.launch {
                store.setAutoBackup(on)
                // Turning it on with no folder yet: ask for the folder now, or the switch would do nothing
                if (on && store.backupFolder.first() == null && _binding != null) askForFolder()
            }
        }
        binding.saveCopy.setOnClickListener { createBackup.launch(Backup.suggestedName()) }
        binding.error.error(getString(R.string.settings_backup_failed_title), getString(R.string.settings_backup_failed_body))
        binding.restoreWarning.info(getString(R.string.settings_restore_warning_title), getString(R.string.settings_restore_warning_body))
        binding.backUpNow.setOnClickListener { startBackup() }
        binding.restore.setOnClickListener { openBackup.launch(arrayOf("*/*")) }
        binding.exportCsv.setOnClickListener { createCsv.launch(Backup.suggestedCsvName()) }
        binding.undoRestore.bind(R.drawable.ic_clock_counter_clockwise, getString(R.string.settings_before_last_restore)) { askUndoRestore() }
        showFailed()
        showSafetyCopy()

        val store = requireContext().app.profileStore
        collectWhileStarted(store.lastBackupMillis) { millis ->
            binding.lastBackup.setValue(if (millis == null) getString(R.string.settings_never) else whenText(millis))
        }
        collectWhileStarted(store.backupFolder) { folder ->
            val name = AutoBackup.folderName(requireContext(), folder)
            binding.savedTo.setValue(if (folder == null) getString(R.string.settings_choose_folder) else name ?: getString(R.string.settings_place_folder))
        }
        collectWhileStarted(store.autoBackup) { binding.daily.show(it) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("failed", failed)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    /** "Back up now". The very first time there is no folder yet, so it asks for one first. */
    private fun startBackup() {
        val store = requireContext().app.profileStore
        viewLifecycleOwner.lifecycleScope.launch {
            if (store.backupFolder.first() == null) askForFolder() else backUpToFolder()
        }
    }

    /** Explains the folder once, then opens Android's folder picker. */
    private fun askForFolder() {
        com.umar.tailly.ui.pickers.TaskPickers.confirm(
            this,
            getString(R.string.settings_pick_folder_title),
            getString(R.string.settings_pick_folder_body, AutoBackup.KEEP),
            getString(R.string.settings_pick_folder_action),
        ) { pickFolder.launch(null) }
    }

    /** Saves today's backup into the chosen folder and says how it went. */
    private fun backUpToFolder() {
        val ctx = requireContext().applicationContext
        lifecycleScope.launch {
            val result = AutoBackup.backUpNow(ctx)
            if (_binding == null) return@launch
            failed = result is AutoBackup.Result.Failed
            showFailed()
            when (result) {
                is AutoBackup.Result.Saved -> settingsSnackbar(getString(R.string.settings_backup_saved, result.folderName))
                // The folder was deleted or moved: forget it, so the next tap asks for a new one
                AutoBackup.Result.FolderLost -> {
                    ctx.app.profileStore.setBackupFolder(null)
                    settingsSnackbar(getString(R.string.settings_folder_lost))
                }
                AutoBackup.Result.NoFolder -> askForFolder()
                AutoBackup.Result.Failed -> Unit // the red "Backup didn't save" card is showing
            }
        }
    }

    private fun showFailed() {
        binding.error.root.isVisible = failed
        binding.backUpNow.setText(if (failed) R.string.settings_try_again else R.string.settings_back_up_now)
    }

    private fun backUp(uri: Uri) {
        val ctx = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val ok = Backup.write(ctx, uri)
            if (_binding == null) return@launch
            failed = !ok
            showFailed()
            if (ok) {
                val place = Backup.placeName(ctx, uri) ?: getString(R.string.settings_place_folder)
                ctx.app.profileStore.setLastBackup(System.currentTimeMillis(), place)
                settingsSnackbar(getString(R.string.settings_backup_saved, place))
            }
        }
    }

    /** "Sara backup.tailly": the name the file picker shows. */
    private fun fileName(uri: Uri): String =
        runCatching {
            requireContext().contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: getString(R.string.settings_this_backup)

    private fun restore(uri: Uri) {
        val ctx = requireContext().applicationContext
        runRestore { Backup.restore(ctx, uri) }
    }

    /**
     * The row under "Restore from a file". It only appears once there is a copy to go back to,
     * and shows when that copy was saved.
     */
    private fun showSafetyCopy() {
        val copy = Backup.lastSafetyCopy(requireContext())
        binding.undoRestore.root.isVisible = copy != null
        if (copy != null) binding.undoRestore.setValue(whenText(copy.lastModified()))
    }

    private fun askUndoRestore() {
        val copy = Backup.lastSafetyCopy(requireContext()) ?: return
        val ctx = requireContext().applicationContext
        com.umar.tailly.ui.pickers.TaskPickers.confirm(
            this,
            getString(R.string.settings_undo_restore_title),
            getString(R.string.settings_undo_restore_body, whenText(copy.lastModified())),
            getString(R.string.settings_undo_restore_action),
        ) { runRestore { Backup.restoreSafetyCopy(ctx) } }
    }

    /** Runs one restore at a time and reports how it went. The buttons are off while it works. */
    private fun runRestore(work: suspend () -> RestoreResult) {
        if (restoring) return
        restoring = true
        setRestoreButtons(enabled = false)
        viewLifecycleOwner.lifecycleScope.launch {
            val result = try {
                work()
            } finally {
                restoring = false
            }
            if (_binding == null) return@launch
            setRestoreButtons(enabled = true)
            showSafetyCopy()
            settingsSnackbar(
                getString(
                    when (result) {
                        RestoreResult.Restored -> R.string.settings_restored
                        RestoreResult.NotATaillyBackup -> R.string.settings_not_a_backup
                        is RestoreResult.Failed -> R.string.settings_restore_failed
                    },
                ),
            )
        }
    }

    private fun setRestoreButtons(enabled: Boolean) {
        binding.restore.isEnabled = enabled
        binding.undoRestore.root.isEnabled = enabled
        binding.backUpNow.isEnabled = enabled
    }

    private fun exportCsv(uri: Uri) {
        val ctx = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val message = SettingsUi.exportCsv(ctx, uri)
            if (_binding != null) settingsSnackbar(message)
        }
    }

    /** "Today, 9:41 PM" or "8 Nov, 9:14 PM" (Figma). */
    private fun whenText(millis: Long): String {
        val time = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        val clock = DateText.time(time)
        return if (time.toLocalDate() == LocalDate.now()) getString(R.string.settings_today_at, clock)
        else DateText.short(time) + ", " + clock
    }
}
