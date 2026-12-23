package com.omgodse.notally.view

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import androidx.dynamicanimation.animation.DynamicAnimation
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.omgodse.notally.R
import com.omgodse.notally.miscellaneous.dp
import com.omgodse.notally.miscellaneous.ink
import com.omgodse.notally.miscellaneous.mutedInk
import com.omgodse.notally.miscellaneous.rounded

/** Hoja inferior de la app: asa, título opcional y contenido en bloques. Sube con resorte. */
class Sheet(context: Context, title: CharSequence? = null) : BottomSheetDialog(context) {

    val content = LinearLayout(getContext()).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), 0, dp(16), dp(20))
    }

    init {
        val ctx = getContext()
        val column = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        column.addView(FrameLayout(ctx).apply {
            addView(View(ctx).apply {
                background = ctx.rounded(ctx.mutedInk, dp(3f))
                alpha = 0.45f
            }, FrameLayout.LayoutParams(dp(36), dp(5), Gravity.CENTER))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }, LinearLayout.LayoutParams(-1, dp(22)))
        if (title != null) column.addView(TextView(ctx).apply {
            text = title
            textSize = 20f
            setTextColor(ctx.ink)
            typeface = android.graphics.Typeface.create(
                ResourcesCompat.getFont(ctx, R.font.notas_sans), android.graphics.Typeface.BOLD)
            setPadding(dp(20), dp(4), dp(20), 0)
        })
        column.addView(content)
        setContentView(NestedScrollView(ctx).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(column, ViewGroup.LayoutParams(-1, -2))
        })
        dismissWithAnimation = true
        behavior.skipCollapsed = true
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        // El fondo llega hasta el borde; el contenido respeta la barra de navegación.
        ViewCompat.setOnApplyWindowInsetsListener(content) { view, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            view.setPadding(dp(16), 0, dp(16), dp(20) + bottom)
            insets
        }
        setOnShowListener { rise() }
    }

    private fun rise() {
        val sheet = findViewById<View>(com.google.android.material.R.id.design_bottom_sheet) ?: return
        window?.setWindowAnimations(R.style.NotasSheetAnimation)
        if (!Springs.enabled(context) || sheet.height == 0) return
        sheet.translationY = sheet.height.toFloat()
        Springs.to(sheet, DynamicAnimation.TRANSLATION_Y, 0f, Springs.sheet)
    }

    /** Fila que cierra la hoja y después actúa. */
    fun closing(action: () -> Unit): () -> Unit = { dismiss(); action() }

    fun View.dp(value: Int) = context.dp(value)
    private fun dp(value: Int) = context.dp(value)
    private fun dp(value: Float) = context.dp(value)
}
