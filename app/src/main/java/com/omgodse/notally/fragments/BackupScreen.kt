package com.omgodse.notally.fragments

import com.omgodse.notally.miscellaneous.IO
import android.app.Application
import android.os.Build
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.Observer
import androidx.lifecycle.viewModelScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.omgodse.notally.Progress
import com.omgodse.notally.R
import com.omgodse.notally.backup.EncryptedBackups
import com.omgodse.notally.databinding.DialogProgressBinding
import com.omgodse.notally.miscellaneous.dp
import com.omgodse.notally.preferences.*
import com.omgodse.notally.viewmodels.BaseNoteModel
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Contraseñas, restauración y avance de las copias: lo comparten Ajustes y Google Drive. */
abstract class BackupScreen : RowsScreen() {

    protected val model: BaseNoteModel by activityViewModels()

    /** Los diálogos de avance reaparecen al volver a la pantalla si la copia sigue en curso. */
    protected fun observeProgress() {
        setupProgressDialog(R.string.exporting_backup, model.exportingBackup)
        setupProgressDialog(R.string.importing_backup, model.importingBackup)
    }

    private fun restoreMessage(app: Application): String {
        val done = app.getString(R.string.encrypted_restore_complete)
        val summary = model.lastImport ?: return done
        return done + "\n" + app.getString(R.string.notas_import_summary,
            summary.restored, summary.unchanged, summary.conflicts)
    }

    protected fun importDecryptedBackup(restored: File) {
        val app = requireActivity().application
        var started = false
        val observer = object : Observer<Progress> {
            override fun onChanged(progress: Progress) {
                if (progress.inProgress) started = true
                else if (started) {
                    model.importingBackup.removeObserver(this)
                    if (model.importedBackupSuccessfully.value == true) {
                        // El ViewModel sobrevive si la persona sale de Ajustes: los ajustes
                        // se aplican y el archivo temporal se borra siempre.
                        model.viewModelScope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    EncryptedBackups.restoreSettings(app, restored)
                                }
                                Toast.makeText(app, restoreMessage(app), Toast.LENGTH_LONG).show()
                            } finally { restored.delete() }
                        }
                    } else restored.delete()
                }
            }
        }
        model.importingBackup.observeForever(observer)
        val safeUri = FileProvider.getUriForFile(
            app, "${app.packageName}.provider", restored)
        model.importBackup(safeUri)
    }

    protected fun requestBackupPassword(confirm: Boolean, callback: (CharArray) -> Unit) {
        val context = requireContext()
        val dp = resources.displayMetrics.density
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((22*dp).toInt(),(8*dp).toInt(),(22*dp).toInt(),(10*dp).toInt())
        }
        fun field(hint: Int): EditText = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setHint(hint)
            isSingleLine = true
            minHeight = (55*dp).toInt()
        }
        val first = field(R.string.backup_password)
        panel.addView(first)
        val repeat = if (confirm) field(R.string.confirm_backup_password) else null
        repeat?.let(panel::addView)
        val message = android.widget.TextView(context).apply {
            setText(R.string.backup_password_warning)
            textSize = 12f
            setPadding(0,(13*dp).toInt(),0,0)
        }
        panel.addView(message)
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(if (confirm) R.string.create_backup_password else R.string.enter_backup_password)
            .setView(panel)
            .setNegativeButton(R.string.cancel,null)
            .setPositiveButton(R.string.continue_,null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val pass = first.text.toString()
                if (pass.length < 12) {
                    first.error = getString(R.string.backup_password_minimum)
                } else if (repeat != null && pass != repeat.text.toString()) {
                    repeat.error = getString(R.string.pin_mismatch)
                } else {
                    val password = pass.toCharArray()
                    first.text?.clear()
                    repeat?.text?.clear()
                    dialog.dismiss()
                    callback(password)
                }
            }
        }
        dialog.show()
    }

    private fun setupProgressDialog(titleId: Int, liveData: MutableLiveData<Progress>) {
        val dialogBinding = DialogProgressBinding.inflate(layoutInflater)
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(titleId)
            .setView(dialogBinding.root)
            .setCancelable(false)
            .create()

        liveData.observe(viewLifecycleOwner) { progress ->
            if (progress.inProgress) {
                if (progress.indeterminate) {
                    dialogBinding.ProgressBar.isIndeterminate = true
                    dialogBinding.Count.setText(R.string.calculating)
                } else {
                    dialogBinding.ProgressBar.max = progress.total
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        dialogBinding.ProgressBar.setProgress(progress.current, true)
                    } else dialogBinding.ProgressBar.progress = progress.current
                    dialogBinding.Count.text = getString(R.string.count, progress.current, progress.total)
                }
                dialog.show()
            } else dialog.dismiss()
        }
    }
}
