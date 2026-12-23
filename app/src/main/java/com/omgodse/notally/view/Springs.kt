package com.omgodse.notally.view

import com.omgodse.notally.miscellaneous.pressable
import android.animation.ValueAnimator
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.omgodse.notally.R

/**
 * Resortes de la app, descritos como en iOS: respuesta en segundos y amortiguación.
 * Conservan la velocidad del dedo y se pueden interrumpir a mitad de camino.
 */
object Springs {

    class Spec(response: Float, val damping: Float) {
        val stiffness: Float = (2.0 * Math.PI / response).let { (it * it).toFloat() }
    }

    val open = Spec(0.42f, 0.88f)
    val reorder = Spec(0.38f, 0.86f)
    val swipe = Spec(0.35f, 0.82f)
    val pop = Spec(0.30f, 0.60f)
    val sheet = Spec(0.38f, 0.90f)
    val press = Spec(0.28f, 0.75f)

    /** Falso si la persona desactivó las animaciones en su sistema: los cambios son inmediatos. */
    fun enabled(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ValueAnimator.areAnimatorsEnabled()
        else Settings.Global.getFloat(context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f

    /** Lleva una propiedad a su destino. Si ya iba hacia otro sitio, cambia de rumbo sin saltos. */
    fun to(
        view: View, property: DynamicAnimation.ViewProperty, target: Float, spec: Spec,
        velocity: Float? = null, onEnd: (() -> Unit)? = null
    ) {
        val animations = running(view)
        if (!enabled(view.context)) {
            animations.remove(property)?.cancel()
            property.setValue(view, target)
            onEnd?.invoke()
            return
        }
        val animation = animations.getOrPut(property) { SpringAnimation(view, property) }
        animation.spring = SpringForce(target).setStiffness(spec.stiffness).setDampingRatio(spec.damping)
        listeners(view).remove(property)?.let(animation::removeEndListener)
        if (onEnd != null) {
            val listener = object : DynamicAnimation.OnAnimationEndListener {
                override fun onAnimationEnd(
                    a: DynamicAnimation<out DynamicAnimation<*>>?, canceled: Boolean, value: Float, velocity: Float
                ) {
                    animation.removeEndListener(this)
                    listeners(view).remove(property)
                    if (!canceled) onEnd()
                }
            }
            listeners(view)[property] = listener
            animation.addEndListener(listener)
        }
        if (velocity != null) animation.setStartVelocity(velocity)
        animation.start()
    }

    /** Detiene los resortes de la vista sin ejecutar su final. */
    fun stop(view: View) {
        running(view).values.toList().forEach { it.cancel() }
        listeners(view).clear()
    }

    /** Resorte sobre un valor propio, para transiciones que mueven varias cosas a la vez. */
    class Value(private val context: Context, spec: Spec, initial: Float, unit: Float, private val onChange: (Float) -> Unit) {
        var value = initial
            private set
        private var onEnd: (() -> Unit)? = null
        private val animation = SpringAnimation(this, object : FloatPropertyCompat<Value>("value") {
            override fun getValue(target: Value) = target.value
            override fun setValue(target: Value, value: Float) = target.set(value)
        }).apply {
            spring = SpringForce(initial).setStiffness(spec.stiffness).setDampingRatio(spec.damping)
            minimumVisibleChange = unit
            addEndListener { _, canceled, _, _ ->
                if (!canceled) onEnd?.also { onEnd = null }?.invoke()
            }
        }
        val isRunning get() = animation.isRunning

        private fun set(new: Float) { value = new; onChange(new) }

        fun snapTo(new: Float) {
            onEnd = null
            animation.cancel()
            set(new)
        }

        fun to(target: Float, velocity: Float? = null, onEnd: (() -> Unit)? = null) {
            this.onEnd = onEnd
            if (!enabled(context) || (value == target && !animation.isRunning)) {
                animation.cancel()
                set(target)
                this.onEnd = null
                onEnd?.invoke()
                return
            }
            if (velocity != null) animation.setStartVelocity(velocity)
            animation.animateToFinalPosition(target)
        }
    }

    /** Los botones se encogen un 4 % al pulsarlos y vibran al soltar. */
    fun pressable(view: View, haptic: Boolean = true) {
        view.setOnTouchListener { target, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> scale(target, 0.96f)
                MotionEvent.ACTION_UP -> {
                    scale(target, 1f)
                    if (haptic && target.isEnabled) tick(target)
                }
                MotionEvent.ACTION_CANCEL -> scale(target, 1f)
            }
            false
        }
    }

    private fun scale(view: View, value: Float) {
        to(view, DynamicAnimation.SCALE_X, value, press)
        to(view, DynamicAnimation.SCALE_Y, value, press)
    }

    /** Latido de una casilla o un icono al cambiar de estado. */
    fun pop(view: View) {
        if (!enabled(view.context)) return
        // Un resorte en marcha recuerda su propio valor e ignoraría el nuevo punto de partida.
        running(view)[DynamicAnimation.SCALE_X]?.cancel()
        running(view)[DynamicAnimation.SCALE_Y]?.cancel()
        view.scaleX = 0.6f
        view.scaleY = 0.6f
        to(view, DynamicAnimation.SCALE_X, 1f, pop)
        to(view, DynamicAnimation.SCALE_Y, 1f, pop)
    }

    fun tick(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    /** Confirmación más marcada: umbral de un gesto o tarea completada. */
    fun confirm(view: View) {
        view.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM
            else HapticFeedbackConstants.CONTEXT_CLICK)
    }

    @Suppress("UNCHECKED_CAST")
    private fun running(view: View): HashMap<DynamicAnimation.ViewProperty, SpringAnimation> =
        view.getTag(R.id.notas_springs) as? HashMap<DynamicAnimation.ViewProperty, SpringAnimation>
            ?: HashMap<DynamicAnimation.ViewProperty, SpringAnimation>().also { view.setTag(R.id.notas_springs, it) }

    @Suppress("UNCHECKED_CAST")
    private fun listeners(view: View): HashMap<DynamicAnimation.ViewProperty, DynamicAnimation.OnAnimationEndListener> =
        view.getTag(R.id.notas_spring_ends) as? HashMap<DynamicAnimation.ViewProperty, DynamicAnimation.OnAnimationEndListener>
            ?: HashMap<DynamicAnimation.ViewProperty, DynamicAnimation.OnAnimationEndListener>()
                .also { view.setTag(R.id.notas_spring_ends, it) }
}
