package com.omgodse.notally.recyclerview

import com.omgodse.notally.AppTest
import com.omgodse.notally.R
import com.omgodse.notally.room.Header
import java.util.Calendar
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class DateSectionsTest : AppTest() {

    private val zone = TimeZone.getDefault()

    @After fun restoreZone() = TimeZone.setDefault(zone)

    @Test fun yesterdayIsStillYesterdayAfterTheClockChange() {
        // En La Habana el 1 de noviembre de 2026 dura 25 horas.
        TimeZone.setDefault(TimeZone.getTimeZone("America/Havana"))
        fun at(day: Int, hour: Int) = Calendar.getInstance().apply {
            clear()
            set(2026, Calendar.NOVEMBER, day, hour, 0)
        }.timeInMillis
        val sections = DateSections.group(app, listOf(note("Domingo").copy(timestamp = at(1, 8))), at(2, 10))
        assertEquals(app.getString(R.string.section_yesterday), (sections.first() as Header).label)
    }
}
