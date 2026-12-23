package com.omgodse.notally.view

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.isVisible
import com.omgodse.notally.R
import com.omgodse.notally.miscellaneous.dangerInk
import com.omgodse.notally.miscellaneous.dp
import com.omgodse.notally.miscellaneous.goldInk
import com.omgodse.notally.miscellaneous.ink
import com.omgodse.notally.miscellaneous.mutedInk
import com.omgodse.notally.miscellaneous.pressable
import com.omgodse.notally.miscellaneous.separator
import com.omgodse.notally.miscellaneous.surface

/**
 * Bloque redondeado de filas, como los de Ajustes en iOS. Lo comparten Carpetas, Ajustes,
 * Google Drive y el menú de la nota. Los separadores empiezan tras el icono.
 */
class RowGroup @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    LinearLayout(context, attrs) {

    private val line = Paint().apply { color = context.separator }

    init {
        orientation = VERTICAL
        setBackgroundColor(context.surface)
        setWillNotDraw(false)
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, dp(18f))
        }
        clipToOutline = true
    }

    /** El recorte por contorno solo existe en pantalla: al dibujar en una imagen se hace a mano. */
    override fun draw(canvas: Canvas) {
        if (canvas.isHardwareAccelerated) {
            super.draw(canvas)
            return
        }
        val save = canvas.save()
        canvas.clipPath(android.graphics.Path().apply {
            addRoundRect(0f, 0f, width.toFloat(), height.toFloat(), dp(18f), dp(18f), android.graphics.Path.Direction.CW)
        })
        super.draw(canvas)
        canvas.restoreToCount(save)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val visible = (0 until childCount).map(::getChildAt).filter { it.isVisible }
        val thickness = dp(0.5f).coerceAtLeast(1f)
        visible.dropLast(1).forEachIndexed { index, _ ->
            val next = visible[index + 1]
            val inset = (next as? Row)?.separatorInset ?: dp(16)
            val y = next.top.toFloat()
            canvas.drawRect(inset.toFloat(), y - thickness, width.toFloat(), y, line)
        }
    }

    fun row(
        title: CharSequence, icon: Int = 0, subtitle: CharSequence? = null, value: CharSequence? = null,
        chevron: Boolean = false, danger: Boolean = false, onClick: (() -> Unit)? = null
    ): Row {
        val row = Row(context, title, icon, subtitle, value, chevron, danger)
        if (onClick != null) {
            row.background = context.pressable()
            row.setOnClickListener { onClick() }
        }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        return row
    }

    fun row(
        title: Int, icon: Int = 0, subtitle: CharSequence? = null, value: CharSequence? = null,
        chevron: Boolean = false, danger: Boolean = false, onClick: (() -> Unit)? = null
    ) = row(context.getString(title), icon, subtitle, value, chevron, danger, onClick)

    /** Toda la fila acciona el interruptor, y el lector de pantalla la anuncia como tal. */
    fun switch(title: Int, icon: Int, checked: Boolean, subtitle: CharSequence? = null,
               onChange: (Boolean) -> Unit): Row {
        val row = row(title, icon, subtitle)
        val toggle = SwitchCompat(context).apply {
            isChecked = checked
            isClickable = false
            isFocusable = false
            isDuplicateParentStateEnabled = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        row.addView(toggle, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(12)
        })
        row.toggle = toggle
        row.background = context.pressable()
        row.setOnClickListener {
            toggle.isChecked = !toggle.isChecked
            Springs.tick(row)
            onChange(toggle.isChecked)
        }
        return row
    }

    @SuppressLint("ViewConstructor")
    class Row(
        context: Context, title: CharSequence, icon: Int, subtitle: CharSequence?, value: CharSequence?,
        chevron: Boolean, danger: Boolean
    ) : LinearLayout(context) {

        val separatorInset = dp(if (icon != 0) 52 else 16)
        internal var toggle: SwitchCompat? = null
        private val font = ResourcesCompat.getFont(context, R.font.notas_sans)

        private val titleView = text(16f, if (danger) context.dangerInk else context.ink).apply {
            id = R.id.notas_row_title
            text = title
        }
        private val subtitleView = text(13f, context.mutedInk).apply { id = R.id.notas_row_subtitle }
        private val valueView = text(15f, context.mutedInk).apply {
            id = R.id.notas_row_value
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.END
        }

        var subtitle: CharSequence?
            get() = subtitleView.text
            set(new) { subtitleView.text = new; subtitleView.isVisible = !new.isNullOrEmpty() }

        var value: CharSequence?
            get() = valueView.text
            set(new) { valueView.text = new; valueView.isVisible = !new.isNullOrEmpty() }

        var checked: Boolean
            get() = toggle?.isChecked == true
            set(new) { toggle?.isChecked = new }

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(50)
            setPaddingRelative(dp(16), dp(7), dp(14), dp(7))
            if (icon != 0) addView(ImageView(context).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(if (danger) context.dangerInk else context.goldInk)
            }, LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(14) })
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                addView(titleView)
                addView(subtitleView)
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(valueView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(12)
            })
            valueView.maxWidth = dp(170)
            if (chevron) addView(ImageView(context).apply {
                setImageResource(R.drawable.next)
                imageTintList = ColorStateList.valueOf(context.mutedInk)
                alpha = 0.7f
            }, LayoutParams(dp(18), dp(18)).apply { marginStart = dp(4) })
            this.subtitle = subtitle
            this.value = value
        }

        /** Botón de icono al final de la fila, con zona táctil de 44 dp. */
        fun action(icon: Int, description: CharSequence, onClick: () -> Unit): ImageView {
            val button = ImageView(context).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(context.mutedInk)
                contentDescription = description
                setPadding(dp(11), dp(11), dp(11), dp(11))
                background = context.pressable(radius = dp(22f))
                setOnClickListener { onClick() }
            }
            addView(button, LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(-8) })
            return button
        }

        private fun text(size: Float, color: Int) = TextView(context).apply {
            textSize = size
            setTextColor(color)
            typeface = font
            includeFontPadding = false
            setLineSpacing(0f, 1.1f)
        }

        override fun onInitializeAccessibilityNodeInfo(info: android.view.accessibility.AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            toggle?.let {
                info.className = "android.widget.Switch"
                info.isCheckable = true
                info.isChecked = it.isChecked
            }
        }
    }

    companion object {
        /** Título de sección entre bloques. */
        fun header(context: Context, title: Int): TextView = TextView(context).apply {
            setText(title)
            textSize = 17f
            setTextColor(context.ink)
            typeface = android.graphics.Typeface.create(
                ResourcesCompat.getFont(context, R.font.notas_sans), android.graphics.Typeface.BOLD)
            if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
            setPaddingRelative(dp(4), dp(22), dp(4), dp(8))
        }

        fun ViewGroup.section(title: Int = 0): RowGroup {
            if (title != 0) addView(header(context, title))
            val group = RowGroup(context)
            addView(group, LinearLayout.LayoutParams(-1, -2).apply {
                if (title == 0) topMargin = context.dp(12)
            })
            return group
        }
    }
}
