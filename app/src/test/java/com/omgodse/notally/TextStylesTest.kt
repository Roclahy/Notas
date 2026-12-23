package com.omgodse.notally

import android.text.SpannableStringBuilder
import com.omgodse.notally.miscellaneous.Bullets
import com.omgodse.notally.miscellaneous.TextStyle
import com.omgodse.notally.miscellaneous.TypingStyles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TextStylesTest {

    private fun ranges(text: SpannableStringBuilder, style: TextStyle) =
        text.getSpans(0, text.length, Any::class.java).filter(style::matches)
            .map { text.getSpanStart(it) to text.getSpanEnd(it) }.sortedBy { it.first }

    @Test fun clearingTheMiddleKeepsBothSides() {
        val text = SpannableStringBuilder("uno dos tres")
        TextStyle.BOLD.apply(text, 0, 12)
        TextStyle.BOLD.clear(text, 4, 7)
        assertEquals(listOf(0 to 4, 7 to 12), ranges(text, TextStyle.BOLD))
        assertFalse(TextStyle.BOLD.covers(text, 0, 12))
        TextStyle.BOLD.apply(text, 4, 7)
        assertEquals(listOf(0 to 12), ranges(text, TextStyle.BOLD))
    }

    @Test fun stylesDoNotMix() {
        val text = SpannableStringBuilder("texto")
        TextStyle.ITALIC.apply(text, 0, 5)
        assertFalse(TextStyle.BOLD.covers(text, 0, 5))
        TextStyle.BOLD.clear(text, 0, 5)
        assertTrue(TextStyle.ITALIC.covers(text, 0, 5))
    }

    /** El teclado reemplaza la palabra entera con cada letra: el estilo solo cae en lo nuevo. */
    @Test fun typingStyleSurvivesKeyboardComposition() {
        val text = SpannableStringBuilder("hola ")
        val typing = TypingStyles {}
        text.setSpan(typing, 0, text.length, android.text.Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        typing.toggle(TextStyle.BOLD, text, 5)
        text.insert(5, "m")
        typing.forget() // el cursor avanza
        text.replace(5, 6, "mu")
        typing.forget()
        text.replace(5, 7, "mun")
        assertEquals(listOf(5 to 8), ranges(text, TextStyle.BOLD))
        typing.toggle(TextStyle.BOLD, text, 8)
        text.insert(8, "do")
        assertEquals(listOf(5 to 8), ranges(text, TextStyle.BOLD))
    }

    @Test fun bulletsToggleOnEveryLine() {
        val text = SpannableStringBuilder("uno\ndos\ntres")
        Bullets.toggle(text, 0, 5)
        assertEquals("• uno\n• dos\ntres", text.toString())
        Bullets.toggle(text, 0, 10)
        assertEquals("uno\ndos\ntres", text.toString())
        val empty = SpannableStringBuilder("")
        Bullets.toggle(empty, 0, 0)
        assertEquals("• ", empty.toString())
    }
}
