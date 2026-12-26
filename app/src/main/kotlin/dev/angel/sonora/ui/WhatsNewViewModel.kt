package dev.angel.sonora.ui

import android.content.Context
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.BuildConfig
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Por dónde va lo nuevo: el mosaico de cambios ([ChangesMosaic]), el recorrido ([WhatsNewTour]) o su paseo por la app ([GuidedTour]). */
enum class TourPhase { OFF, CHANGES, PAGES, GUIDE }

/**
 * Cuándo sale lo nuevo, una sola vez por edición: el mosaico con los cambios y, al cerrarlo, el recorrido solo para quien
 * acaba de instalar la app; quien actualiza ya la conoce (pedidos del dueño, 23 y 25/12). Desde Ajustes, cada uno por su lado.
 */
@HiltViewModel
class WhatsNewViewModel @Inject constructor(@ApplicationContext context: Context, settings: SettingsRepository) :
    ViewModel(screenScope()) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val unseen = prefs.getString(KEY_SEEN, null) != EDITION

    /** Una versión compilada sin sus notas no tiene mosaico que enseñar. */
    private val _phase = MutableStateFlow(if (unseen && BuildConfig.HAS_NOTES) TourPhase.CHANGES else TourPhase.OFF)
    val phase: StateFlow<TourPhase> = _phase.asStateFlow()

    /** Recién instalada o con los datos borrados: no ha contestado lo de la primera vez, que sale después de esto ([FirstRun]). */
    private var newcomer = false

    /** Se volvió del paseo con Atrás: las páginas se abren en la última. */
    var backFromGuide = false
        private set

    init {
        if (unseen) {
            // Se anota al salir, no al terminar: si algo fallara aquí, no volvería a salir en cada apertura.
            prefs.edit { putString(KEY_SEEN, EDITION) }
            viewModelScope.launch {
                newcomer = !settings.settings.first().restoreOffered
                if (newcomer && !BuildConfig.HAS_NOTES) open()
            }
        }
    }

    /** Se cerró el mosaico que sale solo. */
    fun closeChanges() = if (newcomer) open() else done()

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

        /** Cambiarlo hace que el mosaico le vuelva a salir solo a quien actualice. */
        const val EDITION = "3.0-mosaico"
    }
}
