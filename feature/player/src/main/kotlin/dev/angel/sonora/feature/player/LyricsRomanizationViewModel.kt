package dev.angel.sonora.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.Lyrics
import dev.angel.sonora.core.domain.model.LyricsScript
import dev.angel.sonora.core.domain.model.TranslationResult
import dev.angel.sonora.core.domain.repository.LyricsRomanizer
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** "Ver cómo se pronuncia" (la letra en letras latinas); encendido, sigue con la siguiente canción. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LyricsRomanizationViewModel @Inject constructor(private val romanizer: LyricsRomanizer) : ViewModel(screenScope()) {

    private val enabled = MutableStateFlow(false)
    private val lyrics = MutableStateFlow<Lyrics?>(null)

    /** El botón solo sale si hay algo que romanizar. */
    val available: StateFlow<Boolean> = lyrics
        .map { shown -> shown != null && LyricsTranslationViewModel.linesOf(shown).any(LyricsScript::needsRomanization) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(LyricsTranslationViewModel.STOP_TIMEOUT_MS), false)

    val state: StateFlow<TranslationUi> = combine(enabled, lyrics) { on, shown -> shown.takeIf { on } }
        .flatMapLatest { shown ->
            if (shown == null) {
                flowOf<TranslationUi>(TranslationUi.Off)
            } else {
                flow<TranslationUi> {
                    emit(TranslationUi.Working)
                    emit(
                        when (val result = romanizer.romanize(LyricsTranslationViewModel.linesOf(shown))) {
                            is TranslationResult.Done -> TranslationUi.Ready(result.lines)
                            TranslationResult.SameLanguage -> TranslationUi.SameLanguage
                            is TranslationResult.Failed -> TranslationUi.Failed(result.reason)
                        },
                    )
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(LyricsTranslationViewModel.STOP_TIMEOUT_MS), TranslationUi.Off)

    fun show(shown: Lyrics?) {
        lyrics.value = shown
    }

    fun toggle() {
        enabled.value = !enabled.value
    }
}
