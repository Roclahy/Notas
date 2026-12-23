package com.omgodse.notally

import org.robolectric.RuntimeEnvironment
import com.omgodse.notally.preferences.Preferences
import com.omgodse.notally.miscellaneous.Operations
import com.omgodse.notally.audio.AudioRecordService
import android.content.ComponentName
import android.app.Application
import android.content.Intent
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.recyclerview.widget.RecyclerView
import com.omgodse.notally.activities.MainActivity
import com.omgodse.notally.activities.MakeList
import com.omgodse.notally.activities.NotallyActivity
import com.omgodse.notally.activities.TakeNote
import com.omgodse.notally.miscellaneous.Constants
import com.omgodse.notally.miscellaneous.surface
import com.omgodse.notally.preferences.Theme
import com.omgodse.notally.recyclerview.adapter.MakeListAdapter
import com.omgodse.notally.room.Folder
import com.omgodse.notally.room.ListItem
import com.omgodse.notally.room.NotallyDatabase
import com.omgodse.notally.room.Type
import com.omgodse.notally.view.NoteTransition
import com.omgodse.notally.view.RevealLayout
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

/** Editor de notas y de listas: tareas, formato y acciones. */
class EditorTest : AppTest() {

    private fun open(home: MainActivity?, title: String, type: Class<out NotallyActivity> = TakeNote::class.java): NotallyActivity {
        val intent = Intent(app, type).putExtra(Constants.SelectedBaseNote, notes().first { it.title == title }.id)
        if (home != null) intent.putExtra(NoteTransition.EXTRA, true)
        val controller = Robolectric.buildActivity(type, intent)
        shadowOf(controller.get()).setIsTaskRoot(home == null)
        return controller.setup().get()
    }

    @Test fun openingAListDoesNotEditItAndCheckingMovesTheTask() {
        val before = notes().first { it.title == "Compra de la semana" }
        open(null, before.title, MakeList::class.java).apply { settle(); finish(); settle() }
        assertEquals(before, notes().first { it.id == before.id })

        val editor = open(null, before.title, MakeList::class.java)
        settle()
        val recycler = editor.findViewById<RecyclerView>(R.id.RecyclerView)
        val adapter = recycler.adapter as MakeListAdapter
        assertEquals(0, adapter.modelIndex(1)) // tras la cabecera, la primera pendiente
        val first = recycler.findViewHolderForAdapterPosition(1)!!.itemView
        first.findViewById<CheckBox>(R.id.CheckBox).performClick()
        settle()
        assertTrue(editor.model.items[0].checked)
        assertEquals("Café de Colombia", editor.model.items[adapter.modelIndex(1)].body)
        assertTrue(adapter.move(1, 2))
        settle()
        assertEquals("Huevos", editor.model.items[adapter.modelIndex(1)].body)
        render(editor, "lista-marcada")
        editor.finish()
        settle()
        val after = notes().first { it.id == before.id }
        assertEquals(listOf("Pan", "Leche", "Huevos", "Café de Colombia"), after.items.take(4).map { it.body })
        assertTrue(after.items[0].checked)
    }

    @Test fun aFastDragShiftsTheTasksInBetween() {
        val editor = open(null, "Compra de la semana", MakeList::class.java)
        settle()
        val adapter = editor.findViewById<RecyclerView>(R.id.RecyclerView).adapter as MakeListAdapter
        assertTrue(adapter.move(1, 4))
        val shown = (1..5).map { editor.model.items[adapter.modelIndex(it)].body }
        assertEquals(listOf("Café de Colombia", "Huevos", "Detergente", "Pan", "Fruta"), shown)
        assertTrue(adapter.move(4, 1))
        assertEquals("Pan", editor.model.items[adapter.modelIndex(1)].body)
    }

    @Test fun aListSurvivesTheNoteEditor() {
        val before = notes().first { it.title == "Compra de la semana" }
        val editor = open(null, before.title, TakeNote::class.java)
        settle()
        editor.findViewById<TextView>(R.id.EnterTitle).text = "Compra"
        editor.finish()
        settle()
        val after = notes().first { it.id == before.id }
        assertEquals(Type.LIST, after.type)
        assertEquals(before.items, after.items)
    }

    @Test fun aListHiddenByAnOldLinkComesBack() {
        val dao = NotallyDatabase.getDatabase(app).getBaseNoteDao()
        val tasks = listOf(ListItem("Pan 10 CUP", false), ListItem("Huevo 20x4 CUP", true))
        val id = runBlocking { dao.insert(note("Oculta", items = tasks)) }
        assertTrue(runBlocking { dao.recoverHiddenLists(dao.getAllNotes()) })
        assertEquals(Type.LIST, stored(id).type)
        assertEquals(tasks, stored(id).items)
        assertFalse(runBlocking { dao.recoverHiddenLists(dao.getAllNotes()) })
        assertEquals(Type.NOTE, notes().first { it.title == "Ideas para la app" }.type)
    }

    @Test fun sharingAListIncludesItsTotal() {
        val text = Operations.getSharedBody(app, listOf(ListItem("Huevo 20x4 CUP", false), ListItem("Pan 5x10 CUP", true)))
        assertEquals("[ ] Huevo 20x4 CUP\n[✓] Pan 5x10 CUP\n\nTotal: 80 + 50 = 130 CUP\n", text)
        assertEquals("[ ] Pan\n", Operations.getSharedBody(app, listOf(ListItem("Pan", false))))
    }

    @Test fun theTotalFollowsWhatIsWritten() {
        runBlocking {
            NotallyDatabase.getDatabase(app).getBaseNoteDao().insert(note("Mercado", type = Type.LIST, items = listOf(
                ListItem("Huevo 20x4 CUP", false), ListItem("Pan 5x10 CUP", false),
                ListItem("Café 10 USD", false), ListItem("Queso 25.90 USD", true), ListItem("Servilletas", false))))
        }
        for (theme in listOf(Theme.light, Theme.dark, Theme.amoled)) {
            Preferences.getInstance(app).savePreference(Theme, theme)
            RuntimeEnvironment.setQualifiers(if (theme == Theme.light) "+notnight" else "+night")
            val editor = open(null, "Mercado", MakeList::class.java)
            settle()
            val total = ArrayList<View>().also {
                editor.window.decorView.findViewsWithText(it, "Total:", View.FIND_VIEWS_WITH_TEXT)
            }.single() as TextView
            assertEquals("Total: 80 + 50 = 130 CUP\nTotal: 10 + 25.90 = 35.90 USD", total.text.toString())
            render(editor, "total-$theme")
            if (theme == Theme.amoled) {
                val row = editor.findViewById<RecyclerView>(R.id.RecyclerView).findViewHolderForAdapterPosition(1)!!.itemView
                row.findViewById<EditText>(R.id.EditText).setText("Huevo")
                assertEquals("Total: 50 CUP\nTotal: 10 + 25.90 = 35.90 USD", total.text.toString())
            }
            editor.finish()
            settle()
        }
    }

    @Test fun longListsRecycleTheirRows() {
        runBlocking {
            NotallyDatabase.getDatabase(app).getBaseNoteDao().insert(note("Larga", type = Type.LIST,
                items = (1..300).map { ListItem("Tarea $it", false) }))
        }
        val editor = open(null, "Larga", MakeList::class.java)
        settle()
        assertTrue(editor.findViewById<RecyclerView>(R.id.RecyclerView).childCount < 40)
    }

    @Test fun formatBarStylesTheSelection() {
        val editor = open(null, "Ideas para la app")
        settle()
        val body = editor.findViewById<EditText>(R.id.EnterBody)
        body.setSelection(0, 9)
        val bar = editor.findViewById<ViewGroup>(R.id.FormatBar)
        bar.getChildAt(0).performClick()
        settle()
        assertTrue(bar.getChildAt(0).isSelected)
        render(editor, "formato")
        editor.finish()
        settle()
        val span = notes().first { it.title == "Ideas para la app" }.spans.single { it.bold }
        assertEquals(0 to 9, span.start to span.end)
    }

    @Test fun actionsSheetOffersEverything() {
        val editor = open(null, "Ruta por Lisboa")
        settle()
        val menu = editor.findViewById<Toolbar>(R.id.Toolbar).menu
        menu.performIdentifierAction(0, 0)
        editor.findViewById<Toolbar>(R.id.Toolbar).let { bar ->
            val more = (0 until bar.menu.size()).map(bar.menu::getItem).last()
            (more as androidx.appcompat.view.menu.MenuItemImpl).invoke()
        }
        settle()
        val sheet = ShadowDialog.getLatestDialog()
        val texts = ArrayList<String>()
        fun walk(view: View) {
            if (view is TextView && view.isShown) texts += view.text.toString()
            if (view is ViewGroup) (0 until view.childCount).forEach { walk(view.getChildAt(it)) }
        }
        walk(sheet.window!!.decorView)
        for (id in listOf(R.string.pin, R.string.notas_tile_move, R.string.notas_tile_lock, R.string.notas_tile_remind,
            R.string.search, R.string.labels, R.string.backlinks, R.string.share, R.string.add_images,
            R.string.draw_with_finger, R.string.record_audio, R.string.change_color, R.string.wallpaper_custom,
            R.string.archive, R.string.delete)) {
            assertTrue(editor.getString(id), texts.contains(editor.getString(id)))
        }
        render(editor, "hoja", over = sheet.window!!.decorView)
    }

    @Test fun backClosesTheSearchFirstAndThenTheNote() {
        val editor = open(null, "Ruta por Lisboa")
        settle()
        editor.model.searchEnabled.value = true
        editor.onBackPressedDispatcher.onBackPressed()
        settle()
        assertFalse(editor.model.searchEnabled.value)
        assertFalse(editor.isFinishing)
        editor.onBackPressedDispatcher.onBackPressed()
        settle()
        assertTrue(editor.isFinishing)
    }

    @Test fun backWithoutARecordingClosesTheRecorder() {
        val intent = Intent(app, AudioRecordService::class.java)
        shadowOf(app as Application).setComponentNameAndServiceForBindServiceForIntent(intent,
            ComponentName(app, AudioRecordService::class.java), Robolectric.setupService(AudioRecordService::class.java).onBind(intent))
        val recorder = Robolectric.buildActivity(com.omgodse.notally.activities.RecordAudio::class.java).setup().get()
        recorder.onBackPressedDispatcher.onBackPressed()
        settle()
        assertTrue(recorder.isFinishing)
    }
}
