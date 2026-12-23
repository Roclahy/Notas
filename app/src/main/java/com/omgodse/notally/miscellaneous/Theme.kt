package com.omgodse.notally.miscellaneous

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import androidx.annotation.AttrRes
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.MaterialColors
import com.omgodse.notally.R

/** Único punto de acceso a los colores del tema activo desde código. */
fun Context.themeColor(@AttrRes attr: Int, fallback: Int = Color.MAGENTA): Int =
    MaterialColors.getColor(this, attr, fallback)

/** Dorado legible para texto e iconos. */
val Context.goldInk: Int get() = ContextCompat.getColor(this, R.color.NotasGoldInk)
val Context.goldFill: Int get() = ContextCompat.getColor(this, R.color.NotasGold)
val Context.mutedInk: Int get() = ContextCompat.getColor(this, R.color.NotasMuted)
val Context.dangerInk: Int get() = ContextCompat.getColor(this, R.color.NotasDanger)
val Context.ink: Int get() = themeColor(com.google.android.material.R.attr.colorOnSurface)
val Context.surface: Int get() = themeColor(com.google.android.material.R.attr.colorSurface)
val Context.separator: Int get() = themeColor(R.attr.notasSeparator)

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dp(value: Float): Float = value * resources.displayMetrics.density
fun View.dp(value: Int): Int = context.dp(value)
fun View.dp(value: Float): Float = context.dp(value)

/** Respuesta táctil común: un velo tenue del color del texto, sobre el fondo indicado. */
fun Context.pressable(content: Drawable? = null, radius: Float = 0f): Drawable {
    val mask = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = radius }
    return RippleDrawable(
        ColorStateList.valueOf(ColorUtils.setAlphaComponent(ink, 0x1F)), content, mask
    )
}

fun Context.rounded(color: Int, radius: Float): GradientDrawable =
    GradientDrawable().apply { setColor(color); cornerRadius = radius }

val transparent: Drawable get() = ColorDrawable(Color.TRANSPARENT)

/** Tipografía de la app en negrita, para textos creados desde código. */
val Context.boldFont: android.graphics.Typeface get() = android.graphics.Typeface.create(
    androidx.core.content.res.ResourcesCompat.getFont(this, R.font.notas_sans), android.graphics.Typeface.BOLD)
val Context.regularFont: android.graphics.Typeface? get() =
    androidx.core.content.res.ResourcesCompat.getFont(this, R.font.notas_sans)
