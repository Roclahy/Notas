package com.omgodse.notally.recyclerview

import com.omgodse.notally.room.ListItem

/**
 * Orden de presentación de una lista de tareas al estilo de Apple Notes:
 * primero las pendientes, luego un encabezado «Completadas · N» y, si está
 * desplegado, las marcadas. El almacenamiento no cambia: solo la vista.
 *
 * Cada entrada es el índice de la tarea en la lista guardada, o [HEADER].
 */
object ChecklistLayout {
    const val HEADER = -1

    /** Tarjeta de Inicio: primero lo pendiente, y cuántas tareas quedan sin mostrar. */
    fun preview(items: List<ListItem>, max: Int): Pair<List<ListItem>, Int> {
        val shown = items.sortedBy { it.checked }.take(max)
        return shown to (items.size - shown.size)
    }

    fun build(items: List<ListItem>, expanded: Boolean): IntArray {
        val pending = ArrayList<Int>()
        val done = ArrayList<Int>()
        items.forEachIndexed { index, item -> if (item.checked) done.add(index) else pending.add(index) }
        if (done.isEmpty()) return pending.toIntArray()
        val result = ArrayList<Int>(items.size + 1)
        result.addAll(pending)
        result.add(HEADER)
        if (expanded) result.addAll(done)
        return result.toIntArray()
    }

    fun doneCount(items: List<ListItem>) = items.count { it.checked }
}
