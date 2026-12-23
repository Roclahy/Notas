package com.omgodse.notally.fragments

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.LiveData
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import com.omgodse.notally.R
import com.omgodse.notally.activities.MainActivity
import com.omgodse.notally.activities.MakeList
import com.omgodse.notally.activities.TakeNote
import com.omgodse.notally.databinding.FragmentNotesBinding
import com.omgodse.notally.miscellaneous.Constants
import com.omgodse.notally.miscellaneous.dp
import com.omgodse.notally.recyclerview.DateSections
import com.omgodse.notally.recyclerview.ItemListener
import com.omgodse.notally.recyclerview.NoteSwipe
import com.omgodse.notally.recyclerview.SpringItemAnimator
import com.omgodse.notally.recyclerview.adapter.BaseNoteAdapter
import com.omgodse.notally.room.BaseNote
import com.omgodse.notally.room.Folder
import com.omgodse.notally.room.Header
import com.omgodse.notally.room.Item
import com.omgodse.notally.room.Type
import com.omgodse.notally.security.PinSecurity
import com.omgodse.notally.viewmodels.BaseNoteModel
import java.text.DateFormat
import com.omgodse.notally.preferences.View as ViewPref

abstract class NotallyFragment : Fragment(), ItemListener, Screen {

    private var adapter: BaseNoteAdapter? = null
    private var returningFromEditor = false
    private var viewMode = ViewPref.list
    private var latest: List<Item> = emptyList()
    private val folderNames = HashMap<Long, String>()
    internal var binding: FragmentNotesBinding? = null

    internal val model: BaseNoteModel by activityViewModels()

    /** Gestos de deslizar (fijar / eliminar). Solo la pantalla principal de Notas los activa. */
    protected open val swipeActions = false

    protected open val emptyMessage: Int = R.string.notas_empty_home

    override fun onDestroyView() {
        super.onDestroyView()
        binding = null
        adapter = null
    }

    override fun onResume() {
        super.onResume()
        reportScroll()
        if (!returningFromEditor) return
        returningFromEditor = false

        // Al volver, la cuadrícula puede conservar un ancla de columna obsoleta. Si el editor
        // no tapó del todo la pantalla, la lista siguió viva y no hace falta rehacerla.
        val recycler = binding?.RecyclerView
        val notesAdapter = adapter
        if (recycler != null && notesAdapter != null && viewMode == ViewPref.grid) recycler.post {
            if (isAdded && binding?.RecyclerView === recycler && recycler.adapter === notesAdapter) {
                (recycler.layoutManager as? StaggeredGridLayoutManager)?.invalidateSpanAssignments()
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding?.ImageView?.setImageResource(getBackground())
        binding?.EmptyText?.setText(emptyMessage)
        updateHeader()
        viewMode = model.preferences.view.value

        // Instalar primero la cuadrícula LTR, ANTES de su primera lista.
        // Evita la pasada inicial con un span a la derecha.
        setupRecyclerView()
        setupAdapter()
        setupObserver()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        binding = FragmentNotesBinding.inflate(inflater, container, false)
        return binding?.root
    }


    /** Vista de la nota en pantalla, para que el editor nazca de ella y vuelva a ella. */
    fun noteView(id: Long): View? {
        val recycler = binding?.RecyclerView ?: return null
        val position = adapter?.currentList?.indexOfFirst { it is BaseNote && it.id == id } ?: -1
        if (position < 0) return null
        val view = recycler.findViewHolderForAdapterPosition(position)?.itemView ?: return null
        // Una fila casi fuera de la pantalla no sirve como origen.
        return view.takeIf { it.bottom > dp(24) && it.top < recycler.height - dp(24) }
    }

    override fun onClick(position: Int) {
        val note = noteAt(position) ?: return
        if (model.actionMode.isEnabled()) handleNoteSelection(note.id, position, note)
        else when (note.type) {
            Type.NOTE -> goToActivity(TakeNote::class.java, note)
            Type.LIST -> goToActivity(MakeList::class.java, note)
        }
    }

    override fun onLongClick(position: Int) {
        noteAt(position)?.let { handleNoteSelection(it.id, position, it) }
    }

    private fun noteAt(position: Int) = adapter?.currentList?.getOrNull(position) as? BaseNote

    private fun noteWith(id: Long) = adapter?.currentList?.firstOrNull { it is BaseNote && it.id == id } as? BaseNote

    private fun handleNoteSelection(id: Long, position: Int, baseNote: BaseNote) {
        if (model.actionMode.selectedNotes.contains(id)) {
            model.actionMode.remove(id)
        } else model.actionMode.add(id, baseNote)
        adapter?.notifyItemChanged(position, 0)
    }


    private fun setupAdapter() {
        val preferences = model.preferences
        adapter = BaseNoteAdapter(
            model.actionMode.selectedIds, preferences.dateFormat.value, preferences.textSize.value,
            preferences.maxItems, preferences.maxLines, preferences.maxTitle,
            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT),
            model.mediaRoot, this, viewMode, folderNames)
        binding?.RecyclerView?.adapter = adapter
    }

    private fun setupObserver() {
        model.notebookFolders.observe(viewLifecycleOwner) { folders ->
            val names = folders.associate { it.id to it.name }
            if (names != folderNames) {
                folderNames.clear()
                folderNames.putAll(names)
                adapter?.let { it.notifyItemRangeChanged(0, it.itemCount) }
            }
        }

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
                updateHeader()
                // Detach stale spans, but never enqueue an asynchronous
                // intermediate empty list that may race this folder's notes.
                resetLayout()
            }
        }
        getObservable().observe(viewLifecycleOwner) { list ->
            latest = list
            val generation = folderGeneration
            val currentAdapter = adapter
            currentAdapter?.submitList(arrange(list)) {
                val recycler = binding?.RecyclerView
                // Ignore callbacks from older generations of the async differ.
                if (recycler != null && recycler.adapter === currentAdapter && generation == folderGeneration) {
                    if (scrollToStartGeneration == generation) {
                        scrollToStartGeneration = null
                        recycler.scrollToPosition(0)
                    }
                    // Los cambios se animan solo cuando ya hay algo en pantalla: la primera
                    // carga y el cambio de carpeta aparecen de una vez.
                    recycler.post { if (recycler.itemAnimator == null) recycler.itemAnimator = SpringItemAnimator() }
                }
            }
            showCount(list.count { it is BaseNote })
        }
        model.preferences.view.observe(viewLifecycleOwner) { mode ->
            if (mode != viewMode) {
                viewMode = mode
                binding?.RecyclerView?.updatePadding(left = sidePadding(), right = sidePadding())
                setupAdapter()
                resetLayout()
                adapter?.submitList(arrange(latest))
            }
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

    private fun arrange(list: List<Item>): List<Item> {
        if (viewMode == ViewPref.list) return DateSections.group(requireContext(), list)
        // La cuadrícula necesita un encabezado inicial: separa la primera fila del título.
        return if (list.firstOrNull() is BaseNote) listOf(Header("")) + list else list
    }

    protected open fun showCount(count: Int) {
        binding?.Empty?.isVisible = count == 0
        binding?.Subtitle?.text = resources.getQuantityString(R.plurals.notas_note_count, count, count)
    }

    protected fun updateHeader() {
        binding?.LargeTitle?.text = screenTitle(requireContext())
        (activity as? MainActivity)?.showScreen(this)
    }

    private fun setupRecyclerView() {
        val recycler = binding?.RecyclerView ?: return
        recycler.layoutDirection = View.LAYOUT_DIRECTION_LTR
        recycler.isSaveEnabled = false // No restore a scroll anchor from another folder.
        recycler.layoutManager = newLayoutManager()
        recycler.setHasFixedSize(true)
        recycler.itemAnimator = null
        recycler.updatePadding(left = sidePadding(), right = sidePadding())
        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = reportScroll()
        })
        // El título grande vive encima de la lista: su alto es el margen superior de esta.
        binding?.Header?.addOnLayoutChangeListener { header, _, top, _, bottom, _, _, _, _ ->
            val height = bottom - top
            if (recycler.paddingTop != height) recycler.post {
                val atTop = !recycler.canScrollVertically(-1)
                recycler.updatePadding(top = height)
                if (atTop) recycler.scrollToPosition(0)
            }
        }
        if (swipeActions) recycler.addOnItemTouchListener(NoteSwipe(
            recycler,
            // Solo en la vista Lista y fuera del modo selección.
            enabled = { viewMode == ViewPref.list && model.actionMode.selectedIds.isEmpty() },
            onPin = { id ->
                noteWith(id)?.let { note ->
                    model.pinNote(note.id, !note.pinned)
                }
            },
            onDelete = { id ->
                noteWith(id)?.let { note ->
                    model.moveNote(note.id, Folder.DELETED)
                    (activity as? MainActivity)?.showUndo(R.string.moved_to_deleted) {
                        model.moveNote(note.id, Folder.NOTES)
                    }
                }
            }
        ))
    }

    /** Las tarjetas ya llevan 5 dp de margen propio, que forma la separación entre columnas. */
    private fun sidePadding() = requireContext().dp(if (viewMode == ViewPref.grid) 11 else 16)

    private fun resetLayout() {
        val recycler = binding?.RecyclerView ?: return
        val notesAdapter = adapter ?: return
        recycler.itemAnimator = null
        FolderGridSwitch.reset(recycler, notesAdapter) { newLayoutManager() }
        recycler.post { reportScroll() }
    }

    /** Desplazamiento real del primer elemento: la estimación de la lista salta con filas desiguales. */
    override fun reportScroll() {
        val views = binding ?: return
        val recycler = views.RecyclerView
        val manager = recycler.layoutManager
        val first = recycler.findViewHolderForAdapterPosition(0)?.itemView
        val offset = when {
            first != null && manager != null -> recycler.paddingTop - manager.getDecoratedTop(first)
            (adapter?.itemCount ?: 0) > 0 && recycler.childCount > 0 -> views.Header.height + dp(40)
            else -> 0
        }.coerceAtLeast(0)
        views.Header.translationY = -offset.toFloat()
        (activity as? MainActivity)?.onScreenScrolled(this, offset)
    }

    override fun setBottomSpace(space: Int) {
        binding?.RecyclerView?.updatePadding(bottom = space)
        binding?.Empty?.translationY = -space / 3f
    }

    private fun newLayoutManager(): RecyclerView.LayoutManager =
        if (viewMode == ViewPref.grid) {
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
        (requireActivity() as MainActivity).openEditor(intent)
    }

    private fun dp(value: Int) = requireContext().dp(value)


    abstract fun getBackground(): Int

    abstract fun getObservable(): LiveData<List<Item>>
}
