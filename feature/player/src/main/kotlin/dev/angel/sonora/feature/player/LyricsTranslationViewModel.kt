package dev.angel.sonora.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.Lyrics
import dev.angel.sonora.core.domain.model.TranslationResult
import dev.angel.sonora.core.domain.repository.LyricsTranslator
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

/** La traducción que se ve debajo de cada línea de la letra. */
sealed interface TranslationUi {
    data object Off : TranslationUi

    data object Working : TranslationUi

    /** [lines]: una por línea de la letra (sincronizada o de texto), en su orden. */
    data class Ready(val lines: List<String?>) : TranslationUi

    data object SameLanguage : TranslationUi

    data class Failed(val reason: TranslationResult.Reason) : TranslationUi
}

/**
 * "Traducir" en la letra: encendido o apagado mientras el reproductor está abierto; con él encendido, cada canción
 * nueva se traduce sola.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LyricsTranslationViewModel @Inject constructor(private val translator: LyricsTranslator) : ViewModel(screenScope()) {

    private val enabled = MutableStateFlow(false)
    private val lyrics = MutableStateFlow<Lyrics?>(null)

    val state: StateFlow<TranslationUi> = combine(enabled, lyrics) { on, shown -> shown.takeIf { on } }
        .flatMapLatest { shown ->
            if (shown == null) {
                flowOf<TranslationUi>(TranslationUi.Off)
            } else {
                flow<TranslationUi> {
                    emit(TranslationUi.Working)
                    emit(
                        when (val result = translator.translate(linesOf(shown))) {
                            is TranslationResult.Done -> TranslationUi.Ready(result.lines)
                            TranslationResult.SameLanguage -> TranslationUi.SameLanguage
                            is TranslationResult.Failed -> TranslationUi.Failed(result.reason)
                        },
                    )
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), TranslationUi.Off)

    /** La letra que se está viendo (null mientras carga o si no hay). */
    fun show(shown: Lyrics?) {
        lyrics.value = shown
    }

    fun toggle() {
        enabled.value = !enabled.value
    }

    internal companion object {
        const val STOP_TIMEOUT_MS = 5_000L

        /** Las líneas tal como se muestran: las sincronizadas o los renglones del texto. */
        fun linesOf(lyrics: Lyrics): List<String> = if (lyrics.isSynced) lyrics.synced.map { it.text } else lyrics.plain.orEmpty().lines()
    }
}
