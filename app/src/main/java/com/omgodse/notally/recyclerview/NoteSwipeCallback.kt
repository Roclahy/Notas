package com.omgodse.notally.recyclerview

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.omgodse.notally.R
import com.omgodse.notally.recyclerview.viewholder.BaseNoteVH
import com.omgodse.notally.room.BaseNote

/**
 * Gestos de la vista Lista al estilo iOS: deslizar a la derecha fija o desfija la nota
 * y a la izquierda la envía a Eliminados (con opción de deshacer en la pantalla).
 * Las notas con PIN no admiten gestos: sus acciones piden el PIN dentro de la nota.
 */
class NoteSwipeCallback(
    private val noteAt: (Int) -> BaseNote?,
    private val isLocked: (BaseNote) -> Boolean,
    private val enabled: () -> Boolean,
    private val onPin: (BaseNote) -> Unit,
    private val onDelete: (BaseNote) -> Unit
) : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var hapticSent = false

    override fun onMove(r: RecyclerView, v: RecyclerView.ViewHolder, t: RecyclerView.ViewHolder) = false

    override fun getSwipeDirs(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder): Int {
        if (!enabled() || viewHolder !is BaseNoteVH) return 0
        val note = noteAt(viewHolder.adapterPosition) ?: return 0
        return if (isLocked(note)) 0 else super.getSwipeDirs(recyclerView, viewHolder)
    }

    override fun getSwipeThreshold(viewHolder: RecyclerView.ViewHolder) = 0.35f

    override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
        val note = noteAt(viewHolder.adapterPosition) ?: return
        if (direction == ItemTouchHelper.RIGHT) onPin(note) else onDelete(note)
    }

    override fun onChildDraw(
        c: Canvas, recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder,
        dX: Float, dY: Float, actionState: Int, isCurrentlyActive: Boolean
    ) {
        val item = viewHolder.itemView
        if (dX != 0f && actionState == ItemTouchHelper.ACTION_STATE_SWIPE) {
            val context = recyclerView.context
            val pin = dX > 0
            val note = noteAt(viewHolder.adapterPosition)
            paint.color = if (pin) ContextCompat.getColor(context, R.color.NotasGold) else 0xFFFF453A.toInt()
            val radius = 18f * context.resources.displayMetrics.density
            if (pin) rect.set(item.left.toFloat(), item.top.toFloat(), item.left + dX, item.bottom.toFloat())
            else rect.set(item.right + dX, item.top.toFloat(), item.right.toFloat(), item.bottom.toFloat())
            c.drawRoundRect(rect, radius, radius, paint)
            val icon = ContextCompat.getDrawable(context,
                when {
                    !pin -> R.drawable.delete
                    note?.pinned == true -> R.drawable.unpin
                    else -> R.drawable.pin
                })?.mutate()
            if (icon != null) {
                val size = (24 * context.resources.displayMetrics.density).toInt()
                val pad = (20 * context.resources.displayMetrics.density).toInt()
                val cy = (item.top + item.bottom) / 2
                val left = if (pin) item.left + pad else item.right - pad - size
                if (Math.abs(dX) > pad + size) {
                    icon.setTint(if (pin) Color.BLACK else Color.WHITE)
                    icon.setBounds(left, cy - size / 2, left + size, cy + size / 2)
                    icon.draw(c)
                }
            }
            // Una vibración suave al pasar el umbral, como en iOS.
            val passed = Math.abs(dX) > item.width * 0.35f
            if (passed && !hapticSent && isCurrentlyActive) {
                hapticSent = true
                recyclerView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            } else if (!passed) hapticSent = false
        }
        super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
    }
}
