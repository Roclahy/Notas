package com.omgodse.notally.recyclerview

import android.content.Context
import com.omgodse.notally.R
import com.omgodse.notally.room.BaseNote
import com.omgodse.notally.room.Header
import com.omgodse.notally.room.Item
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Vista Lista al estilo de Apple Notes: las notas fijadas primero y el resto
 * agrupado por fecha (Hoy, Ayer, Últimos 7 días, Últimos 30 días, meses).
 * Solo reorganiza las cabeceras; el orden de las notas no cambia.
 */
object DateSections {

    fun group(context: Context, list: List<Item>, now: Long = System.currentTimeMillis()): List<Item> {
        val notes = list.filterIsInstance<BaseNote>()
        if (notes.isEmpty()) return list
        val pinnedLabel = context.getString(R.string.pinned)
        val today = startOfDay(now)
        val dayMs = 86_400_000L
        val monthFormat = SimpleDateFormat("LLLL yyyy", Locale.getDefault())
        val result = ArrayList<Item>(notes.size + 6)
        var current: String? = null
        for (note in notes) {
            val label = if (note.pinned) pinnedLabel else {
                // Redondeado: con el cambio de horario hay días de 23 y de 25 horas.
                val days = Math.floorDiv(today - startOfDay(note.timestamp) + dayMs / 2, dayMs)
                when {
                    days <= 0 -> context.getString(R.string.section_today)
                    days == 1L -> context.getString(R.string.section_yesterday)
                    days <= 7 -> context.getString(R.string.section_previous_7)
                    days <= 30 -> context.getString(R.string.section_previous_30)
                    else -> monthFormat.format(Date(note.timestamp))
                        .replaceFirstChar { it.uppercase() }
                }
            }
            if (label != current) {
                result.add(Header(label))
                current = label
            }
            result.add(note)
        }
        return result
    }

    private fun startOfDay(time: Long): Long = Calendar.getInstance().apply {
        timeInMillis = time
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}
