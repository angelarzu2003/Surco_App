package dev.angel.sonora.ui

import android.content.Context
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Cuándo sale el recorrido de lo nuevo ([WhatsNewTour]): una sola vez por edición, al abrir la app recién instalada o
 * actualizada (pedido del dueño, 22/12), y cuando se pide desde Ajustes.
 */
@HiltViewModel
class WhatsNewViewModel @Inject constructor(@ApplicationContext context: Context) : ViewModel() {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _show = MutableStateFlow(prefs.getString(KEY_SEEN, null) != EDITION)
    val show: StateFlow<Boolean> = _show.asStateFlow()

    init {
        // Se anota al salir, no al terminar: si algo fallara aquí, no volvería a salir en cada apertura.
        if (_show.value) prefs.edit { putString(KEY_SEEN, EDITION) }
    }

    fun open() {
        _show.value = true
    }

    fun done() {
        _show.value = false
    }

    private companion object {
        const val PREFS = "novedades"
        const val KEY_SEEN = "vista"

        /** Cambiarlo hace que se vuelva a mostrar (con las páginas nuevas) a quien actualice. */
        const val EDITION = "3.0-recorrido"
    }
}
