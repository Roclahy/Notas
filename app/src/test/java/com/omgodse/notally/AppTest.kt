package com.omgodse.notally

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.os.Looper
import com.omgodse.notally.activities.MainActivity
import com.omgodse.notally.preferences.Preferences
import com.omgodse.notally.preferences.Theme
import com.omgodse.notally.room.BaseNote
import com.omgodse.notally.room.Color
import com.omgodse.notally.room.Folder
import com.omgodse.notally.room.Label
import com.omgodse.notally.room.ListItem
import com.omgodse.notally.room.NotallyDatabase
import com.omgodse.notally.room.NotebookFolder
import com.omgodse.notally.room.Type
import com.omgodse.notally.security.PinSecurity
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** App real con notas de ejemplo, para probar pantallas completas. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "es-w392dp-h850dp-xhdpi")
abstract class AppTest {

    protected lateinit var app: Application
    protected val day = 86_400_000L

    @Before fun setUp() {
        FakeKeystore.install()
        app = RuntimeEnvironment.getApplication()
        // Lifecycle guarda la primera Application del proceso; cada prueba tiene la suya.
        androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory::class.java
            .getDeclaredField("sInstance").apply { isAccessible = true }.set(null, null)
        seed()
    }

    protected fun note(
        title: String, body: String = "", age: Long = 0, type: Type = Type.NOTE, pinned: Boolean = false,
        items: List<ListItem> = emptyList(), notebook: Long = 0, color: Color = Color.DEFAULT,
        labels: List<String> = emptyList(), folder: Folder = Folder.NOTES
    ) = BaseNote(0, type, folder, color, title, pinned, System.currentTimeMillis() - age, labels, body,
        emptyList(), items, emptyList(), emptyList(), null, notebookId = notebook)

    private fun seed() = runBlocking {
        // La base es única por proceso: cada prueba empieza con la suya vacía.
        val db = NotallyDatabase.getDatabase(app)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { db.clearAllTables() }
        val trips = db.getNotebookFolderDao().insert(NotebookFolder(name = "Viajes"))
        db.getNotebookFolderDao().insert(NotebookFolder(name = "Privado", passwordHash = "x"))
        db.getLabelDao().insert(listOf(Label("Trabajo"), Label("Casa")))
        val shopping = listOf("Pan" to false, "Leche" to true, "Café de Colombia" to false,
            "Huevos" to false, "Arroz" to true, "Detergente" to false, "Fruta" to false)
            .map { ListItem(it.first, it.second) }
        val dao = db.getBaseNoteDao()
        listOf(
            note("Compra de la semana", type = Type.LIST, items = shopping, pinned = true),
            note("Ideas para la app", "Rediseñar Inicio con lista agrupada\nProbar resortes\nIconos Solar", labels = listOf("Trabajo")),
            note("", "Una nota sin título: la primera línea hace de título\nY esta es la segunda"),
            note("Ruta por Lisboa", "Alfama, Belém y el mirador de Santa Catarina antes del atardecer", day, notebook = trips),
            note("Diario", "Texto que no debe verse", day),
            note("Pintar el salón", type = Type.LIST, items = listOf(ListItem("Lijar", true)), age = 3 * day),
            note("Receta de lentejas", "Remojar la noche anterior. Sofreír cebolla, ajo y zanahoria a fuego lento " +
                "durante diez minutos y añadir el pimentón fuera del fuego.", 4 * day, color = Color.CORAL),
            note("Lecturas pendientes con un título bastante largo que no cabe", "Tres libros", 20 * day),
            note("Archivada", "Texto", 40 * day, folder = Folder.ARCHIVED),
            note("Borrada", "Texto", 40 * day, folder = Folder.DELETED)
        ).forEach { dao.insert(it) }
        val diary = dao.getAllNotes().first { it.title == "Diario" }
        PinSecurity.setNotePin(app, diary.id, "1234")
    }

    protected fun settle() = repeat(25) {
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(60))
        Thread.sleep(8)
    }

    protected fun render(activity: Activity, name: String, over: View? = null) {
        val view = activity.window.decorView
        assertTrue("$name sin tamaño", view.width > 0 && view.height > 0)
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        over?.draw(Canvas(bitmap))
        val file = File("build/renders/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    protected fun home(theme: String): MainActivity {
        Preferences.getInstance(app).savePreference(Theme, theme)
        RuntimeEnvironment.setQualifiers(if (theme == Theme.light) "+notnight" else "+night")
        return Robolectric.buildActivity(MainActivity::class.java).setup().get().also { settle() }
    }

    protected fun notes() = runBlocking { NotallyDatabase.getDatabase(app).getBaseNoteDao().getAllNotes() }

    /** Una nota en cualquier carpeta, también en Eliminados. */
    protected fun stored(id: Long) = runBlocking { NotallyDatabase.getDatabase(app).getBaseNoteDao().get(id)!! }
}
