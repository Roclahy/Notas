package com.omgodse.notally.recyclerview.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.omgodse.notally.R
import com.omgodse.notally.databinding.RecyclerListItemBinding
import com.omgodse.notally.recyclerview.ChecklistLayout
import com.omgodse.notally.recyclerview.DragCallback
import com.omgodse.notally.recyclerview.ListItemListener
import com.omgodse.notally.recyclerview.viewholder.MakeListVH
import com.omgodse.notally.room.ListItem
import com.omgodse.notally.view.Springs

/**
 * Editor de listas en una sola RecyclerView: [top] (título y fecha), las pendientes, [add]
 * («Añadir tarea»), el bloque «Completadas» y [bottom] (audios y etiquetas).
 *
 * Las posiciones del adaptador no coinciden con las de [list]. Todo el tráfico hacia el oyente
 * usa el índice real de la tarea en [list], nunca la posición visual.
 */
class MakeListAdapter(
    private val textSize: String,
    elevation: Float,
    val list: ArrayList<ListItem>,
    private val top: View,
    private val add: View,
    private val bottom: View,
    private val listener: ListItemListener
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val touchHelper = ItemTouchHelper(DragCallback(elevation, this))

    var expanded = true
        private set

    /** Índices reales, o los marcadores negativos de las filas que no son tareas. */
    private var order = arrange()
    /** La misma disposición por identidad: permite animar aunque los índices se desplacen. */
    private var shown = identities()

    /** Color del texto de la nota; cambia con su fondo. */
    var foreground: Int = 0
        set(value) {
            if (field == value) return
            field = value
            notifyItemRangeChanged(0, itemCount, COLORS)
        }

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
            listener.checkedChanged(it, checked)
            // La casilla late antes de que la fila viaje a su bloque.
            recycler?.postDelayed({ regroup() }, if (Springs.enabled(top.context)) 220L else 0L)
        }
        override fun moved() = listener.moved()
    }

    private var recycler: RecyclerView? = null

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        recycler = recyclerView
        touchHelper.attachToRecyclerView(recyclerView)
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        recycler = null
    }

    private fun arrange(): IntArray {
        val rows = ChecklistLayout.build(list, expanded)
        val header = rows.indexOf(ChecklistLayout.HEADER).let { if (it < 0) rows.size else it }
        return intArrayOf(TOP) + rows.copyOfRange(0, header) + ADD + rows.copyOfRange(header, rows.size) + BOTTOM
    }

    private fun identities(): List<Any> = order.map { if (it >= 0) list[it] else it }

    /** Índice real de la tarea mostrada en [position], o -1 si no es una tarea. */
    fun modelIndex(position: Int): Int = order.getOrNull(position)?.takeIf { it >= 0 } ?: -1

    /** Posición visual de la tarea con ese índice real, o -1. */
    fun positionOf(index: Int): Int = order.indexOf(index)

    /** Recoloca las filas tras añadir, quitar o marcar, animando solo lo que cambia. */
    fun regroup() {
        val previous = shown
        order = arrange()
        shown = identities()
        val current = shown
        DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = previous.size
            override fun getNewListSize() = current.size
            override fun areItemsTheSame(old: Int, new: Int): Boolean {
                val a = previous[old]
                val b = current[new]
                // ListItem se compara por identidad: puede haber dos tareas con el mismo texto.
                return if (a is ListItem || b is ListItem) a === b else a == b
            }
            override fun areContentsTheSame(old: Int, new: Int) = current[new] != ChecklistLayout.HEADER
            override fun getChangePayload(old: Int, new: Int): Any = COUNT
        }).dispatchUpdatesTo(this)
    }

    /**
     * Mueve una tarea durante el arrastre; no se mezclan pendientes con completadas. Un gesto
     * rápido puede saltar varias filas: las intermedias se corren un puesto, igual que en pantalla.
     */
    fun move(from: Int, to: Int): Boolean {
        val a = modelIndex(from)
        val b = modelIndex(to)
        if (a < 0 || b < 0 || list[a].checked != list[b].checked) return false
        val slots = (if (from <= to) from..to else from downTo to).map(::modelIndex)
        if (slots.any { it < 0 }) return false
        val moved = list[a]
        for (i in 0 until slots.lastIndex) list[slots[i]] = list[slots[i + 1]]
        list[b] = moved
        shown = identities()
        notifyItemMoved(from, to)
        recycler?.let(Springs::tick)
        mapped.moved()
        return true
    }

    override fun getItemCount() = order.size

    override fun getItemViewType(position: Int) = when (order[position]) {
        TOP -> TYPE_TOP
        ADD -> TYPE_ADD
        BOTTOM -> TYPE_BOTTOM
        ChecklistLayout.HEADER -> TYPE_HEADER
        else -> TYPE_ITEM
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int, payloads: List<Any>) {
        if (payloads.isNotEmpty() && payloads.all { it == COLORS }) {
            (holder as? MakeListVH)?.paint(foreground)
        } else onBindViewHolder(holder, position)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (holder is MakeListVH) holder.bind(list[order[position]], foreground)
        else if (holder is HeaderHolder) holder.bind(ChecklistLayout.doneCount(list), expanded) {
            expanded = !expanded
            regroup()
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_HEADER -> HeaderHolder(inflater.inflate(R.layout.recycler_done_header, parent, false))
            TYPE_TOP -> FixedHolder(top)
            TYPE_ADD -> FixedHolder(add)
            TYPE_BOTTOM -> FixedHolder(bottom)
            else -> MakeListVH(RecyclerListItemBinding.inflate(inflater, parent, false), mapped, touchHelper, textSize)
        }
    }

    /** Vistas únicas del editor: conservan su estado aunque salgan de la pantalla. */
    private class FixedHolder(view: View) : RecyclerView.ViewHolder(view.apply {
        (parent as? ViewGroup)?.removeView(this)
        layoutParams = RecyclerView.LayoutParams(-1, -2)
    }) {
        init { setIsRecyclable(false) }
    }

    private class HeaderHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val label = view.findViewById<TextView>(R.id.Label)
        private val chevron = view.findViewById<ImageView>(R.id.Chevron)
        private var bound = false

        fun bind(done: Int, expanded: Boolean, toggle: () -> Unit) {
            label.text = itemView.context.getString(R.string.checklist_completed, done)
            val rotation = if (expanded) 90f else 0f
            if (bound) Springs.to(chevron, DynamicAnimation.ROTATION, rotation, Springs.reorder)
            else chevron.rotation = rotation
            bound = true
            itemView.contentDescription = label.text
            itemView.setOnClickListener { Springs.tick(it); toggle() }
        }
    }

    private companion object {
        const val TOP = -2
        const val ADD = -3
        const val BOTTOM = -4
        const val TYPE_ITEM = 0
        const val TYPE_HEADER = 1
        const val TYPE_TOP = 2
        const val TYPE_ADD = 3
        const val TYPE_BOTTOM = 4
        const val COLORS = "colors"
        const val COUNT = "count"
    }
}
