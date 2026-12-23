package com.omgodse.notally.view

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import java.lang.ref.WeakReference

/**
 * Une la fila de una nota con su editor. Inicio sigue visible (y vivo) bajo el editor,
 * así que al cerrar se mide dónde está la fila en ese momento, no dónde estaba al abrir.
 */
object NoteTransition {

    /** Marca en el Intent: la nota se abre desde Inicio y puede animarse con su fila. */
    const val EXTRA = "notas.from_home"

    interface Source {
        /** Fila o tarjeta visible de esa nota, o null si ahora no está en pantalla. */
        fun noteView(id: Long): View?
        /** Botón desde el que nació una nota nueva. */
        fun createButton(list: Boolean): View?
        /** 0 = editor cerrado, 1 = abierto. */
        fun onEditorProgress(progress: Float)
    }

    private var source = WeakReference<Source>(null)
    private var hidden = WeakReference<View>(null)

    fun attach(new: Source) { source = WeakReference(new) }

    fun detach(old: Source) {
        if (source.get() === old) {
            showSource()
            source.clear()
        }
    }

    fun progress(value: Float) { source.get()?.onEditorProgress(value) }

    fun viewFor(id: Long, list: Boolean): View? {
        val from = source.get() ?: return null
        return (if (id > 0L) from.noteView(id) else from.createButton(list))
            ?.takeIf { it.isAttachedToWindow && it.width > 0 }
    }

    /** La fila se oculta mientras su contenido viaja, para no verla dos veces. */
    fun hide(view: View) {
        if (hidden.get() === view) return
        showSource()
        view.visibility = View.INVISIBLE
        hidden = WeakReference(view)
    }

    fun showSource() {
        hidden.get()?.visibility = View.VISIBLE
        hidden.clear()
    }

    fun bounds(view: View, into: View): Rect {
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        val base = IntArray(2)
        into.getLocationOnScreen(base)
        val x = location[0] - base[0]
        val y = location[1] - base[1]
        return Rect(x, y, x + (view.width * view.scaleX).toInt(), y + (view.height * view.scaleY).toInt())
    }

    fun picture(view: View): Bitmap? = try {
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
    } catch (_: Throwable) { null } // sin memoria: la transición sigue sin la imagen de la fila
}
