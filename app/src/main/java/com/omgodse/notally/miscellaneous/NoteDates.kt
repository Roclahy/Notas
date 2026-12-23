package com.omgodse.notally.miscellaneous

import android.content.Context
import com.omgodse.notally.R
import com.omgodse.notally.preferences.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Fecha breve de una nota: la hora si es de hoy, «Ayer», el día de la semana o la fecha. */
object NoteDates {

    fun short(context: Context, timestamp: Long, preference: String, now: Long = System.currentTimeMillis()): String? {
        val date = Date(timestamp)
        val medium = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM)
        return when (preference) {
            DateFormat.none -> null
            DateFormat.absolute -> medium.format(date)
            else -> when (daysBetween(timestamp, now)) {
                0 -> android.text.format.DateFormat.getTimeFormat(context).format(date)
                1 -> context.getString(R.string.section_yesterday)
                in 2..6 -> SimpleDateFormat("EEEE", Locale.getDefault()).format(date)
                    .replaceFirstChar { it.uppercase() }
                else -> medium.format(date)
            }
        }
    }

    /** Días naturales, no bloques de 24 h: resiste los cambios de horario. */
    fun daysBetween(from: Long, to: Long): Int {
        val start = Calendar.getInstance().apply { timeInMillis = from }
        val end = Calendar.getInstance().apply { timeInMillis = to }
        if (from > to) return if (sameDay(start, end)) 0 else -1
        var days = 0
        while (!sameDay(start, end) && days <= 31) {
            start.add(Calendar.DAY_OF_MONTH, 1)
            days++
        }
        return days
    }

    private fun sameDay(a: Calendar, b: Calendar) =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
}
