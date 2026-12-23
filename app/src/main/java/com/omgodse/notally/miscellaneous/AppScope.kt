package com.omgodse.notally.miscellaneous

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Trabajo que debe terminar aunque se cierre la pantalla que lo inició,
 * como guardar una nota al salir del editor.
 */
object AppScope : CoroutineScope {
    override val coroutineContext = SupervisorJob() + Dispatchers.Main.immediate
}
