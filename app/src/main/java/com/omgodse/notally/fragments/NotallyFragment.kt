package com.omgodse.notally.fragments

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.LiveData
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import com.omgodse.notally.activities.MakeList
import com.omgodse.notally.activities.TakeNote
import com.omgodse.notally.recyclerview.DateSections
import com.omgodse.notally.databinding.FragmentNotesBinding
import com.omgodse.notally.miscellaneous.Constants
import com.omgodse.notally.R
import com.omgodse.notally.security.PinSecurity
import com.omgodse.notally.recyclerview.ItemListener
import com.omgodse.notally.recyclerview.adapter.BaseNoteAdapter
import com.omgodse.notally.room.BaseNote
import com.omgodse.notally.room.Item
import com.omgodse.notally.room.Type
import com.omgodse.notally.viewmodels.BaseNoteModel
import java.text.DateFormat
import com.omgodse.notally.preferences.View as ViewPref

abstract class NotallyFragment : Fragment(), ItemListener {

    private var adapter: BaseNoteAdapter? = null
    private var returningFromEditor = false
    internal var binding: FragmentNotesBinding? = null

    internal val model: BaseNoteModel by activityViewModels()

    /** Gestos de deslizar (fijar / eliminar). Solo la pantalla principal de Notas los activa. */
    protected open val swipeActions = false

    override fun onDestroyView() {
        super.onDestroyView()
        binding = null
        adapter = null
    }

    override fun onResume() {
        super.onResume()
        if (!returningFromEditor) return
        returningFromEditor = false

        // Returning from the editor is a new layout boundary. The data may be
        // unchanged, so the folder observer cannot repair a stale span anchor.
        val recycler = binding?.RecyclerView
        val notesAdapter = adapter
        if (recycler != null && notesAdapter != null &&
            model.preferences.view.value == ViewPref.grid) {
            recycler.post {
                if (isAdded && binding?.RecyclerView === recycler &&
                    recycler.adapter === notesAdapter) {
                    FolderGridSwitch.reset(recycler, notesAdapter) {
                        newLayoutManager()
                    }
                }
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding?.ImageView?.setImageResource(getBackground())

        // Instalar primero la cuadrícula LTR, ANTES de su primera lista.
        // Evita la pasada inicial con un span a la derecha.
        setupRecyclerView()
        setupAdapter()
        setupObserver()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        setHasOptionsMenu(true)
        binding = FragmentNotesBinding.inflate(inflater)
        return binding?.root
    }


    // See [RecyclerView.ViewHolder.getAdapterPosition]
    override fun onClick(position: Int) {
        if (position != -1) {
            adapter?.currentList?.get(position)?.let { item ->
                if (item is BaseNote) {
                    if (model.actionMode.isEnabled()) {
                        handleNoteSelection(item.id, position, item)
                    } else {
                        when (item.type) {
                            Type.NOTE -> goToActivity(TakeNote::class.java, item)
                            Type.LIST -> goToActivity(MakeList::class.java, item)
                        }
                    }
                }
            }
        }
    }

    override fun onLongClick(position: Int) {
        if (position != -1) {
            adapter?.currentList?.get(position)?.let { item ->
                if (item is BaseNote) {
                    handleNoteSelection(item.id, position, item)
                }
            }
        }
    }

    private fun handleNoteSelection(id: Long, position: Int, baseNote: BaseNote) {
        if (model.actionMode.selectedNotes.contains(id)) {
            model.actionMode.remove(id)
        } else model.actionMode.add(id, baseNote)
        adapter?.notifyItemChanged(position, 0)
    }


    private fun setupAdapter() {
        val textSize = model.preferences.textSize.value
        val maxItems = model.preferences.maxItems
        val maxLines = model.preferences.maxLines
        val maxTitle = model.preferences.maxTitle
        val dateFormat = model.preferences.dateFormat.value
        val fullFormat = DateFormat.getDateInstance(DateFormat.FULL)
        val shortFormat = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)

        adapter = BaseNoteAdapter(model.actionMode.selectedIds, dateFormat, textSize, maxItems, maxLines, maxTitle, fullFormat, shortFormat, model.mediaRoot, this, model.preferences.view.value)
        binding?.RecyclerView?.adapter = adapter
        binding?.RecyclerView?.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                (activity as? com.omgodse.notally.activities.MainActivity)
                    ?.onListScrolled(recyclerView.computeVerticalScrollOffset())
            }
        })
        if (swipeActions) attachSwipeActions()
        binding?.RecyclerView?.setHasFixedSize(true)
        // Sin animaciones predictivas de reordenamiento: evita que la primera
        // tarjeta salte desde la columna derecha a la izquierda.
        binding?.RecyclerView?.itemAnimator = null
    }

    private fun attachSwipeActions() {
        val recycler = binding?.RecyclerView ?: return
        val callback = com.omgodse.notally.recyclerview.NoteSwipeCallback(
            noteAt = { adapter?.currentList?.getOrNull(it) as? BaseNote },
            isLocked = { PinSecurity.noteLocked(requireContext(), it.id) },
            // Solo en la vista Lista y fuera del modo selección.
            enabled = { model.preferences.view.value == ViewPref.list && model.actionMode.selectedIds.isEmpty() },
            onPin = { note ->
                model.pinNote(note.id, !note.pinned)
                // El gesto deja la fila desplazada: se restablece al llegar la lista nueva.
                adapter?.notifyDataSetChanged()
            },
            onDelete = { note ->
                model.moveNote(note.id, com.omgodse.notally.room.Folder.DELETED)
                recycler.let {
                    com.google.android.material.snackbar.Snackbar
                        .make(it, R.string.moved_to_deleted, com.google.android.material.snackbar.Snackbar.LENGTH_LONG)
                        .setAction(R.string.undo) { model.moveNote(note.id, com.omgodse.notally.room.Folder.NOTES) }
                        .show()
                }
            }
        )
        androidx.recyclerview.widget.ItemTouchHelper(callback).attachToRecyclerView(recycler)
    }

    private fun setupObserver() {
        // Los PIN se guardan en SharedPreferences, no en Room. DiffUtil no
        // detecta un cambio de candado cuando BaseNote sigue siendo igual.
        // Al regresar desde el editor, LiveData entrega el último cambio
        // pendiente y fuerza un bind completo solo de la tarjeta afectada.
        PinSecurity.noteChanges.observe(viewLifecycleOwner) { changedId ->
            val notesAdapter = adapter ?: return@observe
            if (changedId == -1L) {
                notesAdapter.notifyDataSetChanged()
            } else {
                val position = notesAdapter.currentList.indexOfFirst {
                    it is BaseNote && it.id == changedId
                }
                if (position >= 0) notesAdapter.notifyItemChanged(position)
            }
        }

        var previousNotebookId: Long? = null
        var folderGeneration = 0L
        var scrollToStartGeneration: Long? = null
        model.selectedNotebookId.observe(viewLifecycleOwner) { id ->
            if (id != previousNotebookId) {
                previousNotebookId = id
                folderGeneration++
                scrollToStartGeneration = folderGeneration
                // Detach stale spans, but never enqueue an asynchronous
                // intermediate empty list that may race this folder's notes.
                val recycler = binding?.RecyclerView
                val notesAdapter = adapter
                if (recycler != null && notesAdapter != null) {
                    FolderGridSwitch.reset(recycler, notesAdapter) {
                        newLayoutManager()
                    }
                }
            }
        }
        getObservable().observe(viewLifecycleOwner) { list ->
            val generation = folderGeneration
            val currentAdapter = adapter
            // En la vista Lista las notas se agrupan por fecha, como en Apple Notes.
            val shown = if (model.preferences.view.value == ViewPref.list)
                DateSections.group(requireContext(), list) else list
            currentAdapter?.submitList(shown) {
                val recycler = binding?.RecyclerView
                // Ignore callbacks from older generations of the async differ.
                if (generation == folderGeneration &&
                    scrollToStartGeneration == generation && recycler != null &&
                    recycler.adapter === currentAdapter) {
                    scrollToStartGeneration = null
                    recycler.scrollToPosition(0)
                }
            }
            binding?.ImageView?.isVisible = list.isEmpty()
        }

        model.actionMode.closeListener.observe(viewLifecycleOwner) { event ->
            event.handle { ids ->
                adapter?.currentList?.forEachIndexed { index, item ->
                    if (item is BaseNote && ids.contains(item.id)) {
                        adapter?.notifyItemChanged(index, 0)
                    }
                }
            }
        }
    }

    private fun setupRecyclerView() {
        binding?.RecyclerView?.apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            isSaveEnabled = false // No restore a scroll anchor from another folder.
            layoutManager = newLayoutManager()
        }
    }

    private fun newLayoutManager(): RecyclerView.LayoutManager =
        if (model.preferences.view.value == ViewPref.grid) {
            // Maintain independent card heights, but start with fresh span
            // assignments for every folder. Never invalidate live assignments
            // after an async DiffUtil commit.
            StaggeredGridLayoutManager(2, RecyclerView.VERTICAL).apply {
                reverseLayout = false
                gapStrategy = StaggeredGridLayoutManager.GAP_HANDLING_MOVE_ITEMS_BETWEEN_SPANS
            }
        } else LinearLayoutManager(requireContext())


    private fun goToActivity(activity: Class<*>, baseNote: BaseNote) {
        val intent = Intent(requireContext(), activity)
        intent.putExtra(Constants.SelectedBaseNote, baseNote.id)
        returningFromEditor = true
        startActivity(intent)
    }


    abstract fun getBackground(): Int

    abstract fun getObservable(): LiveData<List<Item>>
}