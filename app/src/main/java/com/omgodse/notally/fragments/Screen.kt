package com.omgodse.notally.fragments

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import androidx.appcompat.view.ContextThemeWrapper
import com.omgodse.notally.R
import com.omgodse.notally.activities.MainActivity
import com.omgodse.notally.miscellaneous.dp
import com.omgodse.notally.miscellaneous.themeColor

/** Pantalla de Inicio con título grande que se pliega en la barra superior al desplazar. */
interface Screen {
    fun screenTitle(context: Context): CharSequence
    fun reportScroll()

    /** Hueco que deben dejar libre al final las barras inferior y del sistema, en píxeles. */
    fun setBottomSpace(space: Int)
}

/** Base de las pantallas hechas con bloques de filas: Carpetas, Etiquetas, Ajustes y Drive. */
abstract class RowsScreen : Fragment(), Screen {

    private var scroll: NestedScrollView? = null
    protected lateinit var column: LinearLayout
        private set
    private var title: TextView? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        val context = requireContext()
        column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(16), 0, context.dp(16), context.dp(40))
        }
        return NestedScrollView(context).apply {
            isFillViewport = true
            clipToPadding = false
            setBackgroundColor(context.themeColor(android.R.attr.colorBackground))
            addView(column, ViewGroup.LayoutParams(-1, -2))
            setOnScrollChangeListener { _: NestedScrollView, _, _, _, _ -> reportScroll() }
            scroll = this
        }
    }

    /** Vacía la pantalla y pone su título grande. */
    protected fun start() {
        column.removeAllViews()
        title = TextView(ContextThemeWrapper(requireContext(), R.style.LargeTitle), null, 0, R.style.LargeTitle).apply {
            text = screenTitle(requireContext())
            setPadding(paddingLeft + context.dp(4), paddingTop, paddingRight, paddingBottom)
        }
        column.addView(title)
        (activity as? MainActivity)?.showScreen(this)
        reportScroll()
    }

    override fun setBottomSpace(space: Int) {
        if (view != null) column.setPadding(column.paddingLeft, 0, column.paddingRight, space + column.dp(8))
    }

    override fun onDestroyView() {
        super.onDestroyView()
        scroll = null
        title = null
    }

    override fun reportScroll() {
        (activity as? MainActivity)?.onScreenScrolled(this, scroll?.scrollY ?: 0)
    }
}
