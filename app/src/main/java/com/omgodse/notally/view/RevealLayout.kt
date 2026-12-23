package com.omgodse.notally.view

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.widget.FrameLayout
import androidx.core.graphics.ColorUtils
import com.omgodse.notally.miscellaneous.dp

/**
 * Contenedor del editor. Con [progress] en 0 el contenido ocupa el sitio de la fila de origen y
 * con 1 toda la pantalla. El valor lo mueve un resorte o el gesto «atrás», en cualquier sentido.
 */
class RevealLayout(context: Context) : FrameLayout(context) {

    var origin: Rect? = null
    var originRadius = dp(18f)
    var originColor = Color.TRANSPARENT
    var picture: Bitmap? = null
    var contentColor = Color.TRANSPARENT

    var progress = 1f
        set(value) {
            field = value
            place()
            invalidate()
        }

    private val path = Path()
    private val frame = RectF()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ghost = Paint(Paint.FILTER_BITMAP_FLAG)
    private val screenRadius = dp(30f)

    private fun mix(from: Float, to: Float, amount: Float) = from + (to - from) * amount

    private val settled get() = progress >= 0.9995f && progress <= 1.0005f

    private fun place() {
        val child = getChildAt(0) ?: return
        val p = progress
        val q = p.coerceIn(0f, 1f)
        val from = origin
        if (settled) {
            child.translationX = 0f
            child.translationY = 0f
            child.alpha = 1f
            return
        }
        if (from == null) { // sin fila de origen: sube y aparece
            child.translationY = height * 0.12f * (1f - p)
            child.alpha = q
            return
        }
        child.translationX = mix(from.left * 0.6f, 0f, p)
        child.translationY = mix(from.top - dp(40f), 0f, p)
        child.alpha = ((q - 0.12f) / 0.4f).coerceIn(0f, 1f)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        place()
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (settled) {
            super.dispatchDraw(canvas)
            return
        }
        val q = progress.coerceIn(0f, 1f)
        canvas.drawColor(ColorUtils.setAlphaComponent(Color.BLACK, (0x66 * q).toInt()))
        val from = origin
        if (from == null) {
            super.dispatchDraw(canvas)
            return
        }
        val p = progress
        frame.set(mix(from.left.toFloat(), 0f, p), mix(from.top.toFloat(), 0f, p),
            mix(from.right.toFloat(), width.toFloat(), p), mix(from.bottom.toFloat(), height.toFloat(), p))
        val radius = mix(originRadius, screenRadius, q)
        path.rewind()
        path.addRoundRect(frame, radius, radius, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(path)
        fill.color = ColorUtils.blendARGB(originColor, contentColor, (q / 0.5f).coerceIn(0f, 1f))
        canvas.drawRect(frame, fill)
        super.dispatchDraw(canvas)
        val image = picture
        if (image != null && q < 0.35f) {
            ghost.alpha = ((1f - q / 0.35f) * 255).toInt()
            canvas.drawBitmap(image, frame.left, frame.top, ghost)
        }
        canvas.restoreToCount(save)
    }

    override fun onDescendantInvalidated(child: View, target: View) {
        super.onDescendantInvalidated(child, target)
        if (!settled) invalidate()
    }
}
