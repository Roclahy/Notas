package com.omgodse.notally.recyclerview

import android.view.View
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import com.omgodse.notally.view.Springs

/**
 * Las filas se deslizan con resorte para ocupar o dejar hueco. Si una animación llega mientras
 * otra sigue en curso, continúa desde donde está la fila en lugar de saltar.
 */
class SpringItemAnimator : SimpleItemAnimator() {

    private val removing = HashSet<RecyclerView.ViewHolder>()
    private val adding = HashSet<RecyclerView.ViewHolder>()
    private val moving = HashSet<RecyclerView.ViewHolder>()
    private val pendingRemovals = ArrayList<RecyclerView.ViewHolder>()
    private val pendingAdditions = ArrayList<RecyclerView.ViewHolder>()
    private val pendingMoves = ArrayList<RecyclerView.ViewHolder>()

    init {
        supportsChangeAnimations = false
    }

    override fun animateRemove(holder: RecyclerView.ViewHolder): Boolean {
        settle(holder)
        pendingRemovals += holder
        return true
    }

    override fun animateAdd(holder: RecyclerView.ViewHolder): Boolean {
        settle(holder)
        holder.itemView.alpha = 0f
        holder.itemView.scaleX = 0.96f
        holder.itemView.scaleY = 0.96f
        pendingAdditions += holder
        return true
    }

    override fun animateMove(holder: RecyclerView.ViewHolder, fromX: Int, fromY: Int, toX: Int, toY: Int): Boolean {
        val view = holder.itemView
        val appearing = holder in adding || holder in pendingAdditions
        settle(holder)
        if (appearing) {
            // Su aparición se da por terminada; el desplazamiento sigue desde donde está.
            view.alpha = 1f
            view.scaleX = 1f
            view.scaleY = 1f
        }
        val dx = fromX + view.translationX - toX
        val dy = fromY + view.translationY - toY
        if (dx == 0f && dy == 0f) {
            restore(view)
            dispatchMoveFinished(holder)
            return false
        }
        view.translationX = dx
        view.translationY = dy
        pendingMoves += holder
        return true
    }

    override fun animateChange(
        old: RecyclerView.ViewHolder, new: RecyclerView.ViewHolder?, fromX: Int, fromY: Int, toX: Int, toY: Int
    ): Boolean {
        if (old === new) return animateMove(old, fromX, fromY, toX, toY)
        dispatchChangeFinished(old, true)
        if (new != null) dispatchChangeFinished(new, false)
        return false
    }

    override fun runPendingAnimations() {
        for (holder in pendingRemovals.drain()) {
            removing += holder
            dispatchRemoveStarting(holder)
            Springs.to(holder.itemView, DynamicAnimation.ALPHA, 0f, Springs.swipe) {
                restore(holder.itemView)
                if (removing.remove(holder)) dispatchRemoveFinished(holder)
                finishIfIdle()
            }
        }
        for (holder in pendingMoves.drain()) {
            moving += holder
            dispatchMoveStarting(holder)
            var left = 2
            val end = {
                if (--left == 0) {
                    if (moving.remove(holder)) dispatchMoveFinished(holder)
                    finishIfIdle()
                }
            }
            Springs.to(holder.itemView, DynamicAnimation.TRANSLATION_X, 0f, Springs.reorder, onEnd = end)
            Springs.to(holder.itemView, DynamicAnimation.TRANSLATION_Y, 0f, Springs.reorder, onEnd = end)
        }
        for (holder in pendingAdditions.drain()) {
            adding += holder
            dispatchAddStarting(holder)
            Springs.to(holder.itemView, DynamicAnimation.SCALE_X, 1f, Springs.reorder)
            Springs.to(holder.itemView, DynamicAnimation.SCALE_Y, 1f, Springs.reorder)
            Springs.to(holder.itemView, DynamicAnimation.ALPHA, 1f, Springs.reorder) {
                if (adding.remove(holder)) dispatchAddFinished(holder)
                finishIfIdle()
            }
        }
        finishIfIdle()
    }

    private fun <T> ArrayList<T>.drain(): List<T> = toList().also { clear() }

    private fun restore(view: View) {
        Springs.stop(view)
        view.translationX = 0f
        view.translationY = 0f
        view.scaleX = 1f
        view.scaleY = 1f
        view.alpha = 1f
    }

    override fun endAnimation(item: RecyclerView.ViewHolder) {
        settle(item) { restore(item.itemView) }
        finishIfIdle()
    }

    /**
     * Cierra lo que la fila tuviera pendiente y avisa una vez por cada animación recibida:
     * si falta un aviso, RecyclerView no vuelve a reciclar la fila. No la mueve de donde está.
     */
    private fun settle(item: RecyclerView.ViewHolder, beforeNotifying: () -> Unit = {}) {
        Springs.stop(item.itemView)
        val removal = pendingRemovals.remove(item) or removing.remove(item)
        val addition = pendingAdditions.remove(item) or adding.remove(item)
        val move = pendingMoves.remove(item) or moving.remove(item)
        beforeNotifying()
        if (removal) dispatchRemoveFinished(item)
        if (addition) dispatchAddFinished(item)
        if (move) dispatchMoveFinished(item)
    }

    override fun endAnimations() {
        (pendingRemovals + removing + pendingAdditions + adding + pendingMoves + moving).toSet().forEach(::endAnimation)
        dispatchAnimationsFinished()
    }

    override fun isRunning() =
        pendingRemovals.isNotEmpty() || pendingAdditions.isNotEmpty() || pendingMoves.isNotEmpty() ||
            removing.isNotEmpty() || adding.isNotEmpty() || moving.isNotEmpty()

    private fun finishIfIdle() {
        if (!isRunning) dispatchAnimationsFinished()
    }
}
