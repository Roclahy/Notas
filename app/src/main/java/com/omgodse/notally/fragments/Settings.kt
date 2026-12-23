package com.omgodse.notally.fragments

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import com.omgodse.notally.miscellaneous.IO
import com.omgodse.notally.miscellaneous.mutedInk
import com.omgodse.notally.miscellaneous.dp
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.omgodse.notally.R
import com.omgodse.notally.activities.MainActivity
import com.omgodse.notally.backup.EncryptedBackups
import com.omgodse.notally.backup.RoseDriveState
import com.omgodse.notally.diagnostics.NotasErrorReport
import com.omgodse.notally.preferences.*
import com.omgodse.notally.preferences.DateFormat
import com.omgodse.notally.preferences.ListInfo
import com.omgodse.notally.preferences.MaxItems
import com.omgodse.notally.preferences.MaxLines
import com.omgodse.notally.preferences.MaxTitle
import com.omgodse.notally.preferences.RoseLanguage
import com.omgodse.notally.preferences.SeekbarInfo
import com.omgodse.notally.preferences.TextSize
import com.omgodse.notally.preferences.Theme
import com.omgodse.notally.security.BiometricSecurity
import com.omgodse.notally.security.PinDialogs
import com.omgodse.notally.security.PinSecurity
import com.omgodse.notally.view.RowGroup
import com.omgodse.notally.view.RowGroup.Companion.section
import com.omgodse.notally.widget.WidgetProvider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.omgodse.notally.preferences.View as ViewPref

class Settings : BackupScreen() {

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> uri?.let(::exportEncryptedBackup) }
    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri -> uri?.let(::importSelectedBackup) }

    private var driveRow: RowGroup.Row? = null
    private var security: RowGroup? = null

    override fun screenTitle(context: Context): CharSequence = context.getString(R.string.settings)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        start()
        val main = activity as? MainActivity
        driveRow = column.section().row(R.string.notas_drive, R.drawable.solar_cloud, chevron = true) {
            main?.go(R.id.Drive)
        }
        val look = column.section(R.string.appearance)
        choice(look, Theme, R.drawable.solar_moon) { model.preferences.theme.value }
        choice(look, ViewPref, R.drawable.solar_grid) { model.preferences.view.value }
        choice(look, TextSize, R.drawable.solar_text_size) { model.preferences.textSize.value }
        choice(look, DateFormat, R.drawable.solar_calendar) { model.preferences.dateFormat.value }
        language(look)

        val cards = column.section(R.string.notas_cards)
        number(cards, MaxTitle, R.drawable.solar_title) { model.preferences.maxTitle }
        number(cards, MaxLines, R.drawable.solar_document) { model.preferences.maxLines }
        number(cards, MaxItems, R.drawable.solar_tasks) { model.preferences.maxItems }

        security = column.section(R.string.privacy)
        note(R.string.pin_access_notice)
        renderSecurity()

        val copies = column.section(R.string.notas_local_copies)
        copies.row(R.string.export_backup, R.drawable.export) {
            exportLauncher.launch("Notas-" + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                .format(System.currentTimeMillis()) + ".rnotas")
        }
        copies.row(R.string.import_backup, R.drawable.solar_import) {
            importLauncher.launch(arrayOf("application/octet-stream", "application/zip", "text/xml", "*/*"))
        }

        column.section(R.string.diagnostic_header).row(R.string.crash_report_open, R.drawable.solar_bug, chevron = true) {
            showCrashReport()
        }

        val about = column.section(R.string.about)
        about.row(R.string.version_label, R.drawable.solar_info, value = com.omgodse.notally.BuildConfig.VERSION_NAME)
        about.row(R.string.notas_creator, R.drawable.solar_user, value = getString(R.string.creator_name))
        about.row(R.string.telegram_channel, R.drawable.solar_plane, chevron = true) { openLink("https://t.me/notas_app") }
        about.row(R.string.website, R.drawable.solar_globe, chevron = true) { openLink("https://notas.roclahy.com/") }
        about.row(R.string.source_code, R.drawable.solar_code, chevron = true) { openLink("https://github.com/Roclahy/Notas") }
        about.row(R.string.privacy_policy, R.drawable.solar_shield, chevron = true) {
            openLink("https://notas.roclahy.com/privacidad/")
        }
        note(R.string.notas_icons_credit)

        observeProgress()
        model.allNotes.observe(viewLifecycleOwner) { updateDrive() }
        RoseDriveState.revision.observe(viewLifecycleOwner) { updateDrive() }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        driveRow = null
        security = null
    }

    private fun updateDrive() {
        val context = context ?: return
        driveRow?.subtitle = getString(when {
            !RoseDriveState.enabled(context) -> R.string.notas_drive_off
            RoseDriveState.needsAuthorization(context) -> R.string.google_drive_authorization_needed
            RoseDriveState.isUploading(context) -> R.string.google_drive_uploading
            RoseDriveState.isWaitingForConnection(context) -> R.string.notas_drive_no_connection
            RoseDriveState.lastFailure(context) != null -> R.string.notas_drive_error
            RoseDriveState.isQueued(context) -> R.string.google_drive_queued
            RoseDriveState.lastUpload(context) <= 0L -> R.string.google_drive_pending
            else -> R.string.notas_drive_on
        })
    }

    private fun note(text: Int) {
        val context = requireContext()
        column.addView(TextView(context).apply {
            setText(text)
            textSize = 12.5f
            setTextColor(context.mutedInk)
            setPadding(context.dp(16), context.dp(8), context.dp(16), 0)
        })
    }

    private fun choice(group: RowGroup, info: ListInfo, icon: Int, current: () -> String) {
        val entries = info.getEntries(requireContext())
        val values = info.getEntryValues()
        fun label() = entries.getOrNull(values.indexOf(current()))
        lateinit var row: RowGroup.Row
        row = group.row(info.title, icon, value = label(), chevron = true) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(info.title)
                .setSingleChoiceItems(entries, values.indexOf(current())) { dialog, which ->
                    dialog.dismiss()
                    val changed = values[which] != current()
                    if (info == Theme) {
                        // Aplicamos la preferencia antes de recrear para elegir el tema AMOLED.
                        com.omgodse.notally.preferences.Preferences.getInstance(requireActivity().application)
                            .savePreference(info, values[which])
                        if (changed) requireActivity().recreate()
                    } else {
                        model.savePreference(info, values[which])
                        row.value = entries[which]
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun number(group: RowGroup, info: SeekbarInfo, icon: Int, current: () -> Int) {
        val numbers = (info.min..info.max).map { it.toString() }.toTypedArray()
        lateinit var row: RowGroup.Row
        row = group.row(info.title, icon, value = current().toString(), chevron = true) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(info.title)
                .setSingleChoiceItems(numbers, current() - info.min) { dialog, which ->
                    dialog.dismiss()
                    model.savePreference(info, info.min + which)
                    row.value = numbers[which]
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun language(group: RowGroup) {
        val choices = arrayOf(getString(R.string.language_system),
            getString(R.string.language_spanish), getString(R.string.language_english))
        val values = arrayOf(RoseLanguage.SYSTEM, RoseLanguage.SPANISH, RoseLanguage.ENGLISH)
        val selected = values.indexOf(RoseLanguage.selected(requireContext())).coerceAtLeast(0)
        group.row(R.string.app_language, R.drawable.solar_globe, value = choices[selected], chevron = true) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.app_language)
                .setSingleChoiceItems(choices, selected) { dialog, which ->
                    dialog.dismiss()
                    if (values[which] != RoseLanguage.selected(requireContext()) &&
                        RoseLanguage.set(requireContext(), values[which])) requireActivity().recreate()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun renderSecurity() {
        val group = security ?: return
        val context = requireContext()
        group.removeAllViews()
        val enabled = PinSecurity.appEnabled(context)
        // El interruptor muestra el estado real: solo cambia cuando el PIN se confirma.
        group.switch(R.string.notas_app_pin, R.drawable.notas_lock, enabled) {
            renderSecurity()
            togglePin()
        }
        if (!enabled) return
        if (BiometricSecurity.supported(context)) {
            group.switch(R.string.notas_app_biometric, R.drawable.solar_key,
                BiometricSecurity.isEnabled(context, "pin:app")) {
                renderSecurity()
                toggleBiometric()
            }
        }
        val intervals = intArrayOf(5, 10, 30, 60, 300)
        val labels = arrayOf(R.string.lock_delay_5, R.string.lock_delay_10, R.string.lock_delay_30,
            R.string.lock_delay_60, R.string.lock_delay_300).map(::getString).toTypedArray()
        val current = intervals.indexOf(PinSecurity.appRelockDelaySeconds(context))
        group.row(R.string.lock_delay_title, R.drawable.solar_clock,
            value = labels.getOrNull(current) ?: labels.last(), chevron = true) {
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.lock_delay_title)
                .setSingleChoiceItems(labels, current) { dialog, selected ->
                    PinSecurity.setAppRelockDelaySeconds(context, intervals[selected])
                    dialog.dismiss()
                    renderSecurity()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun togglePin() {
        if (PinSecurity.appEnabled(requireContext())) {
            PinDialogs.check(requireActivity(), "pin:app", onVerified = {
                PinSecurity.removeAppPin(requireContext())
                WidgetProvider.sendBroadcast(requireActivity().application, longArrayOf())
                renderSecurity()
            })
        } else PinDialogs.setup(requireActivity()) { pin ->
            PinSecurity.setAppPin(requireContext(), pin)
            WidgetProvider.sendBroadcast(requireActivity().application, longArrayOf())
            renderSecurity()
        }
    }

    private fun toggleBiometric() {
        PinDialogs.check(requireActivity(), "pin:app", onVerified = {
            if (BiometricSecurity.isEnabled(requireContext(), "pin:app")) {
                BiometricSecurity.setEnabled(requireContext(), "pin:app", false)
                renderSecurity()
            } else BiometricSecurity.authenticate(requireActivity(),
                getString(R.string.biometric_unlock), onAuthenticated = {
                    BiometricSecurity.setEnabled(requireContext(), "pin:app", true)
                    renderSecurity()
                }, onFallback = {})
        })
    }

    private fun exportEncryptedBackup(uri: Uri) {
        requestBackupPassword(confirm = true) { pass ->
            val app = requireActivity().application
            // La copia sigue aunque se salga de Ajustes, y el aviso dice la verdad.
            model.viewModelScope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        requireNotNull(app.contentResolver.openOutputStream(uri,"w")).use { out ->
                            EncryptedBackups.write(app,out,pass)
                        }
                    }
                    Toast.makeText(app,R.string.encrypted_backup_saved,Toast.LENGTH_LONG).show()
                } catch (_: Exception) {
                    Toast.makeText(app,R.string.encrypted_backup_error,Toast.LENGTH_LONG).show()
                } finally { pass.fill('\u0000') }
            }
        }
    }

    private fun importSelectedBackup(uri: Uri) {
        val app = requireActivity().application
        viewLifecycleOwner.lifecycleScope.launch {
            val encrypted = withContext(Dispatchers.IO) { EncryptedBackups.isEncrypted(app,uri) }
            if (!encrypted) {
                // Compatibilidad con copias ZIP/XML antiguas seleccionadas expresamente.
                model.importBackup(uri)
                return@launch
            }
            requestBackupPassword(confirm = false) { password ->
                viewLifecycleOwner.lifecycleScope.launch {
                    var file: File? = null
                    try {
                        file = withContext(Dispatchers.IO) {
                            requireNotNull(app.contentResolver.openInputStream(uri)).use { input ->
                                EncryptedBackups.decryptToCache(app,input,password)
                            }.also { file = it }
                        }
                        importDecryptedBackup(requireNotNull(file))
                    } catch (error: Exception) {
                        file?.delete()
                        if (error is CancellationException) throw error
                        Toast.makeText(app,R.string.wrong_backup_password,Toast.LENGTH_LONG).show()
                    } finally { password.fill('\u0000') }
                }
            }
        }
    }

    private fun showCrashReport() {
        val app = requireActivity().application
        val reportText = NotasErrorReport.read(app)
        if (reportText.isBlank()) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.crash_report_open)
                .setMessage(R.string.crash_report_empty)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.crash_report_open)
            .setMessage(reportText.takeLast(10000))
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.crash_report_clear) { _, _ ->
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.crash_report_clear)
                    .setMessage(R.string.crash_report_clear_confirm)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.crash_report_clear) { _, _ ->
                        NotasErrorReport.delete(app)
                    }
                    .show()
            }
            .setPositiveButton(R.string.crash_report_share) { _, _ ->
                try {
                    val file = NotasErrorReport.file(app)
                    val uri = FileProvider.getUriForFile(
                        requireContext(), "${requireContext().packageName}.provider", file)
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        clipData = android.content.ClipData.newUri(
                            requireContext().contentResolver, "Notas-Reporte.txt", uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(
                        share, getString(R.string.crash_report_share)).apply {
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    })
                } catch (_: Exception) {
                    Toast.makeText(requireContext(),
                        R.string.crash_report_share_failed, Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    private fun openLink(link: String) {
        val uri = Uri.parse(link)
        val intent = Intent(Intent.ACTION_VIEW, uri)
        try {
            startActivity(intent)
        } catch (exception: ActivityNotFoundException) {
            Toast.makeText(requireContext(), R.string.install_a_browser, Toast.LENGTH_LONG).show()
        }
    }
}
