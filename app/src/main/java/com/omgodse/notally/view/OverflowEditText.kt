package com.omgodse.notally.view

import android.content.Context
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatEditText

/**
 * Implementation that fixes a bug in Lollipop where clicking on the overflow icon
 * in the custom text selection mode causes it to end.
 * For more information, see this -> https://issuetracker.google.com/issues/36937508
 */
class OverflowEditText(context: Context, attrs: AttributeSet) : AppCompatEditText(context, attrs) {

    var isActionModeOn = false

    /** Avisa al mover el cursor o la selección; la barra de formato refleja el estilo que hay ahí. */
    var onSelection: (() -> Unit)? = null

    override fun onSelectionChanged(start: Int, end: Int) {
        super.onSelectionChanged(start, end)
        // El constructor de TextView llama aquí antes de asignar los campos de esta clase.
        @Suppress("UNNECESSARY_SAFE_CALL") onSelection?.invoke()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        if (!isActionModeOn) {
            super.onWindowFocusChanged(hasWindowFocus)
        }
    }
}
