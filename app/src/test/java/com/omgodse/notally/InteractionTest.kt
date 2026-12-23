package com.omgodse.notally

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

/** Comportamiento de las pantallas nuevas: gestos, transición, listas y formato. */
class InteractionTest : AppTest() {

    private fun open(home: MainActivity?, title: String, type: Class<out NotallyActivity> = TakeNote::class.java): NotallyActivity {
        val intent = Intent(app, type).putExtra(Constants.SelectedBaseNote, notes().first { it.title == title }.id)
        if (home != null) intent.putExtra(NoteTransition.EXTRA, true)
        val controller = Robolectric.buildActivity(type, intent)
        shadowOf(controller.get()).setIsTaskRoot(home == null)
        return controller.setup().get()
    }

    private fun MainActivity.recycler() = findViewById<RecyclerView>(R.id.RecyclerView)

    private fun MainActivity.row(title: String): View {
        val recycler = recycler()
        return (0 until recycler.childCount).map(recycler::getChildAt).first { row ->
            row.findViewById<TextView>(R.id.Title)?.text?.contains(title) == true
        }
    }

    private fun swipe(home: MainActivity, title: String, distance: Float) {
        val recycler = home.recycler()
        val row = home.row(title)
        val y = row.top + row.height / 2f
        val x = recycler.width / 2f
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, dx: Float, time: Long) {
            val event = MotionEvent.obtain(start, start + time, action, x + dx, y, 0)
            recycler.dispatchTouchEvent(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, 0f, 0)
        for (step in 1..12) send(MotionEvent.ACTION_MOVE, distance * step / 12, step * 60L)
        if (abs(distance) > 200) render(home, "gesto-" + if (distance > 0) "fijar" else "eliminar")
        // Se queda quieto antes de soltar: decide la distancia, no la velocidad.
        send(MotionEvent.ACTION_MOVE, distance, 1200)
        send(MotionEvent.ACTION_MOVE, distance, 1300)
        send(MotionEvent.ACTION_UP, distance, 1310)
        settle()
    }

    @Test fun swipeLeftDeletesAndUndoRestores() {
        val home = home(Theme.dark)
        val id = notes().first { it.title == "Ideas para la app" }.id
        swipe(home, "Ideas para la app", -500f)
        assertEquals(Folder.DELETED, stored(id).folder)
        home.findViewById<View>(com.google.android.material.R.id.snackbar_action).performClick()
        settle()
        assertEquals(Folder.NOTES, stored(id).folder)
        render(home, "deshecho")
        assertEquals(0f, home.row("Ideas para la app").findViewById<View>(R.id.Content).translationX, 0f)
    }

    @Test fun swipeRightPinsAndShortSwipeDoesNothing() {
        val home = home(Theme.dark)
        swipe(home, "Ruta por Lisboa", 120f)
        assertFalse(notes().first { it.title == "Ruta por Lisboa" }.pinned)
        swipe(home, "Ruta por Lisboa", 500f)
        assertTrue(notes().first { it.title == "Ruta por Lisboa" }.pinned)
    }

    @Test fun lockedNotesCannotBeSwiped() {
        val home = home(Theme.dark)
        swipe(home, "Diario", -500f)
        assertEquals(Folder.NOTES, notes().first { it.title == "Diario" }.folder)
    }

    @Test fun lockedContentIsNotSearchable() {
        val home = home(Theme.dark)
        home.go(R.id.Search)
        settle()
        val field = home.findViewById<TextView>(R.id.EnterSearchKeyword)
        val count = { home.recycler().adapter!!.itemCount }
        field.text = "no debe verse"
        settle()
        assertEquals(0, count())
        field.text = "Diario"
        settle()
        assertTrue(count() > 0)
        field.text = "mirador"
        settle()
        assertTrue(count() > 0)
        render(home, "busqueda")
    }

    @Test fun noteOpensFromItsRowAndReturnsToIt() {
        val home = home(Theme.dark)
        val row = home.row("Ideas para la app")
        val editor = open(home, "Ideas para la app")
        val reveal = editor.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as RevealLayout
        settle()
        assertEquals(1f, reveal.progress, 0.01f)
        assertEquals(View.VISIBLE, row.visibility)
        assertEquals(0.95f, home.findViewById<View>(R.id.RelativeLayout).scaleX, 0.001f)

        editor.findViewById<TextView>(R.id.EnterTitle).text = "Título nuevo"
        editor.finish()
        settle()
        assertTrue(editor.isFinishing)
        assertEquals(1f, home.findViewById<View>(R.id.RelativeLayout).scaleX, 0.001f)
        assertEquals(View.VISIBLE, row.visibility)
        assertTrue(notes().any { it.title == "Título nuevo" })
        assertTrue(home.row("Título nuevo").isShown)
    }

    /** Fotogramas intermedios de la apertura, superpuestos a Inicio como en el teléfono. */
    @Test fun revealFrames() {
        val home = home(Theme.dark)
        val row = home.row("Ruta por Lisboa")
        val editor = open(null, "Ruta por Lisboa")
        settle()
        val reveal = editor.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as RevealLayout
        reveal.origin = NoteTransition.bounds(row, reveal)
        reveal.originColor = home.surface
        reveal.picture = NoteTransition.picture(row)
        row.visibility = View.INVISIBLE
        for (step in listOf(0.05f, 0.3f, 0.6f, 0.9f)) {
            home.onEditorProgress(step)
            reveal.progress = step
            render(home, "abrir-" + (step * 100).toInt(), over = reveal)
        }
    }

    @Test fun backLeavesTheOpenFolderBeforeLeavingTheApp() {
        val home = home(Theme.dark)
        val viajes = runBlocking { NotallyDatabase.getDatabase(app).getNotebookFolderDao().listOnce() }
            .first { it.name == "Viajes" }
        home.selectNotebook(viajes.id, viajes.name, false)
        settle()
        assertEquals("Viajes", home.findViewById<TextView>(R.id.LargeTitle)?.text?.toString() ?: "Viajes")
        assertTrue(home.onBackPressedDispatcher.hasEnabledCallbacks())
        home.onBackPressedDispatcher.onBackPressed()
        settle()
        assertFalse(home.isFinishing)
        home.row("Ideas para la app") // vuelven todas las notas
        // Sin nada que cerrar, el sistema decide: así puede animar la salida.
        assertFalse(home.onBackPressedDispatcher.hasEnabledCallbacks())
    }

    @Test fun backReturnsFromEveryScreenToHome() {
        val home = home(Theme.dark)
        home.go(R.id.Settings)
        settle()
        home.onBackPressedDispatcher.onBackPressed()
        settle()
        assertFalse(home.isFinishing)
        home.row("Ideas para la app")
    }
}
