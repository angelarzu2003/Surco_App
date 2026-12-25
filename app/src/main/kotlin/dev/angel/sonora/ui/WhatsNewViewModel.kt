package dev.angel.sonora.ui

import android.content.Context
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.BuildConfig
import dev.angel.sonora.core.domain.diagnostics.screenScope
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Por dónde va lo nuevo: el mosaico de cambios ([ChangesMosaic]), sus páginas ([WhatsNewTour]) o el paseo por la app ([GuidedTour]). */
enum class TourPhase { OFF, CHANGES, PAGES, GUIDE }

/**
 * Cuándo sale lo nuevo: una sola vez por edición, al abrir la app recién instalada o actualizada (pedido del dueño, 22/12).
 * Primero el mosaico con los cambios y al cerrarlo, el recorrido (23/12). Desde Ajustes, cada uno por su lado.
 */
@HiltViewModel
class WhatsNewViewModel @Inject constructor(@ApplicationContext context: Context) : ViewModel(screenScope()) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _phase = MutableStateFlow(if (prefs.getString(KEY_SEEN, null) != EDITION) FIRST else TourPhase.OFF)
    val phase: StateFlow<TourPhase> = _phase.asStateFlow()

    /** Se volvió del paseo con Atrás: las páginas se abren en la última. */
    var backFromGuide = false
        private set

    init {
        // Se anota al salir, no al terminar: si algo fallara aquí, no volvería a salir en cada apertura.
        if (_phase.value != TourPhase.OFF) prefs.edit { putString(KEY_SEEN, EDITION) }
    }

    fun open() = show(TourPhase.PAGES)

    fun startGuide() = show(TourPhase.GUIDE)

    fun backToPages() = show(TourPhase.PAGES, fromGuide = true)

    fun done() = show(TourPhase.OFF)

    private fun show(phase: TourPhase, fromGuide: Boolean = false) {
        backFromGuide = fromGuide
        _phase.value = phase
    }

    private companion object {
        const val PREFS = "novedades"
        const val KEY_SEEN = "vista"

        /** Cambiarlo hace que se vuelva a mostrar (con las páginas nuevas) a quien actualice. */
        const val EDITION = "3.0-mosaico"

        /** Una versión compilada sin sus notas no tiene mosaico que enseñar. */
        val FIRST = if (BuildConfig.HAS_NOTES) TourPhase.CHANGES else TourPhase.PAGES
    }
}
