package com.omgodse.notally.recyclerview.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.omgodse.notally.R
import com.omgodse.notally.databinding.RecyclerListItemBinding
import com.omgodse.notally.recyclerview.ChecklistLayout
import com.omgodse.notally.recyclerview.DragCallback
import com.omgodse.notally.recyclerview.ListItemListener
import com.omgodse.notally.recyclerview.viewholder.MakeListVH
import com.omgodse.notally.room.ListItem

/**
 * Las posiciones del adaptador no coinciden con las de [list]: las tareas
 * marcadas se muestran bajo «Completadas». Todo el tráfico hacia el oyente usa
 * el índice real de la tarea en [list], nunca la posición visual.
 */
class MakeListAdapter(
    private val textSize: String,
    elevation: Float,
    val list: ArrayList<ListItem>,
    private val listener: ListItemListener
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val callback = DragCallback(elevation, this)
    private val touchHelper = ItemTouchHelper(callback)

    var expanded = true
        private set
    private var order = ChecklistLayout.build(list, expanded)

    /** Oyente que traduce posición visual -> índice real; ignora el encabezado. */
    private val mapped = object : ListItemListener {
        private inline fun withIndex(position: Int, block: (Int) -> Unit) {
            val index = modelIndex(position)
            if (index >= 0 && index < list.size) block(index)
        }

        override fun delete(position: Int) = withIndex(position) { listener.delete(it) }
        override fun moveToNext(position: Int) = withIndex(position) { listener.moveToNext(it) }
        override fun textChanged(position: Int, text: String) =
            withIndex(position) { listener.textChanged(it, text) }
        override fun checkedChanged(position: Int, checked: Boolean) = withIndex(position) {
            val changed = list[it].checked != checked
            listener.checkedChanged(it, checked)
            // El enlace al pintar la fila repite el valor guardado: solo reagrupar si cambió.
            if (changed) recycler?.post { regroup() }
        }
    }

    private var recycler: RecyclerView? = null

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        recycler = recyclerView
        touchHelper.attachToRecyclerView(recyclerView)
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        recycler = null
    }

    /** Índice real de la tarea mostrada en [position], o -1 si es el encabezado. */
    fun modelIndex(position: Int): Int = order.getOrNull(position)?.takeIf { it >= 0 } ?: -1

    /** Posición visual de la tarea con ese índice real, o -1. */
    fun positionOf(index: Int): Int = order.indexOf(index)

    fun regroup() {
        order = ChecklistLayout.build(list, expanded)
        notifyDataSetChanged()
    }

    /** Intercambio durante el arrastre; no se mezclan pendientes con completadas. */
    fun move(from: Int, to: Int): Boolean {
        val a = modelIndex(from)
        val b = modelIndex(to)
        if (a < 0 || b < 0 || list[a].checked != list[b].checked) return false
        java.util.Collections.swap(list, a, b)
        notifyItemMoved(from, to)
        return true
    }

    override fun getItemCount() = order.size

    override fun getItemViewType(position: Int) =
        if (order[position] == ChecklistLayout.HEADER) TYPE_HEADER else TYPE_ITEM

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (holder is MakeListVH) holder.bind(list[order[position]])
        else if (holder is HeaderHolder) holder.bind(ChecklistLayout.doneCount(list), expanded) {
            expanded = !expanded
            regroup()
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        if (viewType == TYPE_HEADER) {
            return HeaderHolder(inflater.inflate(R.layout.recycler_done_header, parent, false))
        }
        val binding = RecyclerListItemBinding.inflate(inflater, parent, false)
        binding.root.background = parent.background
        return MakeListVH(binding, mapped, touchHelper, textSize)
    }

    private class HeaderHolder(view: android.view.View) : RecyclerView.ViewHolder(view) {
        private val label = view.findViewById<TextView>(R.id.Label)
        private val chevron = view.findViewById<ImageView>(R.id.Chevron)

        fun bind(done: Int, expanded: Boolean, toggle: () -> Unit) {
            label.text = itemView.context.getString(R.string.checklist_completed, done)
            chevron.rotation = if (expanded) 90f else 0f
            itemView.contentDescription = label.text
            itemView.setOnClickListener { toggle() }
        }
    }

    private companion object {
        const val TYPE_ITEM = 0
        const val TYPE_HEADER = 1
    }
}
