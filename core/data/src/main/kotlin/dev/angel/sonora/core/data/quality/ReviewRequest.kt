package dev.angel.sonora.core.data.quality

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Qué se pidió de la búsqueda de "Mejorar calidad". Se guarda aparte de su trabajo de Android porque varias marcas cierran la
 * app a la fuerza al quitarla de Recientes, y con eso Android lo borra: al volver, la pantalla decía "En pausa" sin que nadie
 * la hubiera pausado y había que tocar "Seguir" cada vez (26/12).
 */
@Singleton
class ReviewRequest @Inject constructor(@ApplicationContext private val context: Context) {
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    /** Se pidió buscar y todavía no termina ni se ha pausado. */
    val unfinished: Boolean get() = prefs.getBoolean(KEY_UNFINISHED, false)

    /** La pausó el usuario: solo sigue si la vuelve a pedir. */
    val paused: Boolean get() = prefs.getBoolean(KEY_PAUSED, false)

    fun start() = save(unfinished = true, paused = false)

    fun finish() = save(unfinished = false, paused)

    fun pause() = save(unfinished = false, paused = true)

    private fun save(unfinished: Boolean, paused: Boolean) = prefs.edit {
        putBoolean(KEY_UNFINISHED, unfinished)
        putBoolean(KEY_PAUSED, paused)
    }

    private companion object {
        const val PREFS = "mejorar_calidad"
        const val KEY_UNFINISHED = "sin_terminar"
        const val KEY_PAUSED = "pausada"
    }
}
