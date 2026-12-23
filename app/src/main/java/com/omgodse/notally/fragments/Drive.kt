package com.omgodse.notally.fragments

import kotlinx.coroutines.CancellationException
import com.omgodse.notally.miscellaneous.IO
import com.omgodse.notally.miscellaneous.surface
import com.omgodse.notally.miscellaneous.pressable
import com.omgodse.notally.miscellaneous.rounded
import com.omgodse.notally.miscellaneous.mutedInk
import com.omgodse.notally.miscellaneous.boldFont
import com.omgodse.notally.miscellaneous.dangerInk
import com.omgodse.notally.miscellaneous.goldFill
import com.omgodse.notally.miscellaneous.goldInk
import com.omgodse.notally.miscellaneous.ink
import com.omgodse.notally.miscellaneous.dp
import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.omgodse.notally.R
import com.omgodse.notally.backup.BackupMediaPolicy
import com.omgodse.notally.backup.BackupScheduler
import com.omgodse.notally.backup.BackupSecrets
import com.omgodse.notally.backup.EncryptedBackups
import com.omgodse.notally.backup.RoseDriveApi
import com.omgodse.notally.backup.RoseDriveState
import com.omgodse.notally.preferences.*
import com.omgodse.notally.room.BaseNote
import com.omgodse.notally.view.RowGroup.Companion.section
import com.omgodse.notally.view.Springs
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Google Drive: estado de la copia, fotos pendientes, envío manual y restauración. */
class Drive : BackupScreen() {

    private val driveAuthorizationLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { response ->
        if (response.resultCode != Activity.RESULT_OK) {
            BackupSecrets.clear(requireContext())
            Toast.makeText(requireContext(),R.string.google_drive_authorization_failed,Toast.LENGTH_LONG).show()
            return@registerForActivityResult
        }
        try {
            val token = Identity.getAuthorizationClient(requireContext())
                .getAuthorizationResultFromIntent(response.data)
            if (token.accessToken.isNullOrEmpty()) {
                BackupSecrets.clear(requireContext())
                Toast.makeText(requireContext(),R.string.google_drive_authorization_failed,Toast.LENGTH_LONG).show()
            } else enableDriveBackups()
        } catch (_: Exception) {
            BackupSecrets.clear(requireContext())
            Toast.makeText(requireContext(),R.string.google_drive_authorization_failed,Toast.LENGTH_LONG).show()
        }
    }

    private var statusJob: Job? = null
    private var pendingMedia = 0
    private var pendingBytes = 0L
    private var complete = false

    override fun screenTitle(context: Context): CharSequence = context.getString(R.string.notas_drive)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        start()
        render()
        observeProgress()
        model.allNotes.observe(viewLifecycleOwner) { refresh(it) }
        RoseDriveState.revision.observe(viewLifecycleOwner) { refresh(model.allNotes.value.orEmpty()) }
    }

    /** Comparar huellas y medir archivos se hace fuera del hilo principal. */
    private fun refresh(notes: List<BaseNote>) {
        render()
        statusJob?.cancel()
        statusJob = viewLifecycleOwner.lifecycleScope.launch {
            val app = requireActivity().application
            withContext(Dispatchers.IO) {
                complete = RoseDriveState.allSynced(app, notes)
                if (RoseDriveState.photosPending(app, notes)) {
                    val images = notes.flatMap { note -> note.images.map { it.name } }
                    val audios = notes.flatMap { note -> note.audios.map { it.name } }
                    pendingMedia = images.size + audios.size
                    pendingBytes = images.sumOf { File(model.mediaRoot, it).length() } +
                        audios.sumOf { File(IO.getExternalAudioDirectory(app), it).length() }
                } else pendingMedia = 0
            }
            render()
        }
    }

    private class Status(val icon: Int, val color: Int, val title: String, val detail: String?)

    private fun status(context: Context): Status {
        val last = RoseDriveState.lastUpload(context)
        val lastText = if (last <= 0L) null else {
            val date = java.text.DateFormat.getDateTimeInstance(
                java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(last))
            val bytes = RoseDriveState.lastBackupBytes(context)
            getString(R.string.google_drive_last_upload, date) +
                if (bytes > 0L) " · " + Formatter.formatShortFileSize(context, bytes) else ""
        }
        val failure = RoseDriveState.lastFailure(context)
        return when {
            !RoseDriveState.enabled(context) -> Status(R.drawable.solar_cloud_off, context.mutedInk,
                getString(R.string.notas_drive_off), getString(R.string.google_drive_backup_description))
            RoseDriveState.needsAuthorization(context) -> Status(R.drawable.solar_cloud_off, context.dangerInk,
                getString(R.string.google_drive_authorization_needed), lastText)
            RoseDriveState.isUploading(context) -> Status(R.drawable.solar_cloud_upload, context.goldInk,
                getString(R.string.google_drive_uploading), lastText)
            RoseDriveState.isWaitingForConnection(context) -> Status(R.drawable.solar_cloud_off, context.mutedInk,
                getString(R.string.notas_drive_no_connection), getString(R.string.notas_drive_will_retry))
            failure != null -> Status(R.drawable.solar_cloud_off, context.dangerInk,
                getString(R.string.google_drive_upload_error, failure), lastText)
            RoseDriveState.isQueued(context) -> Status(R.drawable.solar_cloud_upload, context.goldInk,
                getString(R.string.google_drive_queued), lastText)
            last <= 0L -> Status(R.drawable.solar_cloud_upload, context.goldInk,
                getString(R.string.google_drive_pending), null)
            else -> Status(R.drawable.solar_cloud_check, ContextCompat.getColor(context, R.color.NotasDone),
                getString(if (pendingMedia > 0) R.string.notas_drive_text_ok else R.string.notas_drive_ok), lastText)
                .takeIf { complete } ?: Status(R.drawable.solar_cloud_upload, context.goldInk,
                    getString(R.string.sync_pending), lastText)
        }
    }

    private fun render() {
        val context = context ?: return
        if (view == null) return
        val app = requireActivity().application
        val connected = RoseDriveState.enabled(context) && !RoseDriveState.needsAuthorization(context)
        while (column.childCount > 1) column.removeViewAt(1)

        column.addView(hero(context, status(context)), LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = context.dp(12)
        })
        if (connected && pendingMedia > 0) {
            val row = column.section().row(
                resources.getQuantityString(R.plurals.notas_drive_media, pendingMedia, pendingMedia),
                R.drawable.solar_gallery,
                getString(R.string.notas_drive_media_size, Formatter.formatShortFileSize(context, pendingBytes)))
            row.addView(TextView(context).apply {
                setText(R.string.notas_drive_send)
                setTextColor(context.goldInk)
                textSize = 15f
                typeface = context.boldFont
                gravity = Gravity.CENTER
                minHeight = context.dp(44)
                setPadding(context.dp(14), 0, context.dp(4), 0)
                background = context.pressable(radius = context.dp(12f))
                setOnClickListener { send(includeImages = true) }
            })
        }
        val uploading = RoseDriveState.isUploading(context)
        column.addView(TextView(context).apply {
            setText(when {
                !connected -> R.string.google_drive_connect
                uploading -> R.string.notas_drive_sending
                else -> R.string.notas_drive_sync_now
            })
            isEnabled = !uploading
            alpha = if (uploading) 0.6f else 1f
            textSize = 16f
            typeface = context.boldFont
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(context, R.color.NotasOnGold))
            background = context.pressable(context.rounded(context.goldFill, context.dp(25f)), context.dp(25f))
            Springs.pressable(this)
            setOnClickListener { if (connected) send(includeImages = false) else connectGoogleDrive() }
        }, LinearLayout.LayoutParams(-1, context.dp(50)).apply { topMargin = context.dp(14) })
        if (!RoseDriveState.enabled(context)) return

        val automatic = column.section(R.string.notas_drive_automatic)
        automatic.switch(R.string.notas_drive_on_change, R.drawable.edit, BackupMediaPolicy.onChange(context),
            getString(R.string.notas_drive_on_change_hint)) { on ->
            BackupMediaPolicy.setOnChange(context, on)
            if (on) BackupScheduler.changed(app)
        }
        automatic.switch(R.string.notas_wifi_only, R.drawable.solar_wifi, BackupMediaPolicy.wifiOnly(context),
            getString(R.string.notas_drive_wifi_hint)) { on ->
            BackupMediaPolicy.setWifiOnly(context, on)
            // Reaplicar las restricciones de red de los trabajos programados.
            BackupScheduler.schedule(app)
        }
        automatic.switch(R.string.notas_auto_images, R.drawable.solar_gallery,
            BackupMediaPolicy.includeAutomaticImages(context), getString(R.string.notas_drive_images_hint)) { on ->
            BackupMediaPolicy.setAutomaticImages(context, on)
            BackupScheduler.changed(app)
        }

        val copies = column.section(R.string.notas_drive_copies)
        copies.row(R.string.google_drive_restore, R.drawable.solar_history, chevron = true) { restoreFromGoogleDrive() }
        column.section().row(R.string.google_drive_disconnect, R.drawable.solar_cloud_off, danger = true) {
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.google_drive_disconnect)
                .setMessage(R.string.notas_drive_disconnect_message)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.notas_drive_turn_off) { _, _ ->
                    RoseDriveState.setEnabled(context, false)
                    BackupScheduler.disable(app)
                    BackupSecrets.clear(context)
                    render()
                }.show()
        }
    }

    private fun hero(context: Context, status: Status) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = context.rounded(context.surface, context.dp(20f))
        setPadding(context.dp(18), context.dp(18), context.dp(18), context.dp(18))
        addView(ImageView(context).apply {
            setImageResource(status.icon)
            imageTintList = ColorStateList.valueOf(status.color)
        }, LinearLayout.LayoutParams(context.dp(40), context.dp(40)).apply { marginEnd = context.dp(16) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply {
                text = status.title
                textSize = 18f
                setTextColor(context.ink)
                typeface = context.boldFont
            })
            if (status.detail != null) addView(TextView(context).apply {
                text = status.detail
                textSize = 13f
                setTextColor(context.mutedInk)
                setPadding(0, context.dp(3), 0, 0)
            })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    private fun send(includeImages: Boolean) {
        if (BackupScheduler.force(requireActivity().application, includeImages = includeImages)) {
            Toast.makeText(requireContext(), R.string.notas_drive_started, Toast.LENGTH_SHORT).show()
        }
        render()
    }

    private suspend fun driveToken(): String = withContext(Dispatchers.IO) {
        val request = AuthorizationRequest.builder().setRequestedScopes(
            listOf(Scope("https://www.googleapis.com/auth/drive.file"))
        ).build()
        val response = Tasks.await(
            Identity.getAuthorizationClient(requireContext()).authorize(request),
            45L, TimeUnit.SECONDS)
        if (response.hasResolution() || response.accessToken.isNullOrBlank()) {
            throw IllegalStateException("Authorization required")
        }
        requireNotNull(response.accessToken)
    }

    private fun restoreFromGoogleDrive() {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val backups = withContext(Dispatchers.IO) {
                    RoseDriveApi.listBackups(driveToken())
                }
                if (backups.isEmpty()) {
                    Toast.makeText(requireContext(), R.string.google_drive_no_backups,
                        Toast.LENGTH_LONG).show()
                    return@launch
                }
                val labels = backups.map {
                    if (it.bytes > 0L) it.name + " · " +
                        android.text.format.Formatter.formatShortFileSize(requireContext(), it.bytes)
                    else it.name
                }.toTypedArray()
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.google_drive_restore)
                    .setItems(labels) { _, selected ->
                        val item = backups[selected]
                        requestBackupPassword(confirm = false) { password ->
                            viewLifecycleOwner.lifecycleScope.launch {
                                val app = requireActivity().application
                                var encrypted: File? = null
                                var decrypted: File? = null
                                try {
                                    decrypted = withContext(Dispatchers.IO) {
                                        val transfer = File.createTempFile(
                                            "drive_recovery_", ".rnotas", app.cacheDir)
                                        encrypted = transfer
                                        RoseDriveApi.download(driveToken(), item.id, transfer)
                                        // Se anota dentro: si se sale de la pantalla, también hay que borrarlo.
                                        transfer.inputStream().use { input ->
                                            EncryptedBackups.decryptToCache(app, input, password)
                                        }.also { decrypted = it }
                                    }
                                    importDecryptedBackup(requireNotNull(decrypted))
                                } catch (error: Exception) {
                                    decrypted?.delete()
                                    if (error is CancellationException) throw error
                                    Toast.makeText(app, R.string.google_drive_restore_failed,
                                        Toast.LENGTH_LONG).show()
                                } finally {
                                    encrypted?.delete()
                                    password.fill('\u0000')
                                }
                            }
                        }
                    }.show()
            } catch (error: Exception) {
                // La pantalla ya se cerró: no hay contexto donde avisar.
                if (error is CancellationException) throw error
                // Distinguir red de autorización: antes todo parecía un problema de permisos.
                val message = if (error is java.io.IOException)
                    R.string.google_drive_network_error else R.string.google_drive_authorization_needed
                Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun enableDriveBackups() {
        RoseDriveState.setEnabled(requireContext(), true)
        RoseDriveState.markAuthorized(requireContext())
        BackupScheduler.schedule(requireActivity().application, refresh = true)
        render()
        Toast.makeText(requireContext(),R.string.google_drive_authorized,Toast.LENGTH_LONG).show()
    }

    private fun connectGoogleDrive() {
        if (!BackupSecrets.supported()) {
            Toast.makeText(requireContext(),R.string.backup_requires_android_6,Toast.LENGTH_LONG).show()
            return
        }
        requestBackupPassword(confirm = true) { passphrase ->
            try {
                BackupSecrets.save(requireContext(), passphrase)
                val request = AuthorizationRequest.builder().setRequestedScopes(
                    listOf(Scope("https://www.googleapis.com/auth/drive.file"))
                ).build()
                Identity.getAuthorizationClient(requireContext()).authorize(request)
                    .addOnSuccessListener { result ->
                        if (result.hasResolution()) {
                            val pending = result.pendingIntent
                            if (pending == null) {
                                BackupSecrets.clear(requireContext())
                                Toast.makeText(requireContext(),R.string.google_drive_authorization_failed,Toast.LENGTH_LONG).show()
                            } else {
                                driveAuthorizationLauncher.launch(
                                    IntentSenderRequest.Builder(pending.intentSender).build()
                                )
                            }
                        } else if (!result.accessToken.isNullOrBlank()) {
                            enableDriveBackups()
                        } else {
                            BackupSecrets.clear(requireContext())
                            Toast.makeText(requireContext(),R.string.google_drive_authorization_failed,Toast.LENGTH_LONG).show()
                        }
                    }
                    .addOnFailureListener {
                        BackupSecrets.clear(requireContext())
                        Toast.makeText(requireContext(),R.string.google_drive_authorization_failed,Toast.LENGTH_LONG).show()
                    }
            } catch (_: Exception) {
                BackupSecrets.clear(requireContext())
                Toast.makeText(requireContext(),R.string.google_drive_require_google,Toast.LENGTH_LONG).show()
            } finally {
                passphrase.fill('\u0000')
            }
        }
    }
}
