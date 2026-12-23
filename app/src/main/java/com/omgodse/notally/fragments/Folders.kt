package com.omgodse.notally.fragments

import android.content.Context
import android.os.Bundle
import android.view.View
import com.omgodse.notally.R
import com.omgodse.notally.activities.MainActivity
import com.omgodse.notally.room.BaseNote
import com.omgodse.notally.room.Folder
import com.omgodse.notally.room.NotebookFolder
import com.omgodse.notally.view.RowGroup.Companion.section
import com.omgodse.notally.viewmodels.BaseNoteModel
import androidx.fragment.app.activityViewModels

/** Carpetas: la pantalla que contiene a Inicio, con todas las secciones de la app. */
class Folders : RowsScreen() {

    private val model: BaseNoteModel by activityViewModels()

    override fun screenTitle(context: Context): CharSequence = context.getString(R.string.notebook_folders)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        start()
        render()
        model.notebookFolders.observe(viewLifecycleOwner) { render() }
        model.allNotes.observe(viewLifecycleOwner) { render() }
        model.labels.observe(viewLifecycleOwner) { render() }
    }

    private fun render() {
        val main = activity as? MainActivity ?: return
        val folders: List<NotebookFolder> = model.notebookFolders.value.orEmpty()
        val notes: List<BaseNote> = model.allNotes.value.orEmpty()
        val current = notes.filter { it.folder == Folder.NOTES }
        val protectedIds = folders.filter { it.passwordHash.isNotEmpty() }.map { it.id }.toSet()
        // El título se conserva: solo se rehacen los bloques.
        while (column.childCount > 1) column.removeViewAt(1)

        val all = column.section()
        all.row(R.string.notebook_all, R.drawable.home, chevron = true,
            value = current.count { it.notebookId !in protectedIds }.toString()) {
            main.selectNotebook(-1L, null, false)
        }
        all.row(R.string.notebook_unfiled, R.drawable.notas_nav_folder, chevron = true,
            value = current.count { it.notebookId == 0L }.toString()) {
            main.selectNotebook(0L, getString(R.string.notebook_unfiled), false)
        }

        val mine = column.section(R.string.notas_on_this_phone)
        folders.forEach { folder ->
            val locked = folder.passwordHash.isNotEmpty()
            mine.row(folder.name, if (locked) R.drawable.notas_lock else R.drawable.notas_nav_folder,
                value = current.count { it.notebookId == folder.id }.toString()) { main.folders.open(folder) }
                .action(R.drawable.notas_more, getString(R.string.notebook_options) + ": " + folder.name) {
                    main.folders.options(folder)
                }
        }
        mine.row(R.string.notebook_new, R.drawable.solar_folder_add) { main.folders.create() }

        val others = column.section(R.string.notas_others)
        others.row(R.string.archived, R.drawable.archive, chevron = true,
            value = notes.count { it.folder == Folder.ARCHIVED }.toString()) { main.go(R.id.Archived) }
        others.row(R.string.labels, R.drawable.label, chevron = true,
            value = model.labels.value.orEmpty().size.toString()) { main.go(R.id.Labels) }
        others.row(R.string.deleted, R.drawable.delete, chevron = true,
            value = notes.count { it.folder == Folder.DELETED }.toString()) { main.go(R.id.Deleted) }
    }
}
