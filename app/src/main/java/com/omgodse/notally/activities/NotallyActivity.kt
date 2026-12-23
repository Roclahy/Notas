package com.omgodse.notally.activities

import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import com.omgodse.notally.miscellaneous.IO
import com.omgodse.notally.miscellaneous.themeColor
import com.omgodse.notally.miscellaneous.surface
import com.omgodse.notally.miscellaneous.pressable
import com.omgodse.notally.miscellaneous.rounded
import com.omgodse.notally.miscellaneous.goldFill
import com.omgodse.notally.miscellaneous.ink
import com.omgodse.notally.miscellaneous.dp
import androidx.core.view.doOnPreDraw
import android.view.ViewGroup
import com.omgodse.notally.miscellaneous.regularFont
import com.omgodse.notally.view.RowGroup.Companion.section
import com.omgodse.notally.view.KeyboardFollower
import com.omgodse.notally.view.NoteTransition
import com.omgodse.notally.view.Sheet
import com.omgodse.notally.view.Springs
import com.omgodse.notally.view.RevealLayout
import com.omgodse.notally.security.FolderAccess
import com.omgodse.notally.miscellaneous.dangerInk
import com.omgodse.notally.miscellaneous.goldInk
import com.omgodse.notally.miscellaneous.AppScope
import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import com.omgodse.notally.security.PinSecurity
import com.omgodse.notally.security.PinDialogs
import com.omgodse.notally.security.BiometricSecurity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.LayerDrawable
import com.omgodse.notally.security.SecureMedia
import java.io.File
import java.util.UUID
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ImageView
import com.google.android.material.bottomsheet.BottomSheetDialog
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.util.TypedValue
import android.view.KeyEvent
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup.LayoutParams
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.viewModels
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Observer
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.transition.Transition
import androidx.transition.TransitionManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.transition.MaterialFade
import com.omgodse.notally.R
import com.omgodse.notally.backup.RoseDriveState
import com.omgodse.notally.backup.BackupScheduler
import com.omgodse.notally.room.NotallyDatabase
import com.omgodse.notally.security.NotebookPassword
import com.omgodse.notally.security.NoteWallpaperStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.text.InputType
import android.widget.EditText
import android.widget.ImageButton
import com.omgodse.notally.databinding.ActivityNotallyBinding
import com.omgodse.notally.databinding.DialogProgressBinding
import com.omgodse.notally.databinding.DialogReminderBinding
import com.omgodse.notally.databinding.DialogColorBinding
import com.omgodse.notally.recyclerview.adapter.ColorAdapter
import com.omgodse.notally.recyclerview.ItemListener
import com.omgodse.notally.room.Color as NoteColor
import com.omgodse.notally.image.ImageError
import com.omgodse.notally.miscellaneous.Constants
import com.omgodse.notally.miscellaneous.Operations
import com.omgodse.notally.miscellaneous.add
import com.omgodse.notally.preferences.TextSize
import com.omgodse.notally.recyclerview.adapter.AudioAdapter
import com.omgodse.notally.recyclerview.adapter.ErrorAdapter
import com.omgodse.notally.recyclerview.adapter.PreviewImageAdapter
import com.omgodse.notally.room.Audio
import com.omgodse.notally.room.Folder
import com.omgodse.notally.room.Frequency
import com.omgodse.notally.room.Image
import com.omgodse.notally.room.Reminder
import com.omgodse.notally.room.Type
import com.omgodse.notally.viewmodels.NotallyModel
import com.omgodse.notally.widget.WidgetProvider
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Calendar

abstract class NotallyActivity(private val type: Type) : NotasBaseActivity() {

    internal lateinit var binding: ActivityNotallyBinding
    internal val model: NotallyModel by viewModels()
    private var permittedToSave = false
    private var noteLoadStarted = false
    private var pendingState: Bundle? = null
    private var syncActionButton: ImageButton? = null
    private var editorDirty = false
    private var metadataExpanded = false
    private var smartColorJob: kotlinx.coroutines.Job? = null
    private var wallpaperJob: kotlinx.coroutines.Job? = null
    private var wallpaper: Pair<String, android.graphics.Bitmap>? = null

    /** Lo que se desplaza: el texto en las notas, la propia lista en las listas de tareas. */
    protected val content: View get() = if (type == Type.LIST) binding.RecyclerView else binding.ScrollView

    protected fun markNoteEdited() {
        if (model.type == Type.LIST) updateCharacterCount()
        editorDirty = true
        updateNoteSyncIndicator()
    }

    private fun setupCollapsibleMetadata() {
        // Siempre cerrado al entrar. No cambia la fecha ni el contenido.
        metadataExpanded = false
        binding.StatsRow.visibility = View.GONE
        binding.StatsChevron.rotation = 0f
        updateMetadataAccessibility()
        binding.MetadataToggle.setOnClickListener {
            metadataExpanded = !metadataExpanded
            android.transition.TransitionManager.beginDelayedTransition(
                binding.InfoPills,
                android.transition.AutoTransition().apply { duration = 180L }
            )
            binding.StatsRow.visibility = if (metadataExpanded) View.VISIBLE else View.GONE
            binding.StatsChevron.animate()
                .rotation(if (metadataExpanded) 180f else 0f)
                .setDuration(180L)
                .start()
            updateMetadataAccessibility()
        }
    }

    private fun updateMetadataAccessibility() {
        val action = if (metadataExpanded) R.string.notas_hide_statistics
            else R.string.notas_show_statistics
        binding.MetadataToggle.contentDescription =
            "${binding.DateCreated.text}. ${getString(action)}"
    }

    // --- Apertura y cierre

    override val amoledTheme = R.style.EditorAmoled
    private lateinit var reveal: RevealLayout
    private lateinit var opening: Springs.Value
    private var fromHome = false
    private var closing = false
    private var closed = false
    private var stored = false

    private fun setupReveal(restored: Boolean) {
        fromHome = intent.getBooleanExtra(NoteTransition.EXTRA, false)
        reveal = RevealLayout(this)
        reveal.contentColor = themeColor(android.R.attr.colorBackground)
        binding.root.setBackgroundColor(reveal.contentColor)
        reveal.addView(binding.root)
        opening = Springs.Value(this, Springs.open, 1f, 1f / 600f) { value ->
            reveal.progress = value
            if (fromHome) NoteTransition.progress(value)
        }
        // Desde el widget, un aviso o «Compartir» no hay fila de la que nacer.
        if (restored || isTaskRoot || !Springs.enabled(this)) return
        reveal.progress = 0f
        reveal.doOnPreDraw {
            if (closing) return@doOnPreDraw
            anchor(intent.getLongExtra(Constants.SelectedBaseNote, 0L))
            opening.snapTo(0f)
            opening.to(1f) { NoteTransition.showSource() }
        }
    }

    /** Busca la fila de la nota y la mide con Inicio en su tamaño real. */
    private fun anchor(id: Long) {
        reveal.origin = null
        reveal.picture = null
        if (!fromHome) return
        val view = NoteTransition.viewFor(id, type == Type.LIST) ?: return
        val shown = opening.value
        NoteTransition.progress(0f)
        reveal.origin = NoteTransition.bounds(view, reveal)
        NoteTransition.progress(shown)
        if (id > 0L) {
            reveal.originRadius = dp(18f)
            reveal.originColor = surface
            reveal.picture = NoteTransition.picture(view)
        } else {
            reveal.originRadius = view.height / 2f
            reveal.originColor = if (type == Type.LIST) surface else goldFill
        }
        NoteTransition.hide(view)
    }

    /** Empieza a cerrarse al instante; el guardado termina en paralelo. */
    private fun startClosing() {
        closing = true
        closed = false
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(binding.root.windowToken, 0)
        if (isTaskRoot || !Springs.enabled(this)) {
            closed = true
            return
        }
        // Una nota que cambia de sitio (eliminada, archivada, movida) no vuelve a su fila.
        if (!opening.isRunning && opening.value >= 1f) {
            if (leavesHome) reveal.origin = null else anchor(model.id)
        }
        opening.to(0f) {
            closed = true
            leaveIfDone()
        }
    }

    private var leavesHome = false
    private var previousFolder: Folder? = null

    private fun leaveIfDone() {
        if (!closed || !stored) return
        NoteTransition.progress(0f)
        NoteTransition.showSource()
        super.finish()
        if (!isTaskRoot) overridePendingTransition(0, 0)
    }

    /**
     * «Atrás» cierra la búsqueda o la nota. Desde Android 14 el gesto arrastra la nota hacia su
     * fila y, al soltar, el cierre sigue desde ahí.
     */
    private val back = object : OnBackPressedCallback(true) {
        private var dragging = false

        override fun handleOnBackStarted(backEvent: BackEventCompat) {
            dragging = !closing && !model.searchEnabled.value && !isTaskRoot &&
                Springs.enabled(this@NotallyActivity)
            if (dragging && !opening.isRunning) anchor(model.id)
        }

        override fun handleOnBackProgressed(backEvent: BackEventCompat) {
            if (dragging) opening.snapTo(1f - 0.35f * backEvent.progress)
        }

        override fun handleOnBackCancelled() {
            if (dragging) opening.to(1f) { NoteTransition.showSource() }
            dragging = false
        }

        override fun handleOnBackPressed() {
            dragging = false
            if (model.searchEnabled.value) model.closeSearch() else finish()
        }
    }

    override fun onDestroy() {
        // Si el sistema cierra el editor a media animación, Inicio recupera su aspecto.
        if (isFinishing && fromHome) {
            NoteTransition.progress(0f)
            NoteTransition.showSource()
        }
        super.onDestroy()
    }

    override fun finish() {
        if (closing) return
        stored = !permittedToSave
        startClosing()
        if (stored) {
            leaveIfDone()
            return
        }
        // En el ámbito de la app: el guardado termina aunque Android destruya la pantalla.
        AppScope.launch {
            try {
                val savedId = model.saveNote()
                if (savedId > 0L) WidgetProvider.sendBroadcast(application, savedId)
                stored = true
                leaveIfDone()
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                android.util.Log.e("NotasLinkRecovery", "Failed to save note while exiting: ${error.javaClass.simpleName}")
                Toast.makeText(this@NotallyActivity, R.string.something_went_wrong,
                    Toast.LENGTH_LONG).show()
                // No cerrar sin un guardado correcto, ni eliminar el borrador.
                closing = false
                closed = false
                // Si iba a eliminarse o archivarse, no debe ocurrir más tarde sin pedirlo.
                previousFolder?.let { model.folder = it }
                previousFolder = null
                leavesHome = false
                opening.to(1f) { NoteTransition.showSource() }
            }
        }
    }

    override fun onStop() {
        // Home gesture and task switching do not call finish(). Preserve
        // unsaved edits even when the editor remains on the back stack.
        if (permittedToSave && editorDirty && !isFinishing) {
            AppScope.launch {
                // Lo que se escriba mientras se guarda vuelve a marcarla como pendiente.
                editorDirty = false
                try {
                    model.saveNote()
                } catch (error: Exception) {
                    editorDirty = true
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    android.util.Log.e("NotasLinkRecovery", "Failed to save note onStop: ${error.javaClass.simpleName}")
                }
            }
        }
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong("id", if (permittedToSave) model.id
            else intent.getLongExtra(Constants.SelectedBaseNote, 0L))
        // Una nota nueva aún no tiene id: su uuid permite reencontrarla si el proceso muere.
        if (permittedToSave) outState.putString("uuid", model.uuid)
        if (permittedToSave) {
            AppScope.launch {
                try {
                    val savedId = model.saveNote()
                    if (savedId > 0L) WidgetProvider.sendBroadcast(application, savedId)
                } catch (error: Exception) {
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    android.util.Log.e("NotasLinkRecovery", "Failed to save note during state change", error)
                }
            }
        }
    }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        model.type = type
        model.marker.color = ContextCompat.getColor(this, R.color.highlight)
        initialiseBinding()
        setupReveal(savedInstanceState != null)
        setContentView(reveal)
        KeyboardFollower.install(reveal, binding.FormatBar)
        onBackPressedDispatcher.addCallback(this, back)
        pendingState = savedInstanceState
        content.visibility = View.GONE
    }

    override fun onAppAccessGranted() {
        if (noteLoadStarted) return
        noteLoadStarted = true
        val requested = pendingState?.getLong("id")
            ?: intent.getLongExtra(Constants.SelectedBaseNote, 0L)
        val draft = pendingState?.getString("uuid")
        lifecycleScope.launch {
            val id = if (requested > 0L || draft.isNullOrBlank() || !model.isFirstInstance) requested
                else withContext(Dispatchers.IO) {
                    NotallyDatabase.getDatabase(application).getBaseNoteDao().getIdByUuid(draft)
                } ?: 0L
            openNote(id)
        }
    }

    private suspend fun openNote(id: Long) {
        if (id == 0L) {
            model.notebookId = intent.getLongExtra(Constants.SelectedNotebookId, 0L)
            loadAuthorizedNote(id)
            return
        }
        val folder = withContext(Dispatchers.IO) {
            val database = NotallyDatabase.getDatabase(application)
            database.getBaseNoteDao().get(id)?.notebookId?.takeIf { it > 0L }
                ?.let(database.getNotebookFolderDao()::getNow)
        }
        val openNote = {
            if (PinSecurity.noteLocked(this, id)) {
                PinDialogs.check(this, PinSecurity.noteKey(id), onVerified = {
                    window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                    loadAuthorizedNote(id)
                }, onCancel = { finish() })
            } else loadAuthorizedNote(id)
        }
        if (folder == null || folder.passwordHash.isBlank()) openNote()
        else FolderAccess.request(this, folder, onCancel = { finish() }) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            openNote()
        }
    }

    private fun loadAuthorizedNote(id: Long) {
        lifecycleScope.launch {
            try {
                if (model.isFirstInstance) {
                    model.setState(id)
                    if (model.isNewNote && intent.action == Intent.ACTION_SEND) {
                        handleSharedNote()
                    }
                    model.isFirstInstance = false
                }
                permittedToSave = true
                setupListeners()
                setStateFromModel()
                configureUI()
                editorDirty = false
                updateNoteSyncIndicator()
                content.visibility = View.VISIBLE
                binding.FormatBar.visibility = View.VISIBLE
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                // Rescate no destructivo de una nota cuyo formato no se pueda abrir.
                // El registro y sus adjuntos siguen íntegros en Room.
                permittedToSave = false
                android.util.Log.e("NotasLinkRecovery", "Unable to open note ID $id", error)
                Toast.makeText(this@NotallyActivity, R.string.something_went_wrong,
                    Toast.LENGTH_LONG).show()
                startActivity(Intent(this@NotallyActivity, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                finish()
            }
        }
    }


    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == Activity.RESULT_OK) {
            when (requestCode) {
                REQUEST_NOTE_WALLPAPER -> {
                    data?.data?.let(::saveNewWallpaper)
                }
                REQUEST_ADD_IMAGES -> {
                    val uri = data?.data
                    val clipData = data?.clipData
                    if (uri != null) {
                        val uris = arrayOf(uri)
                        model.addImages(uris)
                    } else if (clipData != null) {
                        val uris = Array(clipData.itemCount) { index -> clipData.getItemAt(index).uri }
                        model.addImages(uris)
                    }
                }
                REQUEST_VIEW_IMAGES -> {
                    val list = data?.getParcelableArrayListExtra<Image>(ViewImage.DELETED_IMAGES)
                    if (!list.isNullOrEmpty()) {
                        model.deleteImages(list)
                    }
                }
                REQUEST_SELECT_LABELS -> {
                    val list = data?.getStringArrayListExtra(SelectLabels.SELECTED_LABELS)
                    if (list != null && list != model.labels.value) {
                        model.labels.value = list
                    }
                }
                REQUEST_RECORD_AUDIO -> model.addAudio()
                REQUEST_PLAY_AUDIO -> {
                    val audio = data?.getParcelableExtra<Audio>(PlayAudio.AUDIO)
                    if (audio != null) {
                        model.deleteAudio(audio)
                    }
                }
            }
        }
        // Bug in Samsung: Even if permission was granted result code is RESULT_CANCELED
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (requestCode == REQUEST_ALARM_PERMISSION) {
                val manager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
                if (manager.canScheduleExactAlarms()) {
                    displayReminderDialog()
                }
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            REQUEST_NOTIFICATION_PERMISSION -> {
                if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    checkAlarmPermission()
                }
            }
            REQUEST_AUDIO_PERMISSION -> {
                if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    recordAudio()
                } else handleRejection()
            }
        }
    }


    abstract fun configureUI()

    open fun setupListeners() {
        binding.EnterTitle.doAfterTextChanged { text ->
            model.title = requireNotNull(text).trim().toString()
            markNoteEdited()
        }
        if (model.type == Type.NOTE) {
            binding.EnterBody.doAfterTextChanged { editable ->
                // Always keep the model synchronized with the actual editor.
                // Link-only changes are also bound explicitly in TakeNote.
                if (editable != null) model.body = editable
                updateCharacterCount()
                markNoteEdited()
            }
        }
    }

    private fun updateCharacterCount() {
        if (model.type == Type.LIST) {
            val total = model.items.count { it.body.isNotBlank() }
            val completed = model.items.count { it.body.isNotBlank() && it.checked }
            binding.WordCount.text = resources.getQuantityString(
                R.plurals.notas_tasks_total, total, total)
            binding.CharacterCount.text = resources.getQuantityString(
                R.plurals.notas_tasks_completed, completed, completed)
            return
        }
        val body = model.body.toString().replace("\uFFFC", "")
        val characters = body.codePointCount(0, body.length)
        val words = Regex("""[\p{L}\p{N}]+(?:['’_-][\p{L}\p{N}]+)*""")
            .findAll(body).count()
        binding.WordCount.text = resources.getQuantityString(
            R.plurals.notas_word_count, words, words)
        binding.CharacterCount.text = resources.getQuantityString(
            R.plurals.notas_character_count, characters, characters)
    }

    open fun setStateFromModel() {
        // Guardamos timestamp original: no usar la hora del dispositivo
        // en cada apertura ni reemplazarlo por la última modificación.
        val dateFormatter = DateFormat.getDateInstance(DateFormat.MEDIUM)
        val timeFormatter = android.text.format.DateFormat.getTimeFormat(this)
        val createdAt = java.util.Date(model.timestamp)
        binding.DateCreated.text =
            "${dateFormatter.format(createdAt)} · ${timeFormatter.format(createdAt)}"
        updateMetadataAccessibility()

        binding.EnterTitle.setText(model.title)
        updateCharacterCount()

        binding.EnterBody.setEditableFactory(object : Editable.Factory() {

            override fun newEditable(source: CharSequence?): Editable {
                return model.body
            }
        })
        val end = model.body.getSpanEnd(model.marker)
        if (end != -1) {
            binding.EnterBody.requestFocus()
            binding.EnterBody.setSelection(end)
        }
        // La carpeta se conoce después de cargar la nota; refrescar entonces
        // el wallpaper heredado y la paleta (no solo al cambiar el color).
        applyNoteAppearance(model.color.value)
    }


    private fun handleSharedNote() {
        val title = intent.getStringExtra(Intent.EXTRA_SUBJECT)

        val string = intent.getStringExtra(Intent.EXTRA_TEXT)
        val charSequence = intent.getCharSequenceExtra(Operations.extraCharSequence)
        val body = charSequence ?: string

        if (body != null) {
            model.body = Editable.Factory.getInstance().newEditable(body)
        }
        if (title != null) {
            model.title = title
        }
    }


    @RequiresApi(24)
    private fun checkAudioPermission() {
        val permission = Manifest.permission.RECORD_AUDIO
        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            if (shouldShowRequestPermissionRationale(permission)) {
                MaterialAlertDialogBuilder(this)
                    .setMessage(R.string.please_grant_notally_audio)
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.continue_) { _, _ ->
                        requestPermissions(arrayOf(permission), REQUEST_AUDIO_PERMISSION)
                    }
                    .show()
            } else requestPermissions(arrayOf(permission), REQUEST_AUDIO_PERMISSION)
        } else recordAudio()
    }

    private fun checkAlarmPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (manager.canScheduleExactAlarms()) {
                displayReminderDialog()
            } else {
                MaterialAlertDialogBuilder(this)
                    .setMessage(R.string.please_grant_notally_alarm)
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.continue_) { _, _ ->
                        val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                        intent.data = Uri.parse("package:$packageName")
                        startActivityForResult(intent, REQUEST_ALARM_PERMISSION)
                    }
                    .show()
            }
        } else displayReminderDialog()
    }

    private fun checkNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val permission = Manifest.permission.POST_NOTIFICATIONS
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                if (shouldShowRequestPermissionRationale(permission)) {
                    MaterialAlertDialogBuilder(this)
                        .setMessage(R.string.please_grant_notally_notification)
                        .setNegativeButton(R.string.cancel, null)
                        .setPositiveButton(R.string.continue_) { _, _ ->
                            requestPermissions(arrayOf(permission), REQUEST_NOTIFICATION_PERMISSION)
                        }
                        .show()
                } else requestPermissions(arrayOf(permission), REQUEST_NOTIFICATION_PERMISSION)
            } else checkAlarmPermission()
        } else checkAlarmPermission()
    }


    private fun recordAudio() {
        if (model.audioRoot != null) {
            val intent = Intent(this, RecordAudio::class.java)
            startActivityForResult(intent, REQUEST_RECORD_AUDIO)
        } else Toast.makeText(this, R.string.insert_an_sd_card_audio, Toast.LENGTH_LONG).show()
    }

    private fun handleRejection() {
        MaterialAlertDialogBuilder(this)
            .setMessage(R.string.to_record_audio)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.settings) { _, _ ->
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                intent.data = Uri.parse("package:${packageName}")
                startActivity(intent)
            }
            .show()
    }

    private fun selectImages() {
        if (model.imageRoot != null) {
            val intent = Intent(Intent.ACTION_GET_CONTENT)
            intent.type = "image/*"
            intent.putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            intent.addCategory(Intent.CATEGORY_OPENABLE)
            startActivityForResult(intent, REQUEST_ADD_IMAGES)
        } else Toast.makeText(this, R.string.insert_an_sd_card_images, Toast.LENGTH_LONG).show()
    }


    private fun share() {
        val body = when (type) {
            Type.NOTE -> model.body
            Type.LIST -> Operations.getSharedBody(this, model.items)
        }
        Operations.shareNote(this, model.title, body)
    }

    private fun label() {
        val intent = Intent(this, SelectLabels::class.java)
        intent.putStringArrayListExtra(SelectLabels.SELECTED_LABELS, model.labels.value)
        startActivityForResult(intent, REQUEST_SELECT_LABELS)
    }

    private fun moveAndClose(folder: Folder) {
        if (closing) return
        previousFolder = model.folder
        model.folder = folder
        leavesHome = true
        finish()
    }

    private fun delete() = moveAndClose(Folder.DELETED)

    private fun restore() = moveAndClose(Folder.NOTES)

    private fun archive() = moveAndClose(Folder.ARCHIVED)

    private fun deleteForever() {
        MaterialAlertDialogBuilder(this)
            .setMessage(R.string.delete_note_forever)
            .setPositiveButton(R.string.delete) { _, _ ->
                // Desde aquí nada puede volver a guardarla, ni al salir ni al ir a segundo plano.
                permittedToSave = false
                AppScope.launch {
                    try {
                        model.deleteBaseNote()
                        leavesHome = true
                        finish()
                    } catch (error: Exception) {
                        permittedToSave = true
                        android.util.Log.e("NotasEditor", "Unable to delete note: ${error.javaClass.simpleName}")
                        Toast.makeText(application, R.string.something_went_wrong, Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }


    private fun saveNewWallpaper(uri: Uri) {
        lifecycleScope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    NoteWallpaperStore.import(application, uri)
                }
                model.wallpaperName = saved
                markNoteEdited()
                applyNoteAppearance(model.color.value)
            } catch (error: Exception) {
                android.util.Log.e("RoseWallpaper", "Note wallpaper import failed", error)
                Toast.makeText(this@NotallyActivity,
                    R.string.wallpaper_invalid, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun applyNoteAppearance(noteColor: NoteColor, smartOverride: Int? = null) {
        // Modo Inteligente se recalcula al cambiar la primera foto.
        // El resultado en background solo se aplica si la nota sigue igual.
        if (smartOverride == null) {
            smartColorJob?.cancel()
            smartColorJob = null
            if (noteColor == NoteColor.INTELLIGENT) {
                val filename = model.images.value.firstOrNull()?.name
                if (filename != null) {
                    smartColorJob = lifecycleScope.launch {
                        val dominant = com.omgodse.notally.miscellaneous.SmartNoteColor
                            .dominant(application, model.imageRoot, filename)
                        if (dominant != null && model.color.value == NoteColor.INTELLIGENT &&
                            model.images.value.firstOrNull()?.name == filename) {
                            applyNoteAppearance(noteColor,
                                com.omgodse.notally.miscellaneous.SmartNoteColor.actualColor(dominant))
                        }
                    }
                }
            }
        }
        val isAmoled = com.omgodse.notally.preferences.Preferences
            .getInstance(application).isAmoledTheme()
        val colorInt = smartOverride ?:
            if (isAmoled && (noteColor == NoteColor.DEFAULT ||
                    noteColor == NoteColor.INTELLIGENT)) Color.BLACK
            else Operations.extractColor(noteColor, this)
        loadWallpaper()
        var backgroundColor = colorInt
        var hasWallpaper = false
        var foreground = if (smartOverride != null)
            com.omgodse.notally.miscellaneous.SmartNoteColor.textColor(colorInt)
        else if (androidx.core.graphics.ColorUtils.calculateLuminance(colorInt) < 0.48)
            Color.WHITE else 0xFF222225.toInt()
        wallpaper?.second?.let { bitmap ->
            val avg = NoteWallpaperDrawable.average(bitmap)
            val darkText = androidx.core.graphics.ColorUtils.calculateLuminance(avg) > 0.6
            foreground = if (darkText) 0xFF151924.toInt() else Color.WHITE
            backgroundColor = avg
            binding.root.background = NoteWallpaperDrawable(bitmap, darkText)
            hasWallpaper = true
        }
        // El lienzo de escritura conserva su color real: en AMOLED se mantiene
        // #000000, sin gradientes ni velos que afecten la legibilidad.
        if (!hasWallpaper) binding.root.setBackgroundColor(colorInt)
        // Encabezado opaco: el contenido nunca debe leerse tras los iconos.
        val headerSurface = if (hasWallpaper) backgroundColor else colorInt
        binding.RecyclerView.setBackgroundColor(if (hasWallpaper) Color.TRANSPARENT else colorInt)
        reveal.contentColor = headerSurface
        paintFormatBar(foreground, headerSurface)
        onForegroundChanged(foreground)
        binding.ToolbarContainer.setBackgroundColor(headerSurface)
        binding.Toolbar.setBackgroundColor(headerSurface)
        binding.Search.setBackgroundColor(headerSurface)
        binding.EnterTitle.setTextColor(foreground)
        binding.EnterBody.setTextColor(foreground)
        binding.EnterTitle.setHintTextColor(
            androidx.core.graphics.ColorUtils.setAlphaComponent(foreground, 165))
        binding.EnterBody.setHintTextColor(
            androidx.core.graphics.ColorUtils.setAlphaComponent(foreground, 165))
        val metadataColor = androidx.core.graphics.ColorUtils.setAlphaComponent(foreground, 180)
        listOf(binding.DateCreated, binding.WordCount,
            binding.CharacterCount, binding.StatsSeparator).forEach { view ->
            view.background = null
            view.setTextColor(metadataColor)
        }
        binding.DateIcon.imageTintList = ColorStateList.valueOf(metadataColor)
        binding.StatsChevron.imageTintList = ColorStateList.valueOf(metadataColor)
        for (i in 0 until binding.Toolbar.menu.size()) {
            binding.Toolbar.menu.getItem(i).icon?.mutate()?.setTint(foreground)
        }
        binding.Toolbar.navigationIcon?.mutate()?.setTint(foreground)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            window.statusBarColor = Color.TRANSPARENT
            androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
                .isAppearanceLightStatusBars = androidx.core.graphics.ColorUtils.calculateLuminance(backgroundColor) > 0.55
        }
    }

    /**
     * Si la nota no tiene fondo propio, hereda el de su carpeta. Consultar la carpeta y
     * descifrar la foto ocurre fuera del hilo principal; solo se repinta si algo cambió.
     */
    private fun loadWallpaper() {
        wallpaperJob?.cancel()
        val own = model.wallpaperName
        val notebook = model.notebookId
        wallpaperJob = lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                try {
                    val name = own.ifBlank {
                        if (notebook > 0L) NotallyDatabase.getDatabase(application).getNotebookFolderDao()
                            .getNow(notebook)?.wallpaperName.orEmpty() else ""
                    }
                    val file = File(application.filesDir, "SecureMedia/Wallpapers/$name")
                    if (name.isBlank() || !file.exists()) null
                    else if (wallpaper?.first == name) wallpaper
                    else SecureMedia.openDecrypted(application, file).use {
                        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 4 })
                    }?.let { name to it }
                } catch (_: Exception) { null }
            }
            if (loaded?.first != wallpaper?.first) {
                wallpaper = loaded
                applyNoteAppearance(model.color.value)
            }
        }
    }

    // --- Barra de formato

    private val formatButtons = ArrayList<ImageButton>()
    private var formatActive = Color.GRAY

    /** Cada editor añade los suyos; foto, audio y dibujo son comunes. */
    protected open fun setupFormatBar() {
        addFormatButton(R.drawable.solar_gallery, R.string.add_images) { selectImages() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            addFormatButton(R.drawable.record_audio, R.string.record_audio) { checkAudioPermission() }
        }
        addFormatButton(R.drawable.notas_draw, R.string.draw_with_finger) { draw() }
    }

    protected fun addFormatButton(icon: Int, description: Int, action: () -> Unit): ImageButton {
        val button = ImageButton(this).apply {
            setImageResource(icon)
            contentDescription = getString(description)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            background = pressable(radius = dp(20f))
            setPadding(0, dp(9), 0, dp(9))
            Springs.pressable(this)
            setOnClickListener { action() }
        }
        binding.FormatBar.addView(button, LinearLayout.LayoutParams(0, dp(40), 1f))
        formatButtons += button
        return button
    }

    private fun paintFormatBar(foreground: Int, surface: Int) {
        // El fondo sale del color de la nota para combinar con cualquier color o foto.
        val bar = androidx.core.graphics.ColorUtils.blendARGB(surface, foreground, 0.11f)
        binding.FormatBar.background = rounded(bar, dp(26f))
        formatActive = androidx.core.graphics.ColorUtils.blendARGB(surface, foreground, 0.28f)
        formatButtons.forEach { it.imageTintList = ColorStateList.valueOf(foreground) }
        onFormatStateChanged()
    }

    protected open fun onFormatStateChanged() {}

    /** El texto cambia de color según el fondo de la nota. */
    protected open fun onForegroundChanged(color: Int) {}

    protected fun setFormatActive(button: ImageButton, active: Boolean) {
        if (button.isSelected == active && active) return
        button.isSelected = active
        button.background = pressable(if (active) rounded(formatActive, dp(14f)) else null, dp(14f))
    }

    private fun draw() = startActivityForResult(Intent(this, DrawingActivity::class.java), REQUEST_ADD_IMAGES)

    private fun setupColor() {
        model.color.observe(this, Observer { color ->
            if (permittedToSave) markNoteEdited()
            applyNoteAppearance(color)
        })
    }


    private fun setupImages() {
        val adapter = PreviewImageAdapter(model.imageRoot) { position ->
            val intent = Intent(this, ViewImage::class.java)
            intent.putExtra(ViewImage.POSITION, position)
            intent.putExtra(Constants.SelectedBaseNote, model.id)
            startActivityForResult(intent, REQUEST_VIEW_IMAGES)
        }

        adapter.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {

            override fun onItemRangeInserted(positionStart: Int, itemCount: Int) {
                binding.ImagePreview.scrollToPosition(positionStart)
            }
        })

        binding.ImagePreview.setHasFixedSize(true)
        binding.ImagePreview.adapter = adapter
        binding.ImagePreview.layoutManager = LinearLayoutManager(this, RecyclerView.HORIZONTAL, false)
        PagerSnapHelper().attachToRecyclerView(binding.ImagePreview)

        model.images.observe(this, Observer { list ->
            if (permittedToSave) markNoteEdited()
            adapter.submitList(list)
            binding.ImagePreview.isVisible = list.isNotEmpty()
            if (model.color.value == NoteColor.INTELLIGENT) {
                applyNoteAppearance(NoteColor.INTELLIGENT)
            }
        })

        val dialogBinding = DialogProgressBinding.inflate(layoutInflater)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.adding_images)
            .setView(dialogBinding.root)
            .setCancelable(false)
            .create()

        model.addingImages.observe(this, Observer { progress ->
            if (progress.inProgress) {
                dialog.show()
                dialogBinding.ProgressBar.max = progress.total
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    dialogBinding.ProgressBar.setProgress(progress.current, true)
                } else dialogBinding.ProgressBar.progress = progress.current
                dialogBinding.Count.text = getString(R.string.count, progress.current, progress.total)
            } else dialog.dismiss()
        })

        model.eventBus.observe(this, Observer { event ->
            event.handle { errors -> displayImageErrors(errors) }
        })
    }

    private fun displayImageErrors(errors: List<ImageError>) {
        val recyclerView = RecyclerView(this)
        recyclerView.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        recyclerView.adapter = ErrorAdapter(errors)
        recyclerView.layoutManager = LinearLayoutManager(this)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            recyclerView.scrollIndicators = View.SCROLL_INDICATOR_TOP or View.SCROLL_INDICATOR_BOTTOM
        }

        val title = resources.getQuantityString(R.plurals.cant_add_images, errors.size, errors.size)
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(recyclerView)
            .setNegativeButton(R.string.cancel, null)
            .setCancelable(false)
            .show()
    }

    private fun setupAudios() {
        val adapter = AudioAdapter { position: Int ->
            if (position != -1) {
                val audio = model.audios.value[position]
                val intent = Intent(this, PlayAudio::class.java)
                intent.putExtra(PlayAudio.AUDIO, audio)
                startActivityForResult(intent, REQUEST_PLAY_AUDIO)
            }
        }
        binding.AudioRecyclerView.adapter = adapter

        model.audios.observe(this, Observer { list ->
            if (permittedToSave) markNoteEdited()
            adapter.submitList(list)
            binding.AudioHeader.isVisible = list.isNotEmpty()
            binding.AudioRecyclerView.isVisible = list.isNotEmpty()
        })
    }


    private fun setupReminder() {
        val padding = (resources.displayMetrics.density * 16).toInt()
        val formatter = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        model.reminder.observe(this, Observer { reminder ->
            if (permittedToSave) markNoteEdited()
            if (reminder != null) {
                val date = formatter.format(reminder.timestamp)
                binding.Reminder.text = when (reminder.frequency) {
                    Frequency.ONCE -> date
                    Frequency.DAILY -> getString(R.string.repeats_daily, date)
                    Frequency.MONTHLY -> getString(R.string.repeats_monthly, date)
                }
                binding.Reminder.visibility = View.VISIBLE
                binding.DateCreated.visibility = View.VISIBLE
            } else {
                binding.Reminder.visibility = View.GONE
                binding.DateCreated.visibility = View.VISIBLE
            }
        })

        binding.Reminder.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setItems(R.array.reminder) { _, which ->
                    when (which) {
                        0 -> displayReminderDialog()
                        1 -> model.deleteReminder()
                    }
                }
                .show()
        }
    }

    private fun displayReminderDialog() {
        val dialogBinding = DialogReminderBinding.inflate(layoutInflater)

        var selectedYear = -1
        var selectedMonth = -1
        var selectedDay = -1
        var selectedHour = -1
        var selectedMinute = -1

        val dateFormatter = DateFormat.getDateInstance(DateFormat.FULL)
        val timeFormatter = DateFormat.getTimeInstance(DateFormat.SHORT)

        val dateListener = DatePickerDialog.OnDateSetListener { _, year, month, dayOfMonth ->
            selectedYear = year
            selectedMonth = month
            selectedDay = dayOfMonth
            val calendar = Calendar.getInstance()
            calendar.clear()
            calendar.set(selectedYear, selectedMonth, selectedDay)
            dialogBinding.Date.text = dateFormatter.format(calendar.timeInMillis)
        }
        val timeListener = TimePickerDialog.OnTimeSetListener { _, hourOfDay, minute ->
            selectedHour = hourOfDay
            selectedMinute = minute
            val calendar = Calendar.getInstance()
            calendar.clear()
            calendar.set(Calendar.HOUR_OF_DAY, selectedHour)
            calendar.set(Calendar.MINUTE, selectedMinute)
            dialogBinding.Time.text = timeFormatter.format(calendar.timeInMillis)
        }
        dialogBinding.Date.setOnClickListener {
            val calendar = Calendar.getInstance()
            val year = calendar.get(Calendar.YEAR)
            val month = calendar.get(Calendar.MONTH)
            val day = calendar.get(Calendar.DAY_OF_MONTH)
            val dialog = DatePickerDialog(this, dateListener, year, month, day)
            dialog.datePicker.minDate = calendar.timeInMillis
            dialog.show()
        }
        dialogBinding.Time.setOnClickListener {
            val calendar = Calendar.getInstance()
            val hour = calendar.get(Calendar.HOUR_OF_DAY)
            val minute = calendar.get(Calendar.MINUTE)
            TimePickerDialog(this, timeListener, hour, minute, false).show()
        }

        var selectedFrequency = 0
        val labels = resources.getStringArray(R.array.frequencies)
        dialogBinding.Frequency.text = labels[selectedFrequency]
        dialogBinding.Frequency.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.select_frequency)
                .setSingleChoiceItems(labels, selectedFrequency) { dialog, which ->
                    selectedFrequency = which
                    dialogBinding.Frequency.text = labels[selectedFrequency]
                    dialog.dismiss()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.set_reminder)
            .setView(dialogBinding.root)
            .setPositiveButton(R.string.save) { _, _ ->
                if (selectedYear != -1 && selectedHour != -1) {
                    val frequency = Frequency.entries[selectedFrequency]
                    val calendar = Calendar.getInstance()
                    calendar.clear()
                    calendar.set(selectedYear, selectedMonth, selectedDay, selectedHour, selectedMinute)
                    val reminder = Reminder(calendar.timeInMillis, frequency)
                    model.setReminder(reminder)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }


    private fun setupSearch() {
        binding.Search.setNavigationOnClickListener { model.closeSearch() }

        val menu = binding.Search.menu
        menu.add(R.string.previous, R.drawable.previous) { model.findPrevious() }
        menu.add(R.string.next, R.drawable.next) { model.findNext() }

        val manager = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager

        val transition = MaterialFade()
        transition.secondaryAnimatorProvider = null
        transition.addListener(object : Transition.TransitionListener {

            override fun onTransitionEnd(transition: Transition) {
                if (binding.Search.visibility == View.VISIBLE) {
                    binding.EnterSearchKeyword.requestFocus()
                    manager.showSoftInput(binding.EnterSearchKeyword, InputMethodManager.SHOW_IMPLICIT)
                } else {
                    binding.EnterSearchKeyword.text.clear()
                    manager.hideSoftInputFromWindow(binding.EnterSearchKeyword.windowToken, 0)
                }
            }

            override fun onTransitionStart(transition: Transition) {}

            override fun onTransitionCancel(transition: Transition) {}

            override fun onTransitionPause(transition: Transition) {}

            override fun onTransitionResume(transition: Transition) {}
        })

        model.searchEnabled.observe(this, Observer { enabled ->
            TransitionManager.beginDelayedTransition(binding.ToolbarContainer, transition)
            if (enabled) {
                binding.Search.visibility = View.VISIBLE
            } else {
                binding.Search.visibility = View.GONE
            }
        })

        model.searchBus.observe(this) { event ->
            event.handle { end ->
                binding.EnterBody.requestFocus()
                binding.EnterBody.setSelection(end)
            }
        }

        binding.EnterSearchKeyword.setText(model.query)
        binding.EnterSearchKeyword.doAfterTextChanged { text ->
            model.query = requireNotNull(text).trim().toString()
        }

        binding.EnterSearchKeyword.setOnEditorActionListener { _, actionId, event ->
            val searchPressed = (actionId == EditorInfo.IME_ACTION_SEARCH)
            val enterPressed = if (event != null) {
                event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            } else false

            if (searchPressed || enterPressed) {
                model.findNext()
            }

            return@setOnEditorActionListener false
        }
    }

    private var noteSyncJob: kotlinx.coroutines.Job? = null

    private fun updateNoteSyncIndicator() {
        val button = syncActionButton ?: return
        val id = model.id
        val dirty = editorDirty
        noteSyncJob?.cancel()
        noteSyncJob = lifecycleScope.launch {
            // Leer y descifrar la nota no debe ocurrir en el hilo principal.
            val synced = !dirty && id > 0L && kotlinx.coroutines.withContext(
                kotlinx.coroutines.Dispatchers.IO) {
                NotallyDatabase.getDatabase(application).getBaseNoteDao().get(id)
                    ?.let { RoseDriveState.noteSynced(this@NotallyActivity, it) } == true
            }
            button.setImageResource(if (synced) R.drawable.refresh_cw else R.drawable.refresh_cw_off)
            button.imageTintList = ColorStateList.valueOf(
                androidx.core.content.ContextCompat.getColor(this@NotallyActivity,
                    if (synced) R.color.NotasGoldInk else R.color.NotasMuted))
            button.contentDescription = getString(
                if (synced) R.string.sync_note_uploaded else R.string.sync_note_pending)
        }
    }

    private fun forceCurrentNoteSync() {
        lifecycleScope.launch {
            // Guarda el contenido actual antes de crear la copia cifrada.
            if (permittedToSave) {
                val savedId = model.saveNote()
                if (savedId > 0L) editorDirty = false
            }
            if (BackupScheduler.force(application)) {
                Toast.makeText(this@NotallyActivity, R.string.sync_queued, Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this@NotallyActivity, R.string.sync_not_configured, Toast.LENGTH_LONG).show()
            }
            updateNoteSyncIndicator()
        }
    }

    private fun setupToolbar() {
        binding.Toolbar.setNavigationOnClickListener { finish() }
        val menu = binding.Toolbar.menu
        menu.clear()

        // ActionView compacto para que el indicador preceda al PIN.
        val dp = resources.displayMetrics.density
        val sync = ImageButton(this).apply {
            layoutParams = android.view.ViewGroup.LayoutParams((44 * dp).toInt(), (42 * dp).toInt())
            background = android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(androidx.core.graphics.ColorUtils.setAlphaComponent(this@NotallyActivity.goldInk, 0x33)), null, null)
            setPadding((10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt())
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            setOnClickListener { forceCurrentNoteSync() }
        }
        syncActionButton = sync
        menu.add(R.string.sync_pending).apply {
            setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
            actionView = sync
        }
        RoseDriveState.revision.observe(this) { updateNoteSyncIndicator() }
        updateNoteSyncIndicator()

        val pin = menu.add(R.string.pin, R.drawable.pin) { model.togglePin() }
        pin.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        model.pinned.observe(this, Observer { pinned ->
            bindPinned(pin, pinned)
            if (permittedToSave) markNoteEdited()
        })
        menu.add(R.string.share, R.drawable.share) { share() }
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        menu.add(R.string.more_options, R.drawable.notas_more) { showActionsSheet() }
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
    }

    private fun showNoteColorPicker() {
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.change_color).create()
        val colorAdapter = ColorAdapter(object : ItemListener {
            override fun onClick(position: Int) {
                dialog.dismiss()
                model.color.value = NoteColor.entries[position]
            }
            override fun onLongClick(position: Int) {}
        })
        val palette = DialogColorBinding.inflate(layoutInflater)
        palette.RecyclerView.adapter = colorAdapter
        palette.IntelligentOption.setOnClickListener {
            dialog.dismiss()
            model.color.value = NoteColor.INTELLIGENT
        }
        dialog.setView(palette.root)
        dialog.show()
    }

    private fun moveToNotebook() {
        lifecycleScope.launch {
            val folders = withContext(Dispatchers.IO) {
                NotallyDatabase.getDatabase(application).getNotebookFolderDao().listOnce()
            }
            val labels = listOf(getString(R.string.notebook_unfiled)) + folders.map { it.name }
            MaterialAlertDialogBuilder(this@NotallyActivity)
                .setTitle(R.string.notebook_move)
                .setItems(labels.toTypedArray()) { _, which ->
                    val folder = folders.getOrNull(which - 1)
                    val move = {
                        model.notebookId = folder?.id ?: 0L
                        markNoteEdited()
                        applyNoteAppearance(model.color.value)
                    }
                    if (folder == null) move()
                    else FolderAccess.request(this@NotallyActivity, folder, onVerified = move)
                }.show()
        }
    }

    /** Proporcionada por el editor de notas; no existe en las listas de tareas. */
    protected open fun showIncomingLinks() {}

    private fun showActionsSheet() {
        val sheet = Sheet(this)
        val locked = model.id > 0L && PinSecurity.noteLocked(this, model.id)
        val tiles = LinearLayout(this)
        fun tile(title: Int, icon: Int, handler: () -> Unit) {
            tiles.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER
                background = pressable(rounded(surface, dp(16f)), dp(16f))
                addView(ImageView(this@NotallyActivity).apply {
                    setImageResource(icon)
                    imageTintList = ColorStateList.valueOf(goldInk)
                }, LinearLayout.LayoutParams(dp(23), dp(23)))
                addView(TextView(this@NotallyActivity).apply {
                    setText(title)
                    textSize = 12f
                    maxLines = 1
                    setTextColor(ink)
                    typeface = regularFont
                    gravity = android.view.Gravity.CENTER
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(dp(4), dp(5), dp(4), 0)
                }, LinearLayout.LayoutParams(-1, -2))
                Springs.pressable(this)
                setOnClickListener { sheet.dismiss(); handler() }
            }, LinearLayout.LayoutParams(0, dp(70), 1f).apply { if (tiles.childCount > 0) marginStart = dp(8) })
        }
        tile(if (model.pinned.value) R.string.unpin else R.string.pin,
            if (model.pinned.value) R.drawable.unpin else R.drawable.pin) { model.togglePin() }
        tile(R.string.notas_tile_move, R.drawable.notas_nav_folder) { moveToNotebook() }
        if (locked) tile(R.string.notas_tile_unlock, R.drawable.notas_lock) { removePin() }
        else tile(R.string.notas_tile_lock, R.drawable.notas_lock) { lockNote() }
        tile(R.string.notas_tile_remind, R.drawable.reminder) { checkNotificationPermission() }
        sheet.content.addView(tiles, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

        val note = sheet.content.section()
        if (model.type == Type.NOTE) {
            note.row(R.string.search, R.drawable.search, onClick = sheet.closing { model.searchEnabled.value = true })
        }
        note.row(R.string.labels, R.drawable.label, onClick = sheet.closing { label() })
        if (model.type == Type.NOTE) {
            note.row(R.string.backlinks, R.drawable.solar_backlink, onClick = sheet.closing { showIncomingLinks() })
        }
        note.row(R.string.share, R.drawable.share, onClick = sheet.closing { share() })

        val add = sheet.content.section()
        add.row(R.string.add_images, R.drawable.solar_gallery, onClick = sheet.closing { selectImages() })
        add.row(R.string.draw_with_finger, R.drawable.notas_draw, onClick = sheet.closing { draw() })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            add.row(R.string.record_audio, R.drawable.record_audio, onClick = sheet.closing { checkAudioPermission() })
        }

        val look = sheet.content.section()
        look.row(R.string.change_color, R.drawable.change_color, onClick = sheet.closing { showNoteColorPicker() })
        look.row(R.string.wallpaper_custom, R.drawable.solar_wallpaper, onClick = sheet.closing {
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "image/*"
                addCategory(Intent.CATEGORY_OPENABLE)
                putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            }, REQUEST_NOTE_WALLPAPER)
        })
        if (model.wallpaperName.isNotBlank()) {
            look.row(R.string.wallpaper_remove, R.drawable.solar_clear, onClick = sheet.closing {
                model.wallpaperName = ""
                markNoteEdited()
                applyNoteAppearance(model.color.value)
            })
        }
        if (locked && BiometricSecurity.supported(this)) {
            val enabled = BiometricSecurity.isEnabled(this, PinSecurity.noteKey(model.id))
            sheet.content.section().row(
                if (enabled) R.string.disable_note_biometric else R.string.enable_note_biometric,
                R.drawable.solar_key, onClick = sheet.closing { toggleNoteBiometric() })
        }

        if (model.folder != Folder.DELETED) {
            val archived = model.folder == Folder.ARCHIVED
            sheet.content.section().row(
                if (archived) R.string.unarchive else R.string.archive,
                if (archived) R.drawable.unarchive else R.drawable.archive,
                onClick = sheet.closing { if (archived) restore() else archive() })
            sheet.content.section().row(R.string.delete, R.drawable.delete, danger = true,
                onClick = sheet.closing { delete() })
        } else {
            sheet.content.section().row(R.string.restore, R.drawable.restore, onClick = sheet.closing { restore() })
            sheet.content.section().row(R.string.delete_forever, R.drawable.delete, danger = true,
                onClick = sheet.closing { deleteForever() })
        }
        sheet.show()
    }

    private fun toggleNoteBiometric() {
        val key = PinSecurity.noteKey(model.id)
        PinDialogs.check(this, key, onVerified = {
            if (BiometricSecurity.isEnabled(this, key)) {
                BiometricSecurity.setEnabled(this, key, false)
            } else {
                BiometricSecurity.authenticate(this,
                    getString(R.string.biometric_unlock), onAuthenticated = {
                        BiometricSecurity.setEnabled(this, key, true)
                    }, onFallback = {})
            }
        })
    }

    private fun removePin() {
        PinDialogs.check(this, PinSecurity.noteKey(model.id), onVerified = {
            PinSecurity.removeNotePin(this, model.id)
            WidgetProvider.sendBroadcast(application, model.id)
        })
    }

    private fun lockNote() {
        if (!model.hasMeaningfulContent()) {
            Toast.makeText(this, R.string.notas_add_content_before_lock, Toast.LENGTH_SHORT).show()
            return
        }
        PinDialogs.setup(this) { pin ->
            lifecycleScope.launch {
                val savedId = model.saveNote()
                if (savedId > 0L) {
                    PinSecurity.setNotePin(this@NotallyActivity, savedId, pin)
                    WidgetProvider.sendBroadcast(application, savedId)
                }
            }
        }
    }

    private fun initialiseBinding() {
        binding = ActivityNotallyBinding.inflate(layoutInflater)
        when (type) {
            Type.NOTE -> {
                binding.AddItem.visibility = View.GONE
                (binding.RecyclerView.parent as ViewGroup).removeView(binding.RecyclerView)
            }
            Type.LIST -> {
                binding.EnterBody.visibility = View.GONE
                splitChecklist()
            }
        }
        setupCollapsibleMetadata()

        val bodySize = TextSize.getDisplayBodySize(model.textSize)

        binding.EnterTitle.typeface = androidx.core.content.res.ResourcesCompat.getFont(
            this, R.font.notas_sans).let { android.graphics.Typeface.create(it, android.graphics.Typeface.BOLD) }
        binding.EnterTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, TextSize.getEditTitleSize(model.textSize))
        binding.DateCreated.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        binding.Reminder.setTextSize(TypedValue.COMPLEX_UNIT_SP, bodySize)
        binding.EnterBody.setTextSize(TypedValue.COMPLEX_UNIT_SP, TextSize.getEditBodySize(model.textSize))

        model.labels.observe(this, Observer { labels ->
            if (permittedToSave) markNoteEdited()
            Operations.bindLabels(binding.LabelGroup, labels, bodySize)
        })

        setupColor()
        setupImages()
        setupAudios()
        setupReminder()
        setupToolbar()
        setupSearch()
        setupFormatBar()
        updateCharacterCount()

        binding.root.isSaveFromParentEnabled = false
    }


    /** Cabecera y final de una lista: filas de su propia RecyclerView, que así recicla las tareas. */
    protected lateinit var checklistTop: LinearLayout
        private set
    protected lateinit var checklistBottom: LinearLayout
        private set

    private fun splitChecklist() {
        fun group(vararg views: View) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            views.forEach { view ->
                (view.parent as ViewGroup).removeView(view)
                addView(view)
            }
        }
        checklistTop = group(binding.ImagePreview, binding.EnterTitle, binding.InfoPills, binding.Reminder)
        checklistBottom = group(binding.AudioHeader, binding.AudioRecyclerView, binding.LabelGroup)
        listOf<View>(binding.RecyclerView, binding.AddItem).forEach { (it.parent as ViewGroup).removeView(it) }
        val position = binding.root.indexOfChild(binding.ScrollView)
        binding.root.removeView(binding.ScrollView)
        binding.RecyclerView.overScrollMode = View.OVER_SCROLL_ALWAYS
        binding.root.addView(binding.RecyclerView, position, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun bindPinned(item: MenuItem, pinned: Boolean) {
        val icon: Int
        val title: Int
        if (pinned) {
            icon = R.drawable.unpin
            title = R.string.unpin
        } else {
            icon = R.drawable.pin
            title = R.string.pin
        }
        item.setTitle(title)
        item.setIcon(icon)
    }

    companion object {
        private const val REQUEST_NOTE_WALLPAPER = 74
        private const val REQUEST_ADD_IMAGES = 30
        private const val REQUEST_VIEW_IMAGES = 31
        private const val REQUEST_NOTIFICATION_PERMISSION = 32
        private const val REQUEST_SELECT_LABELS = 33
        private const val REQUEST_RECORD_AUDIO = 34
        private const val REQUEST_PLAY_AUDIO = 35
        private const val REQUEST_AUDIO_PERMISSION = 36
        private const val REQUEST_ALARM_PERMISSION = 37
    }
}