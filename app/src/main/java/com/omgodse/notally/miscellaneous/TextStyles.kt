package com.omgodse.notally.miscellaneous

import android.graphics.Typeface
import android.text.Editable
import android.text.Spannable
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan

/** Estilos de la barra de formato: consultar, poner y quitar sobre un tramo de texto. */
enum class TextStyle {
    BOLD, ITALIC, STRIKE;

    fun matches(span: Any): Boolean = when (this) {
        BOLD -> span is StyleSpan && span.style == Typeface.BOLD
        ITALIC -> span is StyleSpan && span.style == Typeface.ITALIC
        STRIKE -> span is StrikethroughSpan
    }

    private fun create(): Any = when (this) {
        BOLD -> StyleSpan(Typeface.BOLD)
        ITALIC -> StyleSpan(Typeface.ITALIC)
        STRIKE -> StrikethroughSpan()
    }

    private fun ranges(text: Spanned, start: Int, end: Int) =
        text.getSpans(start, end, Any::class.java).filter(::matches)
            .map { Triple(it, text.getSpanStart(it), text.getSpanEnd(it)) }

    /** Cierto si todo el tramo tiene el estilo. Con un cursor, si lo tiene la letra anterior. */
    fun covers(text: Spanned, start: Int, end: Int): Boolean {
        val from = if (start == end) start - 1 else start
        if (from < 0 || from >= end) return false
        var reached = from
        for ((_, a, b) in ranges(text, from, end).sortedBy { it.second }) {
            if (a > reached) return false
            reached = maxOf(reached, b)
        }
        return reached >= end
    }

    /** Une el tramo con los vecinos del mismo estilo para no acumular marcas. */
    fun apply(text: Spannable, start: Int, end: Int) {
        if (start >= end) return
        var from = start
        var to = end
        for ((span, a, b) in ranges(text, (start - 1).coerceAtLeast(0), (end + 1).coerceAtMost(text.length))) {
            if (b < start || a > end) continue
            from = minOf(from, a)
            to = maxOf(to, b)
            text.removeSpan(span)
        }
        text.setSpan(create(), from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** Quita el estilo solo del tramo: lo que queda a los lados lo conserva. */
    fun clear(text: Spannable, start: Int, end: Int) {
        for ((span, a, b) in ranges(text, start, end)) {
            if (b <= start || a >= end) continue
            text.removeSpan(span)
            if (a < start) text.setSpan(create(), a, start, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (b > end) text.setSpan(create(), end, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
}

/** Aplica a lo que se escribe los estilos activados sin texto seleccionado. */
class TypingStyles(private val onChange: () -> Unit) : TextWatcher {

    private val forced = HashMap<TextStyle, Boolean>()
    private var before: CharSequence = ""
    private var from = 0
    private var to = 0
    /** Escribir también mueve el cursor; ese movimiento no cuenta. */
    private var changing = false

    fun toggle(style: TextStyle, text: Spanned, cursor: Int) {
        forced[style] = !isActive(style, text, cursor, cursor)
        onChange()
    }

    fun isActive(style: TextStyle, text: Spanned, start: Int, end: Int): Boolean =
        if (start == end) forced[style] ?: style.covers(text, start, end) else style.covers(text, start, end)

    /** Al mover el cursor se olvida lo activado: manda el texto que lo rodea. */
    fun forget() {
        if (changing) return
        forced.clear()
        onChange()
    }

    override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
        changing = true
        before = s.subSequence(start, start + count).toString()
    }

    override fun onTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
        // El teclado reenvía la palabra entera: solo cuenta lo que ha crecido.
        var same = 0
        while (same < before.length && same < after && before[same] == s[start + same]) same++
        from = start + same
        to = start + after
    }

    override fun afterTextChanged(s: Editable) {
        changing = false
        if (from >= to || to > s.length) return
        for (style in TextStyle.entries) {
            val active = forced[style] ?: style.covers(s, from, from)
            if (active) style.apply(s, from, to) else if (forced[style] == false) style.clear(s, from, to)
        }
    }
}

/** Convierte en viñetas las líneas seleccionadas, o quita las que ya tienen. */
object Bullets {
    const val MARK = "• "

    fun toggle(text: Editable, start: Int, end: Int) {
        val lines = ArrayList<Int>()
        var line = text.lastIndexOf('\n', start - 1) + 1
        while (true) {
            lines += line
            val next = text.indexOf('\n', line)
            if (next < 0 || next >= end) break
            line = next + 1
        }
        val remove = lines.all { text.startsWith(MARK, it) }
        for (position in lines.asReversed()) {
            if (remove) text.delete(position, position + MARK.length)
            else if (!text.startsWith(MARK, position)) text.insert(position, MARK)
        }
    }
}
