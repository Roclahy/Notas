package com.omgodse.notally.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ReplacementSpan
import androidx.appcompat.content.res.AppCompatResources

/** Iconos Solar dentro de una línea de texto, centrados con las letras. */
object Glyphs {

    fun append(text: SpannableStringBuilder, context: Context, icon: Int, color: Int, size: Int, gap: Int) {
        val drawable = AppCompatResources.getDrawable(context, icon)?.mutate() ?: return
        drawable.setTint(color)
        drawable.setBounds(0, 0, size, size)
        val start = text.length
        text.append("\u2060\u00A0") // invisible para el lector de pantalla
        text.setSpan(CenteredIcon(drawable, gap), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private class CenteredIcon(private val icon: Drawable, private val gap: Int) : ReplacementSpan() {
        override fun getSize(p: Paint, t: CharSequence?, s: Int, e: Int, fm: Paint.FontMetricsInt?) =
            icon.bounds.width() + gap

        override fun draw(
            canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float,
            top: Int, y: Int, bottom: Int, paint: Paint
        ) {
            val metrics = paint.fontMetrics
            val center = y + (metrics.ascent + metrics.descent) / 2f
            canvas.save()
            canvas.translate(x, center - icon.bounds.height() / 2f)
            icon.draw(canvas)
            canvas.restore()
        }
    }
}
