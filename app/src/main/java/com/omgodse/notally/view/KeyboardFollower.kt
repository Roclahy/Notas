package com.omgodse.notally.view

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.max

/**
 * Hace que unas vistas ancladas abajo acompañen al teclado fotograma a fotograma. El diseño ya
 * coloca su posición final; aquí solo se compensa la distancia que al teclado le falta recorrer.
 */
object KeyboardFollower {

    fun install(root: View, vararg views: View) {
        var settled = 0
        ViewCompat.setWindowInsetsAnimationCallback(root,
            object : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
                override fun onStart(
                    animation: WindowInsetsAnimationCompat, bounds: WindowInsetsAnimationCompat.BoundsCompat
                ): WindowInsetsAnimationCompat.BoundsCompat {
                    settled = ViewCompat.getRootWindowInsets(root)?.let(::bottom) ?: 0
                    return bounds
                }

                override fun onProgress(
                    insets: WindowInsetsCompat, running: MutableList<WindowInsetsAnimationCompat>
                ): WindowInsetsCompat {
                    val offset = (settled - bottom(insets)).toFloat()
                    views.forEach { it.translationY = offset }
                    return insets
                }

                override fun onEnd(animation: WindowInsetsAnimationCompat) {
                    views.forEach { it.translationY = 0f }
                }
            })
    }

    private fun bottom(insets: WindowInsetsCompat) = max(
        insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom,
        insets.getInsets(WindowInsetsCompat.Type.ime()).bottom)
}
