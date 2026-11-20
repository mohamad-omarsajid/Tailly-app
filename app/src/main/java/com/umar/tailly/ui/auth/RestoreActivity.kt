package com.umar.tailly.ui.auth

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.text.format.DateUtils
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.umar.tailly.MainActivity
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.backup.Backup
import com.umar.tailly.data.backup.RestoreResult
import com.umar.tailly.databinding.AuthActivityRestoreBinding
import com.umar.tailly.ui.common.edgeToEdgeDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * First launch · Restore from a backup (Figma 247:9083) and "not a Tailly backup" (253:11457).
 * Opens the system file picker first, then asks "Restore this backup?". The work is done by
 * data/backup/Backup.restore (owned by Settings). App lock always starts off after a restore.
 */
class RestoreActivity : AppCompatActivity() {

    companion object {
        fun pickAndRestore(context: Context): Intent = Intent(context, RestoreActivity::class.java)
        private const val KEY_URI = "uri"
    }

    private lateinit var binding: AuthActivityRestoreBinding
    private var uri: Uri? = null
    private var fileName: String = ""

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { picked ->
        if (picked != null) {
            show(picked)
        } else if (uri == null) {
            finish() // cancelled the very first pick: back to Welcome
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        edgeToEdgeDark()
        binding = AuthActivityRestoreBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applyAuthInsets(gapAboveBottomDp = 12)

        binding.topBack.isVisible = true
        binding.topBack.setOnClickListener { finish() }
        binding.chooseOtherLink.paintFlags = binding.chooseOtherLink.paintFlags or Paint.UNDERLINE_TEXT_FLAG
        binding.chooseOtherLink.setOnClickListener { pick() }

        val saved = savedInstanceState?.getString(KEY_URI)?.let(Uri::parse)
        when {
            saved != null -> show(saved)
            savedInstanceState == null -> pick() // recreated while the picker is open: its result still arrives
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_URI, uri?.toString())
    }

    private fun pick() = pickFile.launch(arrayOf("*/*"))

    /** "Restore this backup?" with what we can read about the file. */
    private fun show(picked: Uri) {
        uri = picked
        binding.restoreTitle.setText(R.string.auth_restore_title)
        binding.restoreDescription.setText(R.string.auth_restore_description)
        binding.fileGroup.isVisible = true
        binding.lockNote.isVisible = true
        binding.errorNote.isVisible = false
        binding.chooseOtherLink.isVisible = true
        binding.restoreButton.isEnabled = true
        binding.restoreButton.setText(R.string.auth_restore_action)
        binding.restoreButton.setOnClickListener { restore(picked) }

        lifecycleScope.launch {
            val info = withContext(Dispatchers.IO) { readInfo(picked) }
            fileName = info.name
            binding.fileName.text = info.name
            binding.savedRow.isVisible = info.modified != null
            info.modified?.let {
                binding.fileSaved.text = DateUtils.formatDateTime(
                    this@RestoreActivity, it,
                    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR,
                )
            }
        }
    }

    private fun restore(picked: Uri) {
        binding.restoreButton.isEnabled = false
        binding.restoreButton.setText(R.string.auth_restore_working)
        binding.chooseOtherLink.isEnabled = false
        lifecycleScope.launch {
            val result = Backup.restore(applicationContext, picked)
            binding.chooseOtherLink.isEnabled = true
            when (result) {
                RestoreResult.Restored -> onRestored()
                RestoreResult.NotATaillyBackup -> showError(getString(R.string.auth_restore_bad_body, fileName))
                is RestoreResult.Failed -> showError(getString(R.string.auth_restore_failed_body, fileName, result.reason))
            }
        }
    }

    /** "Can't restore this file" (253:11457): nothing was changed, pick another file. */
    private fun showError(body: String) {
        binding.restoreTitle.setText(R.string.auth_restore_bad_title)
        binding.restoreDescription.text = body
        binding.fileGroup.isVisible = false
        binding.lockNote.isVisible = false
        binding.errorNote.isVisible = true
        binding.chooseOtherLink.isVisible = false
        binding.restoreButton.isEnabled = true
        binding.restoreButton.setText(R.string.auth_restore_choose_other)
        binding.restoreButton.setOnClickListener { pick() }
    }

    private suspend fun onRestored() {
        // "App lock starts off": the user turns it on again in Settings on this phone
        app.profileStore.setAppLockEnabled(false)
        val next = if (app.profileStore.profile.first() != null) {
            Intent(this, MainActivity::class.java)
        } else {
            // A backup without a name in it: finish setup (name, currency, accounts)
            Intent(this, ProfileActivity::class.java).putExtra(ProfileActivity.EXTRA_AFTER_RESTORE, true)
        }
        startActivity(next.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    }

    private class FileInfo(val name: String, val modified: Long?)

    private fun readInfo(uri: Uri): FileInfo {
        var name = uri.lastPathSegment.orEmpty()

        var modified: Long? = null
        runCatching {
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { if (!c.isNull(it)) name = c.getString(it) }
                    c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED).takeIf { it >= 0 }
                        ?.let { if (!c.isNull(it)) modified = c.getLong(it).takeIf { m -> m > 0 } }
                }
            }
        }
        return FileInfo(name, modified)
    }
}
