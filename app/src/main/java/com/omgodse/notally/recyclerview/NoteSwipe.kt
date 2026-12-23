package com.omgodse.notally.recyclerview

import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import androidx.core.view.isInvisible
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.recyclerview.widget.RecyclerView
import com.omgodse.notally.recyclerview.viewholder.NoteRowVH
import com.omgodse.notally.view.Springs
import kotlin.math.abs
import kotlin.math.sign

/**
 * Deslizar una fila: a la derecha la fija o desfija, a la izquierda la envía a Eliminados.
 * La fila sigue al dedo, vibra al pasar el umbral y rebota con resorte si se suelta antes.
 * Las notas con PIN no admiten gestos: sus acciones se hacen dentro de la nota.
 */
class NoteSwipe(
    private val recycler: RecyclerView,
    private val enabled: () -> Boolean,
    private val onPin: (id: Long) -> Unit,
    private val onDelete: (id: Long) -> Unit
) : RecyclerView.OnItemTouchListener {

    private val slop = ViewConfiguration.get(recycler.context).scaledTouchSlop
    private val flingVelocity = 1100f * recycler.resources.displayMetrics.density
    private var row: NoteRowVH? = null
    private var startX = 0f
    private var startY = 0f
    private var dragging = false
    private var armed = false
    private var tracker: VelocityTracker? = null

    override fun onInterceptTouchEvent(rv: RecyclerView, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                reset()
                if (!enabled()) return false
                val child = rv.findChildViewUnder(event.x, event.y) ?: return false
                row = (rv.getChildViewHolder(child) as? NoteRowVH)?.takeIf { !it.isLocked }
                startX = event.x
                startY = event.y
                tracker = VelocityTracker.obtain().apply { addMovement(event) }
            }
            MotionEvent.ACTION_MOVE -> {
                if (row == null) return false
                tracker?.addMovement(event)
                val dx = event.x - startX
                val dy = event.y - startY
                if (abs(dy) > slop && abs(dy) >= abs(dx)) reset()
                else if (abs(dx) > slop && abs(dx) > abs(dy) * 1.4f) {
                    dragging = true
                    startX += sign(dx) * slop // el arrastre empieza en cero, sin salto
                    rv.parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> reset()
        }
        return false
    }

    override fun onTouchEvent(rv: RecyclerView, event: MotionEvent) {
        val holder = row ?: return
        tracker?.addMovement(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> follow(holder, event.x - startX)
            MotionEvent.ACTION_UP -> {
                tracker?.computeCurrentVelocity(1000)
                release(holder, tracker?.xVelocity ?: 0f)
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                armed = false
                release(holder, 0f)
            }
        }
    }

    private fun threshold(holder: NoteRowVH) = holder.itemView.width * 0.32f

    private fun follow(holder: NoteRowVH, dx: Float) {
        val limit = threshold(holder)
        val over = abs(dx) - limit
        // Pasado el umbral la fila ofrece resistencia.
        place(holder, if (over > 0) sign(dx) * (limit + over * 0.55f) else dx)
        val passed = over > 0
        if (passed == armed) return
        armed = passed
        if (passed) Springs.confirm(holder.itemView) else Springs.tick(holder.itemView)
        val icon = if (dx > 0) holder.binding.PinIcon else holder.binding.DeleteIcon
        val scale = if (passed) 1.25f else 1f
        Springs.to(icon, DynamicAnimation.SCALE_X, scale, Springs.pop)
        Springs.to(icon, DynamicAnimation.SCALE_Y, scale, Springs.pop)
    }

    private fun place(holder: NoteRowVH, x: Float) {
        Springs.stop(holder.binding.Content)
        holder.binding.Content.translationX = x
        holder.binding.PinAction.isInvisible = x <= 0
        holder.binding.DeleteAction.isInvisible = x >= 0
    }

    private fun release(holder: NoteRowVH, velocity: Float) {
        val content = holder.binding.Content
        val x = content.translationX
        val flung = abs(velocity) > flingVelocity && sign(velocity) == sign(x) && abs(x) > threshold(holder) * 0.4f
        val act = (armed || flung) && x != 0f
        // La fila puede reciclarse antes de que el resorte acabe: se recuerda la nota, no su sitio.
        val note = holder.noteId
        reset()
        if (act && x < 0) {
            Springs.to(content, DynamicAnimation.TRANSLATION_X, -holder.itemView.width.toFloat(), Springs.swipe, velocity) {
                onDelete(note)
            }
        } else Springs.to(content, DynamicAnimation.TRANSLATION_X, 0f, Springs.swipe, velocity) {
            holder.binding.PinAction.isInvisible = true
            holder.binding.DeleteAction.isInvisible = true
            if (act) onPin(note)
        }
        listOf<View>(holder.binding.PinIcon, holder.binding.DeleteIcon).forEach {
            Springs.to(it, DynamicAnimation.SCALE_X, 1f, Springs.pop)
            Springs.to(it, DynamicAnimation.SCALE_Y, 1f, Springs.pop)
        }
    }

    private fun reset() {
        row = null
        dragging = false
        armed = false
        tracker?.recycle()
        tracker = null
    }

    override fun onRequestDisallowInterceptTouchEvent(disallow: Boolean) {
        if (disallow && !dragging) reset()
    }
}
