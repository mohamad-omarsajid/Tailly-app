package com.umar.tailly.ui.settings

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
 * Settings · Backup and restore (220:7942). Back up now (save dialog, any folder incl. Google Drive),
 * "Backup didn't save" (253:11583), "Backup saved to ..." snackbar (284:19158),
 * Restore from a file ("Restored. Your old data was backed up first." 361:22224), Export CSV.
 */
class BackupFragment : Fragment(R.layout.settings_backup) {

    private var _binding: SettingsBackupBinding? = null
    private val binding get() = _binding!!
    private var failed = false
    /** A restore is running: a second tap must not start another one. */
    private var restoring = false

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

        binding.lastBackup.bind(R.drawable.ic_clock, getString(R.string.settings_last_backup)) { startBackup() }
        binding.savedTo.bind(R.drawable.ic_cloud_arrow_up, getString(R.string.settings_saved_to)) { startBackup() }
        binding.error.error(getString(R.string.settings_backup_failed_title), getString(R.string.settings_backup_failed_body))
        binding.restoreWarning.info(getString(R.string.settings_restore_warning_title), getString(R.string.settings_restore_warning_body))
        binding.backUpNow.setOnClickListener { startBackup() }
        binding.restore.setOnClickListener { openBackup.launch(arrayOf("*/*")) }
        binding.exportCsv.setOnClickListener { createCsv.launch(Backup.suggestedCsvName()) }
        binding.undoRestore.bind(R.drawable.ic_clock_counter_clockwise, getString(R.string.settings_before_last_restore)) { askUndoRestore() }
        showFailed()
        showSafetyCopy()

        val store = requireContext().app.profileStore
        collectWhileStarted(combine(store.lastBackupMillis, store.lastBackupPlace) { m, p -> m to p }) { (millis, place) ->
            binding.lastBackup.setValue(if (millis == null) getString(R.string.settings_never) else whenText(millis))
            binding.savedTo.setValue(place ?: getString(R.string.settings_saved_nowhere))
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("failed", failed)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun startBackup() = createBackup.launch(Backup.suggestedName())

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
            if (Backup.exportCsv(ctx, uri)) {
                val place = Backup.placeName(ctx, uri) ?: getString(R.string.settings_place_folder)
                settingsSnackbar(getString(R.string.settings_exported, Backup.entryCount(ctx), place))
            } else {
                settingsSnackbar(getString(R.string.settings_export_failed))
            }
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
