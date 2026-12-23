package com.omgodse.notally.viewmodels

import android.app.AlarmManager
import android.app.Application
import android.content.Context
import android.text.SpannableStringBuilder
import com.omgodse.notally.FakeKeystore
import com.omgodse.notally.ReminderReceiver
import com.omgodse.notally.room.Folder
import com.omgodse.notally.room.Frequency
import com.omgodse.notally.room.NotallyDatabase
import com.omgodse.notally.room.Reminder
import kotlinx.coroutines.async
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class NoteSavingTest {
    private lateinit var app: Application
    private val dao get() = NotallyDatabase.getDatabase(app).getBaseNoteDao()

    @Before fun setUp() {
        FakeKeystore.install()
        app = RuntimeEnvironment.getApplication()
    }

    /** Avanza el hilo principal hasta que termine el trabajo suspendido. */
    private fun <T> wait(block: suspend () -> T): T {
        val job = CoroutineScope(Dispatchers.Main).async { block() }
        val limit = System.currentTimeMillis() + 10_000
        while (!job.isCompleted && System.currentTimeMillis() < limit) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        @Suppress("OPT_IN_USAGE") return job.getCompleted()
    }

    private fun newNote(body: String) = NotallyModel(app).also {
        it.title = "Nota"
        it.body = SpannableStringBuilder(body)
    }

    private fun reopened(id: Long) = NotallyModel(app).also { wait { it.setState(id) } }

    @Test fun openingAndClosingDoesNotTouchTheNote() {
        val id = wait { newNote("hola").saveNote() }
        val before = dao.get(id)!!
        Thread.sleep(5)
        wait { reopened(id).saveNote() }
        assertEquals(before, dao.get(id))
    }

    @Test fun editingChangesModifiedAtButPinningDoesNot() {
        val id = wait { newNote("hola").saveNote() }
        val created = dao.get(id)!!
        Thread.sleep(5)
        wait { reopened(id).also { it.pinned.value = true }.saveNote() }
        val pinned = dao.get(id)!!
        assertTrue(pinned.pinned)
        assertEquals(created.modifiedAt, pinned.modifiedAt)
        wait { reopened(id).also { it.body = SpannableStringBuilder("hola!") }.saveNote() }
        val edited = dao.get(id)!!
        assertTrue(edited.modifiedAt > created.modifiedAt)
        assertEquals(created.timestamp, edited.timestamp)
        assertEquals(created.uuid, edited.uuid)
    }

    @Test fun aNewNoteCanBeFoundByItsUuidAfterTheProcessDies() {
        val model = newNote("borrador")
        val id = wait { model.saveNote() }
        assertEquals(id, dao.getIdByUuid(model.uuid))
    }

    @Test fun remindersAreSilencedInTheBinAndComeBackWhenRestored() {
        val alarms = shadowOf(app.getSystemService(Context.ALARM_SERVICE) as AlarmManager)
        val model = newNote("cita")
        model.reminder.value = Reminder(System.currentTimeMillis() + 3_600_000L, Frequency.ONCE)
        val id = wait { model.saveNote() }
        assertNotNull("La nota nueva programa su aviso", alarms.peekNextScheduledAlarm())
        wait { dao.move(longArrayOf(id), Folder.DELETED) }
        ReminderReceiver.sync(app, longArrayOf(id))
        assertEquals(0, alarms.scheduledAlarms.size)
        assertTrue(dao.getAllReminders().isEmpty())
        wait { dao.move(longArrayOf(id), Folder.NOTES) }
        ReminderReceiver.sync(app, longArrayOf(id))
        assertEquals(1, alarms.scheduledAlarms.size)
    }
}
