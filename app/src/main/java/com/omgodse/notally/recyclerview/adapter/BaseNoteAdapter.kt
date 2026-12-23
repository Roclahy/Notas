package com.omgodse.notally.recyclerview.adapter

import com.omgodse.notally.recyclerview.viewholder.NoteRowVH
import com.omgodse.notally.databinding.RecyclerNoteRowBinding
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import com.omgodse.notally.databinding.RecyclerBaseNoteBinding
import com.omgodse.notally.databinding.RecyclerHeaderBinding
import com.omgodse.notally.recyclerview.ItemListener
import com.omgodse.notally.recyclerview.viewholder.BaseNoteVH
import com.omgodse.notally.recyclerview.viewholder.HeaderVH
import com.omgodse.notally.room.BaseNote
import com.omgodse.notally.room.Header
import com.omgodse.notally.room.Item
import com.omgodse.notally.preferences.View as ViewPref
import org.ocpsoft.prettytime.PrettyTime
import java.io.File
import java.text.DateFormat

class BaseNoteAdapter(
    private val selectedIds: Set<Long>,
    private val dateFormat: String,
    private val textSize: String,
    private val maxItems: Int,
    private val maxLines: Int,
    private val maxTitle: Int,
    private val shortFormat: DateFormat,
    private val mediaRoot: File?,
    private val listener: ItemListener,
    private val viewMode: String = ViewPref.list,
    private val folderNames: Map<Long, String> = emptyMap()
) : ListAdapter<Item, RecyclerView.ViewHolder>(DiffCallback) {

    override fun getItemViewType(position: Int): Int {
        return when (getItem(position)) {
            is Header -> 0
            is BaseNote -> if (viewMode == ViewPref.grid) 1 else 2
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is Header -> (holder as HeaderVH).bind(item)
            is BaseNote -> {
                val checked = selectedIds.contains(item.id)
                bindEdges(holder, position)
                if (holder is BaseNoteVH) holder.applyFullSpan(isAlone(position))
                try {
                    if (holder is NoteRowVH) holder.bind(item, mediaRoot, checked)
                    else (holder as BaseNoteVH).bind(item, mediaRoot, checked)
                } catch (error: Exception) {
                    // Un enlace/formato inválido de una nota no debe impedir
                    // abrir Inicio ni el resto de las notas.
                    android.util.Log.e("NotasLinkRecovery", "Could not render note preview ID ${item.id}", error)
                    if (holder is NoteRowVH) holder.bindUnreadable(item)
                    else (holder as BaseNoteVH).bindUnreadable(item)
                }
            }
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isEmpty()) {
            onBindViewHolder(holder, position)
        } else {
            if (payloads.any { it == EDGES }) bindEdges(holder, position)
            if (payloads.any { it != EDGES }) handleCheck(holder, position)
        }
    }

    private fun isNote(position: Int) = position in 0 until itemCount && getItem(position) is BaseNote

    private fun bindEdges(holder: RecyclerView.ViewHolder, position: Int) {
        (holder as? NoteRowVH)?.setEdges(!isNote(position - 1), !isNote(position + 1))
    }

    /** Una sola tarjeta en su sección ocupa todo el ancho en lugar de dejar media fila vacía. */
    private fun isAlone(position: Int) = viewMode == ViewPref.grid &&
        !isNote(position - 1) && !isNote(position + 1)

    /**
     * El redondeo de una fila depende de sus vecinas: al mover o quitar una nota también
     * cambian filas cuyo contenido sigue igual y que DiffUtil no volvería a pintar.
     */
    override fun onCurrentListChanged(previousList: MutableList<Item>, currentList: MutableList<Item>) {
        super.onCurrentListChanged(previousList, currentList)
        if (previousList.isEmpty()) return
        fun edges(list: List<Item>): Map<Long, Int> {
            val result = HashMap<Long, Int>(list.size)
            list.forEachIndexed { index, item ->
                if (item is BaseNote) result[item.id] =
                    (if (list.getOrNull(index - 1) is BaseNote) 1 else 0) +
                        (if (list.getOrNull(index + 1) is BaseNote) 2 else 0)
            }
            return result
        }
        val before = edges(previousList)
        val after = edges(currentList)
        currentList.forEachIndexed { index, item ->
            if (item is BaseNote) {
                val old = before[item.id]
                val new = after[item.id]
                if (old != null && old != new) {
                    if (viewMode == ViewPref.list) notifyItemChanged(index, EDGES)
                    else if ((old == 0) != (new == 0)) notifyItemChanged(index)
                }
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            0 -> {
                val binding = RecyclerHeaderBinding.inflate(inflater, parent, false)
                if (viewMode == ViewPref.grid) {
                    // Las cabeceras de Fijadas/Otras abarcan ambas columnas.
                    binding.root.layoutParams = StaggeredGridLayoutManager.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { isFullSpan = true }
                }
                HeaderVH(binding)
            }
            2 -> NoteRowVH(RecyclerNoteRowBinding.inflate(inflater, parent, false),
                dateFormat, textSize, maxTitle, shortFormat, folderNames, listener)
            else -> {
                val binding = RecyclerBaseNoteBinding.inflate(inflater, parent, false)
                BaseNoteVH(binding, dateFormat, textSize, maxItems, maxLines, maxTitle, listener, shortFormat, folderNames)
            }
        }
    }


    override fun onViewAttachedToWindow(holder: RecyclerView.ViewHolder) {
        super.onViewAttachedToWindow(holder)
        if (holder is HeaderVH) {
            (holder.itemView.layoutParams as? StaggeredGridLayoutManager.LayoutParams)
                ?.isFullSpan = true
        }
    }

    private fun handleCheck(holder: RecyclerView.ViewHolder, position: Int) {
        val baseNote = getItem(position) as BaseNote
        val checked = selectedIds.contains(baseNote.id)
        if (holder is NoteRowVH) holder.updateCheck(checked) else (holder as BaseNoteVH).updateCheck(checked)
    }


    private companion object {
        /** Solo cambian las esquinas y el separador de la fila. */
        const val EDGES = "edges"
    }

    private object DiffCallback : DiffUtil.ItemCallback<Item>() {

        override fun areItemsTheSame(oldItem: Item, newItem: Item): Boolean {
            return when (oldItem) {
                is BaseNote -> if (newItem is BaseNote) {
                    oldItem.id == newItem.id
                } else false
                is Header -> if (newItem is Header) {
                    oldItem.label == newItem.label
                } else false
            }
        }

        override fun areContentsTheSame(oldItem: Item, newItem: Item): Boolean {
            return when (oldItem) {
                is BaseNote -> if (newItem is BaseNote) {
                    oldItem == newItem
                } else false
                is Header -> if (newItem is Header) {
                    oldItem.label == newItem.label
                } else false
            }
        }
    }
}