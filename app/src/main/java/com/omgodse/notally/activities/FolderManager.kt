package com.omgodse.notally.activities

import android.net.Uri
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputLayout
import com.omgodse.notally.R
import com.omgodse.notally.room.NotebookFolder
import com.omgodse.notally.security.BiometricSecurity
import com.omgodse.notally.security.FolderAccess
import com.omgodse.notally.security.NotebookPassword
import com.omgodse.notally.security.NoteWallpaperStore
import com.omgodse.notally.view.RowGroup.Companion.section
import com.omgodse.notally.view.Sheet
import com.omgodse.notally.viewmodels.BaseNoteModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Crear, abrir y administrar carpetas. Se construye con la actividad porque registra el selector de fotos. */
class FolderManager(private val activity: MainActivity, private val model: BaseNoteModel) {

    private var pendingWallpaperFolderId: Long? = null
    private val wallpaperPicker =
        activity.registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            val folderId = pendingWallpaperFolderId
            pendingWallpaperFolderId = null
            if (folderId != null && uri != null) saveNotebookWallpaper(folderId, uri)
        }

    fun open(folder: NotebookFolder) = FolderAccess.request(activity, folder) {
        activity.selectNotebook(folder.id, folder.name, folder.passwordHash.isNotBlank())
    }

    /** Las opciones de una carpeta protegida también piden su contraseña. */
    fun options(folder: NotebookFolder) = FolderAccess.request(activity, folder) { showOptions(folder) }

    private fun showOptions(folder: NotebookFolder) {
        val sheet = Sheet(activity, folder.name)
        val group = sheet.content.section()
        group.row(R.string.notebook_rename, R.drawable.edit, onClick = sheet.closing { renameNotebookDialog(folder) })
        group.row(R.string.notebook_wallpaper, R.drawable.solar_wallpaper, onClick = sheet.closing {
            pendingWallpaperFolderId = folder.id
            wallpaperPicker.launch("image/*")
        })
        if (folder.wallpaperName.isNotBlank()) {
            group.row(R.string.notebook_remove_wallpaper, R.drawable.solar_clear, onClick = sheet.closing {
                activity.lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        com.omgodse.notally.room.NotallyDatabase.getDatabase(activity.application)
                            .getNotebookFolderDao().updateWallpaper(folder.id, "")
                    }
                    Toast.makeText(activity, R.string.notebook_wallpaper_saved, Toast.LENGTH_SHORT).show()
                }
            })
        }
        if (folder.passwordHash.isNotBlank() && BiometricSecurity.supported(activity)) {
            val key = "folder:${folder.id}"
            val enabled = BiometricSecurity.isEnabled(activity, key)
            group.row(if (enabled) R.string.disable_folder_biometric else R.string.enable_folder_biometric,
                R.drawable.solar_shield, onClick = sheet.closing {
                    if (enabled) BiometricSecurity.setEnabled(activity, key, false)
                    else BiometricSecurity.authenticate(activity, folder.name, onAuthenticated = {
                        BiometricSecurity.setEnabled(activity, key, true)
                    }, onFallback = {})
                })
        }
        sheet.content.section().row(R.string.notebook_delete, R.drawable.delete, danger = true,
            onClick = sheet.closing { confirmNotebookDeletion(folder) })
        sheet.show()
    }

    private fun renameNotebookDialog(folder: NotebookFolder) {
        val (field, input) = notebookField(R.string.notebook_name)
        input.setText(folder.name)
        input.setSelection(input.text?.length ?: 0)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.notebook_rename)
            .setView(notebookDialogView(field))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save, null)
            .create()
        dialog.setOnShowListener {
            val positive = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
            positive.setOnClickListener {
                val name = input.text?.toString()?.trim().orEmpty()
                if (name.isBlank()) {
                    field.error = activity.getString(R.string.notebook_name_required)
                    return@setOnClickListener
                }
                field.error = null
                positive.isEnabled = false
                activity.lifecycleScope.launch {
                    try {
                        when (model.renameNotebook(folder.id, name)) {
                            com.omgodse.notally.viewmodels.BaseNoteModel.NotebookRenameResult.RENAMED -> {
                                // Updating only the display labels keeps navigation and
                                // access to the selected protected folder unchanged.
                                if (model.selectedNotebookId.value == folder.id) {
                                    model.selectedNotebookName = name
                                }
                                dialog.dismiss()
                                Toast.makeText(activity,
                                    R.string.notebook_renamed, Toast.LENGTH_SHORT).show()
                            }
                            com.omgodse.notally.viewmodels.BaseNoteModel.NotebookRenameResult.UNCHANGED -> {
                                dialog.dismiss()
                            }
                            com.omgodse.notally.viewmodels.BaseNoteModel.NotebookRenameResult.DUPLICATE -> {
                                field.error = activity.getString(R.string.notebook_name_exists)
                                positive.isEnabled = true
                            }
                            com.omgodse.notally.viewmodels.BaseNoteModel.NotebookRenameResult.NOT_FOUND -> {
                                dialog.dismiss()
                                Toast.makeText(activity,
                                    R.string.notebook_not_found, Toast.LENGTH_LONG).show()
                            }
                        }
                    } catch (error: Exception) {
                        android.util.Log.e("NotasFolders", "Unable to rename folder: " +
                            error.javaClass.simpleName)
                        field.error = activity.getString(R.string.notebook_rename_error)
                        positive.isEnabled = true
                    }
                }
            }
        }
        dialog.show()
    }

    private fun confirmNotebookDeletion(folder: NotebookFolder) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.notebook_delete)
            .setMessage(activity.getString(R.string.notebook_delete_confirmation, folder.name))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.notebook_delete, null)
            .create().apply {
                setOnShowListener {
                    getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                        getButton(android.content.DialogInterface.BUTTON_POSITIVE).isEnabled = false
                        activity.lifecycleScope.launch {
                            try {
                                val removed = model.deleteNotebookKeepingNotes(folder.id)
                                if (removed) {
                                    BiometricSecurity.setEnabled(
                                        activity, "folder:${folder.id}", false)
                                    // Restablecer primero la carpeta activa: notas conservadas.
                                    if (model.selectedNotebookId.value == folder.id) {
                                        activity.selectNotebook(-1L, null, false)
                                    }
                                    dismiss()
                                    Toast.makeText(activity,
                                        R.string.notebook_deleted, Toast.LENGTH_SHORT).show()
                                } else {
                                    dismiss()
                                    Toast.makeText(activity,
                                        R.string.notebook_not_found, Toast.LENGTH_SHORT).show()
                                }
                            } catch (error: Exception) {
                                android.util.Log.e("NotasFolders", "Unable to remove folder", error)
                                getButton(android.content.DialogInterface.BUTTON_POSITIVE)
                                    .isEnabled = true
                                Toast.makeText(activity,
                                    R.string.notebook_delete_error, Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
                show()
            }
    }

    private fun saveNotebookWallpaper(folderId: Long, uri: Uri) {
        activity.lifecycleScope.launch {
            var filename: String? = null
            try {
                filename = withContext(Dispatchers.IO) {
                    NoteWallpaperStore.import(activity.application, uri)
                }
                val saved = requireNotNull(filename)
                withContext(Dispatchers.IO) {
                    com.omgodse.notally.room.NotallyDatabase.getDatabase(activity.application)
                        .getNotebookFolderDao().updateWallpaper(folderId, saved)
                }
                Toast.makeText(activity, R.string.notebook_wallpaper_saved,
                    Toast.LENGTH_SHORT).show()
            } catch (error: Exception) {
                android.util.Log.e("RoseWallpaper", "Folder wallpaper import failed", error)
                filename?.let { File(activity.application.filesDir, "SecureMedia/Wallpapers/$it").delete() }
                Toast.makeText(activity, R.string.wallpaper_invalid,
                    Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun notebookField(hint: Int, password: Boolean = false) =
        com.omgodse.notally.security.FolderAccess.field(activity, hint, password).also { (_, input) ->
            if (!password) input.filters = arrayOf(android.text.InputFilter.LengthFilter(80))
        }

    private fun notebookDialogView(field: TextInputLayout): View =
        com.omgodse.notally.security.FolderAccess.wrap(activity, field)

    fun create() {
        val (field, input) = notebookField(R.string.notebook_name)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.notebook_new)
            .setView(notebookDialogView(field))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.continue_, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val name = input.text?.toString()?.trim().orEmpty()
                if (name.isBlank()) {
                    field.error = activity.getString(R.string.notebook_name_required)
                    return@setOnClickListener
                }
                dialog.dismiss()
                MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.notebook_protect)
                    .setMessage(R.string.notebook_password_optional)
                    .setNegativeButton(R.string.notebook_without_password) { _, _ ->
                        saveNotebook(name, null)
                    }
                    .setPositiveButton(R.string.notebook_protect) { _, _ ->
                        val (passwordField, passwordInput) =
                            notebookField(R.string.notebook_password, true)
                        val passwordDialog = MaterialAlertDialogBuilder(activity)
                            .setTitle(R.string.notebook_protect)
                            .setView(notebookDialogView(passwordField))
                            .setNegativeButton(R.string.cancel, null)
                            .setPositiveButton(R.string.save, null)
                            .create()
                        passwordDialog.setOnShowListener {
                            passwordDialog.getButton(
                                android.content.DialogInterface.BUTTON_POSITIVE
                            ).setOnClickListener {
                                val secret = passwordInput.text?.toString().orEmpty()
                                if (secret.length < 12) {
                                    passwordField.error = activity.getString(R.string.notebook_password)
                                } else {
                                    passwordInput.text?.clear()
                                    passwordDialog.dismiss()
                                    saveNotebook(name, secret)
                                }
                            }
                        }
                        passwordDialog.show()
                    }.show()
            }
        }
        dialog.show()
    }

    private fun saveNotebook(name: String, password: String?) {
        activity.lifecycleScope.launch {
            val hash = withContext(Dispatchers.Default) {
                password?.toCharArray()?.let { chars ->
                    try { NotebookPassword.hash(chars) } finally { chars.fill('\u0000') }
                }.orEmpty()
            }
            val id = model.createNotebook(name, hash)
            activity.selectNotebook(id, name, hash.isNotEmpty())
            Toast.makeText(activity, R.string.notebook_created,
                Toast.LENGTH_SHORT).show()
        }
    }
}
