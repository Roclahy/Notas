package com.omgodse.notally.activities

import com.omgodse.notally.miscellaneous.IO
import com.omgodse.notally.miscellaneous.pressable
import androidx.activity.OnBackPressedCallback
import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.print.PostPDFGenerator
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.viewModels
import androidx.core.content.FileProvider
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.forEach
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavController
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.navOptions
import androidx.transition.AutoTransition
import androidx.transition.TransitionManager
import androidx.transition.TransitionSet
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.omgodse.notally.MenuDialog
import com.omgodse.notally.R
import com.omgodse.notally.backup.BackupScheduler
import com.omgodse.notally.backup.RoseDriveState
import com.omgodse.notally.databinding.ActivityMainBinding
import com.omgodse.notally.databinding.DialogColorBinding
import com.omgodse.notally.fragments.Deleted
import com.omgodse.notally.fragments.Labels
import com.omgodse.notally.fragments.NotallyFragment
import com.omgodse.notally.fragments.Screen
import com.omgodse.notally.miscellaneous.Constants
import com.omgodse.notally.miscellaneous.Operations
import com.omgodse.notally.miscellaneous.add
import com.omgodse.notally.miscellaneous.applySpans
import com.omgodse.notally.miscellaneous.dangerInk
import com.omgodse.notally.miscellaneous.dp
import com.omgodse.notally.miscellaneous.goldInk
import com.omgodse.notally.miscellaneous.ink
import com.omgodse.notally.miscellaneous.themeColor
import com.omgodse.notally.preferences.View as ViewPref
import com.omgodse.notally.recyclerview.ItemListener
import com.omgodse.notally.recyclerview.adapter.ColorAdapter
import com.omgodse.notally.room.BaseNote
import com.omgodse.notally.room.Color
import com.omgodse.notally.room.Folder
import com.omgodse.notally.room.Type
import com.omgodse.notally.view.KeyboardFollower
import com.omgodse.notally.view.NoteTransition
import com.omgodse.notally.view.Springs
import com.omgodse.notally.viewmodels.BaseNoteModel
import java.io.File
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : NotasBaseActivity(), NoteTransition.Source {

    private lateinit var binding: ActivityMainBinding
    private lateinit var navController: NavController

    private val model: BaseNoteModel by viewModels()
    private var selectedProtectedNotebook = false
    lateinit var folders: FolderManager
        private set
    private var screen: Screen? = null
    private var bottomInset = 0

    /** Atrás dentro de Inicio: salir de la selección o de la carpeta abierta. */
    private val innerBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (model.actionMode.enabled.value) model.actionMode.close(true)
            else selectNotebook(-1L, null, false)
        }
    }

    /** Solo se intercepta cuando hay algo que cerrar; si no, Android anima la salida. */
    private fun updateInnerBack() {
        innerBack.isEnabled = model.actionMode.enabled.value ||
            (navController.currentDestination?.id == R.id.Notes && model.selectedNotebookId.value != -1L)
    }

    override fun onStop() {
        // No conservar acceso a carpetas protegidas después de salir de Inicio.
        if (selectedProtectedNotebook) {
            selectNotebook(-1L, null, false)
        }
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        folders = FolderManager(this, model)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupInsets()
        setupNavigation()
        setupBottomBar()
        setupActionMode()
        setupSearch()
        setupSyncStatus()
        onBackPressedDispatcher.addCallback(this, innerBack)
        model.actionMode.enabled.observe(this) { updateInnerBack() }
        model.selectedNotebookId.observe(this) { updateInnerBack() }
        navController.addOnDestinationChangedListener { _, _, _ -> updateInnerBack() }
        if (savedInstanceState == null) intent.getLongExtra(EXTRA_LINKED_FOLDER, -1L)
            .takeIf { it > 0L }?.let(::openLinkedFolder)
    }

    override fun onResume() {
        super.onResume()
        NoteTransition.attach(this)
        NoteTransition.showSource()
        onEditorProgress(0f)
    }

    override fun onDestroy() {
        NoteTransition.detach(this)
        super.onDestroy()
    }

    // --- Transición con el editor

    override fun noteView(id: Long): View? = (activeScreen() as? NotallyFragment)?.noteView(id)

    override fun createButton(list: Boolean): View? =
        (if (list) binding.MakeList else binding.TakeNote).takeIf { it.isShown }

    /** Inicio se aleja un poco mientras la nota se abre. */
    override fun onEditorProgress(progress: Float) {
        val scale = 1f - 0.05f * progress.coerceIn(0f, 1f)
        binding.root.scaleX = scale
        binding.root.scaleY = scale
    }

    /** El editor dibuja su propia apertura: la del sistema se anula. */
    fun openEditor(intent: Intent) {
        startActivity(intent.putExtra(NoteTransition.EXTRA, true))
        overridePendingTransition(0, 0)
    }

    /** Solo se navega a una carpeta protegida tras verificar su contraseña. */
    private fun openLinkedFolder(folderId: Long) {
        lifecycleScope.launch {
            val folder = withContext(Dispatchers.IO) {
                com.omgodse.notally.room.NotallyDatabase.getDatabase(application)
                    .getNotebookFolderDao().getNow(folderId)
            }
            if (folder == null) {
                Toast.makeText(this@MainActivity, R.string.link_target_missing,
                    Toast.LENGTH_LONG).show()
                return@launch
            }
            folders.open(folder)
        }
    }

    private fun setupSyncStatus() {
        fun refresh() {
            if (navController.currentDestination?.id != R.id.Notes) return
            refreshSyncIcon()
        }
        model.allNotes.observe(this) { refresh() }
        RoseDriveState.revision.observe(this) { refresh() }
        binding.SyncStatus.setOnClickListener { requestManualBackup() }
        refresh()
    }

    private var syncIconJob: kotlinx.coroutines.Job? = null

    /**
     * El cálculo compara huellas de todas las notas y consulta carpetas: se hace
     * fuera del hilo principal y solo se pinta el resultado más reciente.
     */
    private fun refreshSyncIcon() {
        syncIconJob?.cancel()
        val notes = model.allNotes.value ?: return
        syncIconJob = lifecycleScope.launch {
            val (complete, photosPending) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                RoseDriveState.allSynced(this@MainActivity, notes) to
                    RoseDriveState.photosPending(this@MainActivity, notes)
            }
            // El cálculo pudo terminar tras cambiar de pantalla: ese botón ya es otro.
            if (navController.currentDestination?.id != R.id.Notes) return@launch
            binding.SyncStatus.setImageResource(
                if (complete) R.drawable.refresh_cw else R.drawable.refresh_cw_off)
            binding.SyncStatus.imageTintList = ColorStateList.valueOf(
                when {
                    !complete -> androidx.core.content.ContextCompat.getColor(this@MainActivity, R.color.NotasMuted)
                    photosPending -> androidx.core.graphics.ColorUtils.setAlphaComponent(goldInk, 0x99) // texto al día, fotos pendientes
                    else -> androidx.core.content.ContextCompat.getColor(this@MainActivity, R.color.NotasGoldInk)
                })
            binding.SyncStatus.contentDescription = getString(when {
                !complete -> R.string.sync_pending
                photosPending -> R.string.google_drive_photos_pending
                else -> R.string.sync_up_to_date
            })
        }
    }

    private fun activeScreen(): androidx.fragment.app.Fragment? =
        (supportFragmentManager.findFragmentById(R.id.NavHostFragment) as? NavHostFragment)
            ?.childFragmentManager?.primaryNavigationFragment

    private fun requestManualBackup() {
        if (BackupScheduler.force(application)) {
            Toast.makeText(this, R.string.sync_queued, Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, R.string.sync_not_configured, Toast.LENGTH_LONG).show()
            go(R.id.Drive)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_EXPORT_FILE && resultCode == Activity.RESULT_OK) {
            data?.data?.let { uri ->
                model.writeCurrentFileToUri(uri)
            }
        }
    }


    // --- Barras

    /**
     * Inicio dibuja detrás de las barras del sistema: el contenido llega al borde inferior y
     * solo la barra de búsqueda y el final de cada lista respetan la zona segura.
     */
    private fun setupInsets() {
        val bar = binding.BottomPill
        val margin = dp(14)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { root, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val keyboard = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            root.setPadding(bars.left, bars.top, bars.right, 0)
            bottomInset = max(bars.bottom, keyboard)
            bar.updateLayoutParams<ViewGroup.MarginLayoutParams> { bottomMargin = margin + bottomInset }
            binding.Scrim.updateLayoutParams { height = dp(112) + bottomInset }
            screen?.setBottomSpace(bottomSpace())
            insets
        }
        KeyboardFollower.install(binding.root, bar, binding.Scrim)
        val background = themeColor(android.R.attr.colorBackground)
        binding.Scrim.background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(
            background, ColorUtils.setAlphaComponent(background, 0xE6), ColorUtils.setAlphaComponent(background, 0)))
    }

    private fun bottomSpace() = bottomInset + dp(if (binding.BottomPill.isVisible) 84 else 24)

    /** La pantalla visible anuncia aquí su título; de ella dependen los botones de la barra. */
    fun showScreen(new: Screen) {
        if (!::binding.isInitialized) return
        screen = new
        binding.BarTitle.text = new.screenTitle(this)
        new.setBottomSpace(bottomSpace())
    }

    /** El título grande se pliega: el de la barra aparece cuando aquel ya ha salido. */
    fun onScreenScrolled(from: Screen, offset: Int) {
        if (screen !== from || !::binding.isInitialized) return
        val start = dp(26)
        val progress = ((offset - start) / dp(16f)).coerceIn(0f, 1f)
        binding.BarTitle.alpha = progress
        binding.BarTitle.translationY = dp(6f) * (1f - progress)
        binding.BarLine.alpha = progress
    }

    private fun setupBottomBar() {
        binding.TakeNote.setOnClickListener { createNote(TakeNote::class.java) }
        binding.MakeList.setOnClickListener { createNote(MakeList::class.java) }
        binding.ToggleView.setOnClickListener {
            val grid = model.preferences.view.value == ViewPref.grid
            model.savePreference(ViewPref, if (grid) ViewPref.list else ViewPref.grid)
            Springs.pop(binding.ToggleView)
        }
        model.preferences.view.observe(this) { mode ->
            val grid = mode == ViewPref.grid
            binding.ToggleView.setImageResource(if (grid) R.drawable.solar_list else R.drawable.solar_grid)
            binding.ToggleView.contentDescription =
                getString(if (grid) R.string.notas_view_as_list else R.string.notas_view_as_cards)
        }
        binding.OpenSettings.setOnClickListener { go(R.id.Settings) }
        binding.Back.setOnClickListener {
            if (navController.currentDestination?.id == R.id.Notes) go(R.id.Folders)
            else onBackPressedDispatcher.onBackPressed()
        }
        listOf(binding.TakeNote, binding.MakeList, binding.Back, binding.ToggleView,
            binding.OpenSettings, binding.SyncStatus, binding.ContextAction).forEach { Springs.pressable(it) }
    }

    private fun createNote(editor: Class<*>) = openEditor(Intent(this, editor).apply {
        putExtra(Constants.SelectedNotebookId, model.selectedNotebookId.value?.takeIf { it > 0 } ?: 0L)
    })

    /** Aviso con «Deshacer» sobre la barra inferior. */
    fun showUndo(message: Int, undo: () -> Unit) {
        val bar = Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG)
            .setAction(R.string.undo) { undo() }
        if (binding.BottomPill.isVisible) bar.anchorView = binding.BottomPill
        bar.show()
    }

    /** [name] es null para «Todas las notas». */
    fun selectNotebook(id: Long, name: String?, isProtected: Boolean) {
        model.selectedNotebookName = name
        model.setActiveNotebook(id)
        selectedProtectedNotebook = isProtected
        if (navController.currentDestination?.id != R.id.Notes) navController.popBackStack(R.id.Notes, false)
    }

    private fun setupActionMode() {
        binding.ActionMode.setNavigationOnClickListener { model.actionMode.close(true) }

        model.actionMode.enabled.observe(this) { enabled ->
            fade(binding.Toolbar, !enabled)
            fade(binding.ActionMode, enabled)
            updateBottomBar()
        }

        val menu = binding.ActionMode.menu
        val pinned = menu.add(R.string.pin, R.drawable.pin) {}
        val share = menu.add(R.string.share, R.drawable.share) { share() }
        val labels = menu.add(R.string.labels, R.drawable.label) { label() }

        val export = createExportMenu(menu)

        val changeColor = menu.add(R.string.change_color, R.drawable.change_color) { changeColor() }
        // Solo en el menu de 3 puntos de la seleccion multiple.
        val moveSelected = menu.add(R.string.notebook_move, R.drawable.notas_nav_folder) {
            moveSelectedToNotebook()
        }.apply { setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER) }
        val copy = menu.add(R.string.make_a_copy, R.drawable.copy) { model.copyBaseNote() }
        val delete = menu.add(R.string.delete, R.drawable.delete) { model.moveBaseNotes(Folder.DELETED) }
        val archive = menu.add(R.string.archive, R.drawable.archive) { model.moveBaseNotes(Folder.ARCHIVED) }
        val restore = menu.add(R.string.restore, R.drawable.restore) { model.moveBaseNotes(Folder.NOTES) }
        val unarchive = menu.add(R.string.unarchive, R.drawable.unarchive) { model.moveBaseNotes(Folder.NOTES) }
        val deleteForever = menu.add(R.string.delete_forever, R.drawable.delete) { deleteForever() }
        delete.icon?.mutate()?.setTint(this@MainActivity.dangerInk)
        deleteForever.icon?.mutate()?.setTint(this@MainActivity.dangerInk)

        model.actionMode.count.observe(this) { count ->
            if (count == 0) {
                menu.forEach { item -> item.setVisible(false) }
            } else {
                binding.ActionMode.title = count.toString()

                val baseNote = model.actionMode.getFirstNote()
                if (count == 1) {
                    if (baseNote.pinned) {
                        pinned.setTitle(R.string.unpin)
                        pinned.setIcon(R.drawable.unpin)
                    } else {
                        pinned.setTitle(R.string.pin)
                        pinned.setIcon(R.drawable.pin)
                    }
                    pinned.onClick { model.pinBaseNote(!baseNote.pinned) }
                }

                pinned.setVisible(count == 1)
                share.setVisible(count == 1)
                labels.setVisible(count == 1)
                export.setVisible(count == 1)
                changeColor.setVisible(true)
                moveSelected.setVisible(model.actionMode.selectedNotes.values.all {
                    it.folder == Folder.NOTES
                })
                copy.setVisible(true)

                val folder = baseNote.folder
                delete.setVisible(folder == Folder.NOTES || folder == Folder.ARCHIVED)
                archive.setVisible(folder == Folder.NOTES)
                restore.setVisible(folder == Folder.DELETED)
                unarchive.setVisible(folder == Folder.ARCHIVED)
                deleteForever.setVisible(folder == Folder.DELETED)
            }
        }
    }

    /** Tras verificar una carpeta protegida se actualizan solo los IDs seleccionados. */
    private fun moveSelectedToNotebook() {
        val ids = model.actionMode.selectedIds.toLongArray()
        if (ids.isEmpty()) return
        lifecycleScope.launch {
            try {
                val folders = model.getNotebookFolders()
                if (isFinishing || isDestroyed) return@launch
                val labels = listOf(getString(R.string.notebook_unfiled)) + folders.map { it.name }
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle(R.string.notebook_move)
                    .setItems(labels.toTypedArray()) { _, index ->
                        val destination = folders.getOrNull(index - 1)
                        val move: () -> Unit = {
                            lifecycleScope.launch {
                                try {
                                    val changed = model.moveSelectedToNotebook(
                                        ids, destination?.id ?: 0L)
                                    if (changed > 0) Toast.makeText(this@MainActivity,
                                        R.string.notas_notes_moved, Toast.LENGTH_SHORT).show()
                                } catch (error: Exception) {
                                    android.util.Log.e("NotasFolders", "Bulk move failed", error)
                                    Toast.makeText(this@MainActivity,
                                        R.string.something_went_wrong, Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                        if (destination?.passwordHash?.isNotBlank() == true) {
                            com.omgodse.notally.security.FolderAccess.request(this@MainActivity, destination, onVerified = move)
                        } else move()
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            } catch (error: Exception) {
                android.util.Log.e("NotasFolders", "Unable to list destination folders", error)
                Toast.makeText(this@MainActivity,
                    R.string.something_went_wrong, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun createExportMenu(menu: Menu): MenuItem {
        val export = menu.addSubMenu(R.string.export)
        export.setIcon(R.drawable.export)
        export.item.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)

        export.add("PDF").onClick { exportToPDF() }
        export.add("TXT").onClick { exportToTXT() }
        export.add("JSON").onClick { exportToJSON() }
        export.add("HTML").onClick { exportToHTML() }

        return export.item
    }

    fun MenuItem.onClick(function: () -> Unit) {
        setOnMenuItemClickListener {
            function()
            return@setOnMenuItemClickListener false
        }
    }


    private fun share() {
        val baseNote = model.actionMode.getFirstNote()
        val body = when (baseNote.type) {
            Type.NOTE -> baseNote.body.applySpans(baseNote.spans)
            Type.LIST -> Operations.getSharedBody(this, baseNote.items)
        }
        Operations.shareNote(this, baseNote.title, body)
    }

    private fun changeColor() {
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.change_color)
            .create()

        val colorAdapter = ColorAdapter(object : ItemListener {
            override fun onClick(position: Int) {
                dialog.dismiss()
                val color = Color.entries[position]
                model.colorBaseNote(color)
            }

            override fun onLongClick(position: Int) {}
        })

        val dialogBinding = DialogColorBinding.inflate(layoutInflater)
        dialogBinding.RecyclerView.adapter = colorAdapter
        dialogBinding.IntelligentOption.setOnClickListener {
            dialog.dismiss()
            model.colorBaseNote(Color.INTELLIGENT)
        }

        dialog.setView(dialogBinding.root)
        dialog.show()
    }

    private fun deleteForever() {
        MaterialAlertDialogBuilder(this)
            .setMessage(R.string.delete_selected_notes)
            .setPositiveButton(R.string.delete) { _, _ -> model.deleteBaseNotes() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }


    private fun label() {
        val baseNote = model.actionMode.getFirstNote()
        lifecycleScope.launch {
            val labels = model.getAllLabels()
            if (labels.isNotEmpty()) {
                displaySelectLabelsDialog(labels, baseNote)
            } else {
                model.actionMode.close(true)
                go(R.id.Labels)
            }
        }
    }

    private fun displaySelectLabelsDialog(labels: Array<String>, baseNote: BaseNote) {
        val checkedPositions = BooleanArray(labels.size) { index -> baseNote.labels.contains(labels[index]) }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.labels)
            .setNegativeButton(R.string.cancel, null)
            .setMultiChoiceItems(labels, checkedPositions) { _, which, isChecked -> checkedPositions[which] = isChecked }
            .setPositiveButton(R.string.save) { _, _ ->
                val new = ArrayList<String>()
                checkedPositions.forEachIndexed { index, checked ->
                    if (checked) {
                        val label = labels[index]
                        new.add(label)
                    }
                }
                model.updateBaseNoteLabels(new, baseNote.id)
            }
            .show()
    }


    private fun exportToPDF() {
        val baseNote = model.actionMode.getFirstNote()
        model.getPDFFile(baseNote, object : PostPDFGenerator.OnResult {

            override fun onSuccess(file: File) {
                showFileOptionsDialog(file, "application/pdf")
            }

            override fun onFailure(message: CharSequence?) {
                Toast.makeText(this@MainActivity, R.string.something_went_wrong, Toast.LENGTH_SHORT).show()
            }
        })
    }

    private fun exportToTXT() {
        val baseNote = model.actionMode.getFirstNote()
        lifecycleScope.launch {
            val file = model.getTXTFile(baseNote)
            showFileOptionsDialog(file, "text/plain")
        }
    }

    private fun exportToJSON() {
        val baseNote = model.actionMode.getFirstNote()
        lifecycleScope.launch {
            val file = model.getJSONFile(baseNote)
            showFileOptionsDialog(file, "application/json")
        }
    }

    private fun exportToHTML() {
        val baseNote = model.actionMode.getFirstNote()
        lifecycleScope.launch {
            val file = model.getHTMLFile(baseNote)
            showFileOptionsDialog(file, "text/html")
        }
    }


    private fun showFileOptionsDialog(file: File, mimeType: String) {
        val uri = FileProvider.getUriForFile(this, "${packageName}.provider", file)

        MenuDialog(this)
            .add(R.string.share) { shareFile(uri, mimeType) }
            .add(R.string.view_file) { viewFile(uri, mimeType) }
            .add(R.string.save_to_device) { saveFileToDevice(file, mimeType) }
            .show()
    }

    private fun viewFile(uri: Uri, mimeType: String) {
        val intent = Intent(Intent.ACTION_VIEW)
        intent.setDataAndType(uri, mimeType)
        intent.flags = Intent.FLAG_GRANT_READ_URI_PERMISSION

        val chooser = Intent.createChooser(intent, getString(R.string.view_note))
        startActivity(chooser)
    }

    private fun shareFile(uri: Uri, mimeType: String) {
        val intent = Intent(Intent.ACTION_SEND)
        intent.type = mimeType
        intent.putExtra(Intent.EXTRA_STREAM, uri)

        val chooser = Intent.createChooser(intent, null)
        startActivity(chooser)
    }

    private fun saveFileToDevice(file: File, mimeType: String) {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
        intent.type = mimeType
        intent.addCategory(Intent.CATEGORY_OPENABLE)
        intent.putExtra(Intent.EXTRA_TITLE, file.nameWithoutExtension)

        model.currentFile = file
        startActivityForResult(intent, REQUEST_EXPORT_FILE)
    }


    // --- Navegación

    private fun setupNavigation() {
        navController = (supportFragmentManager.findFragmentById(R.id.NavHostFragment) as NavHostFragment).navController
        navController.addOnDestinationChangedListener { _, destination, _ -> onDestination(destination.id) }
    }

    /** Las pantallas entran desde la derecha; Carpetas, que contiene a Inicio, desde la izquierda. */
    fun go(id: Int, arguments: Bundle? = null) {
        if (navController.currentDestination?.id == id) return
        navController.navigate(id, arguments, navOptions {
            launchSingleTop = true
            if (Springs.enabled(this@MainActivity)) anim {
                val fromLeft = id == R.id.Folders
                enter = if (fromLeft) R.anim.screen_in_left else R.anim.screen_in_right
                exit = if (fromLeft) R.anim.screen_out_right else R.anim.screen_out_left
                popEnter = if (fromLeft) R.anim.screen_back_right else R.anim.screen_back_left
                popExit = if (fromLeft) R.anim.screen_gone_left else R.anim.screen_gone_right
            }
        })
    }

    private fun onDestination(id: Int) {
        val home = id == R.id.Notes
        val search = id == R.id.Search
        binding.Back.setImageResource(if (home) R.drawable.notas_nav_folder else R.drawable.previous)
        binding.Back.contentDescription =
            getString(if (home) R.string.notebook_folders else R.string.notas_go_back)
        binding.SyncStatus.isVisible = home
        binding.ToggleView.isVisible = id in setOf(
            R.id.Notes, R.id.Search, R.id.Archived, R.id.Deleted, R.id.DisplayLabel)
        binding.OpenSettings.isVisible = home || id == R.id.Folders
        setupContextAction(id)
        if (home) refreshSyncIcon()

        updateBottomBar()
        // Antes de Android 9 el sistema enfoca solo el primer campo que encuentra: fuera de
        // Buscar no puede recibir el foco, o Inicio saltaría a la búsqueda por su cuenta.
        binding.EnterSearchKeyword.isFocusableInTouchMode = search
        val keyboard = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        if (search) {
            binding.EnterSearchKeyword.requestFocus()
            keyboard.showSoftInput(binding.EnterSearchKeyword, InputMethodManager.SHOW_IMPLICIT)
        } else {
            binding.EnterSearchKeyword.text = null
            binding.EnterSearchKeyword.clearFocus()
            keyboard.hideSoftInputFromWindow(binding.EnterSearchKeyword.windowToken, 0)
        }
    }

    /** Acción propia de la pantalla: añadir etiqueta o vaciar Eliminados. */
    private fun setupContextAction(id: Int) {
        val button = binding.ContextAction
        button.isVisible = id == R.id.Labels || id == R.id.Deleted
        if (id == R.id.Labels) {
            button.setImageResource(R.drawable.add)
            button.imageTintList = ColorStateList.valueOf(ink)
            button.contentDescription = getString(R.string.add_label)
            button.setOnClickListener { (activeScreen() as? Labels)?.displayAddLabelDialog() }
        } else if (id == R.id.Deleted) {
            button.setImageResource(R.drawable.delete_all)
            button.imageTintList = ColorStateList.valueOf(dangerInk)
            button.contentDescription = getString(R.string.delete_all)
            button.setOnClickListener { (activeScreen() as? Deleted)?.deleteAllNotes() }
        }
    }

    private fun updateBottomBar() {
        val id = navController.currentDestination?.id
        val visible = (id == R.id.Notes || id == R.id.Search) && !model.actionMode.isEnabled()
        if (binding.BottomPill.isVisible && Springs.enabled(this)) TransitionManager.beginDelayedTransition(
            binding.BottomPill, AutoTransition().setOrdering(TransitionSet.ORDERING_TOGETHER).setDuration(220L))
        // Al buscar, el campo ocupa todo el ancho.
        binding.MakeList.isVisible = id != R.id.Search
        binding.TakeNote.isVisible = id != R.id.Search
        fade(binding.BottomPill, visible)
        fade(binding.Scrim, visible)
        screen?.setBottomSpace(bottomSpace())
    }

    private fun fade(view: View, visible: Boolean) {
        view.animate().cancel()
        view.alpha = 1f
        if (view.isVisible == visible) return
        view.isVisible = visible
        if (!visible || !Springs.enabled(this)) return
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(180L).start()
    }


    private fun setupSearch() {
        binding.EnterSearchKeyword.setText(model.searchQuery.value.first)
        binding.EnterSearchKeyword.doAfterTextChanged { text ->
            binding.ClearSearch.isVisible = !text.isNullOrEmpty()
            model.updateSearchKeyword(requireNotNull(text).trim().toString())
        }
        binding.ClearSearch.isVisible = !binding.EnterSearchKeyword.text.isNullOrEmpty()
        binding.ClearSearch.setOnClickListener { binding.EnterSearchKeyword.text = null }
        binding.BottomSearch.setOnClickListener { go(R.id.Search) }
        binding.EnterSearchKeyword.setOnClickListener {
            if (navController.currentDestination?.id == R.id.Notes) go(R.id.Search)
        }
        binding.EnterSearchKeyword.setOnFocusChangeListener { _, focused ->
            if (focused && navController.currentDestination?.id == R.id.Notes) go(R.id.Search)
        }
        binding.EnterSearchKeyword.setOnEditorActionListener { field, _, _ ->
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
                .hideSoftInputFromWindow(field.windowToken, 0)
            true
        }
    }

    companion object {
        const val EXTRA_LINKED_FOLDER = "rose.link.open_folder"
        private const val REQUEST_EXPORT_FILE = 10
    }
}