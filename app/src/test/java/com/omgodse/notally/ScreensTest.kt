package com.omgodse.notally

import android.content.Intent
import android.view.View
import androidx.navigation.fragment.NavHostFragment
import com.omgodse.notally.activities.MainActivity
import com.omgodse.notally.activities.MakeList
import com.omgodse.notally.activities.NotallyActivity
import com.omgodse.notally.activities.TakeNote
import com.omgodse.notally.miscellaneous.Constants
import com.omgodse.notally.preferences.Theme
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.Robolectric

/**
 * Abre las pantallas reales con notas de ejemplo en los tres temas. Falla si alguna no se puede
 * construir y deja una imagen de cada una en build/renders para revisarla a ojo.
 */
class ScreensTest : AppTest() {

    private fun MainActivity.destination() = (supportFragmentManager
        .findFragmentById(R.id.NavHostFragment) as NavHostFragment).navController.currentDestination?.id

    private fun tour(theme: String) {
        val main = home(theme)
        render(main, "$theme-inicio")
        main.findViewById<View>(R.id.ToggleView).performClick(); settle()
        render(main, "$theme-tarjetas")
        main.findViewById<View>(R.id.ToggleView).performClick(); settle()
        main.findViewById<View>(R.id.Back).performClick(); settle()
        assertEquals(R.id.Folders, main.destination())
        render(main, "$theme-carpetas")
        for ((id, name) in listOf(R.id.Labels to "etiquetas", R.id.Archived to "archivo", R.id.Deleted to "eliminados",
            R.id.Settings to "ajustes", R.id.Drive to "drive", R.id.Search to "buscar")) {
            main.go(id); settle()
            assertEquals(name, id, main.destination())
            render(main, "$theme-$name")
            main.onBackPressed(); settle()
            assertEquals(R.id.Folders, main.destination())
        }
        main.onBackPressed(); settle()
        assertEquals(R.id.Notes, main.destination())
        main.finish()

        val notes = notes()
        fun open(type: Class<out NotallyActivity>, title: String, name: String) {
            val intent = Intent(app, type).putExtra(Constants.SelectedBaseNote, notes.first { it.title == title }.id)
            val editor = Robolectric.buildActivity(type, intent).setup().get()
            settle()
            render(editor, "$theme-$name")
        }
        open(TakeNote::class.java, "Receta de lentejas", "editor-nota")
        open(MakeList::class.java, "Compra de la semana", "editor-lista")
    }

    @Test fun amoled() = tour(Theme.amoled)
    @Test fun dark() = tour(Theme.dark)
    @Test fun light() = tour(Theme.light)
}
