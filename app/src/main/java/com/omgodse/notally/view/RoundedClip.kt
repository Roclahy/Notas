package com.omgodse.notally.view

import android.graphics.Path
import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import com.omgodse.notally.miscellaneous.dp
import com.omgodse.notally.miscellaneous.separator

/**
 * Fila dentro de un bloque: solo redondea las esquinas de los extremos y dibuja el separador.
 * El contorno se extiende más allá del borde recto porque Android no recorta esquinas sueltas
 * con el contorno en todas las versiones.
 */
class GroupedRowLayout(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {

    private var first = true
    private var last = true
    private val line = Paint().apply { color = context.separator }
    private val radius = dp(18f)

    init {
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val over = radius.toInt() + 1
                outline.setRoundRect(0, if (first) 0 else -over, view.width,
                    if (last) view.height else view.height + over, if (first || last) radius else 0f)
            }
        }
        clipToOutline = true
        setWillNotDraw(false)
    }

    fun setEdges(first: Boolean, last: Boolean) {
        if (this.first == first && this.last == last) return
        this.first = first
        this.last = last
        invalidateOutline()
        invalidate()
    }

    /** El recorte por contorno solo existe en pantalla: al dibujar en una imagen se hace a mano. */
    override fun draw(canvas: Canvas) {
        if (canvas.isHardwareAccelerated || !(first || last)) {
            super.draw(canvas)
            return
        }
        val save = canvas.save()
        canvas.clipPath(Path().apply {
            addRoundRect(0f, if (first) 0f else -radius * 2, width.toFloat(),
                if (last) height.toFloat() else height + radius * 2, radius, radius, Path.Direction.CW)
        })
        super.draw(canvas)
        canvas.restoreToCount(save)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (!last) {
            val thickness = dp(0.5f).coerceAtLeast(1f)
            canvas.drawRect(dp(16f), height - thickness, width.toFloat(), height.toFloat(), line)
        }
    }
}
