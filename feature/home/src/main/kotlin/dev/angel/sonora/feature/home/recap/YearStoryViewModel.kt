package dev.angel.sonora.feature.home.recap

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.Recap
import dev.angel.sonora.core.domain.model.RecapPeriod
import dev.angel.sonora.core.domain.repository.RecapRepository
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class YearStoryState(val year: Int, val loading: Boolean = true, val recap: Recap? = null)

/** "Tu año en Surco": el resumen del año, contado por páginas (ver [YearStoryRoute]). */
@HiltViewModel
class YearStoryViewModel @Inject constructor(savedState: SavedStateHandle, private val recaps: RecapRepository) : ViewModel(screenScope()) {

    private val year: Int = savedState.get<Int>(YEAR_ARG) ?: YearStory.yearFor(LocalDate.now())

    private val _state = MutableStateFlow(YearStoryState(year))
    val state: StateFlow<YearStoryState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.value = YearStoryState(year, loading = false, recap = keepTrying { recaps.recap(RecapPeriod(year)) })
        }
    }

    internal companion object {
        const val YEAR_ARG = "anio"
    }
}

/** Cuándo se invita a ver el año: todo diciembre y enero (en enero, el año que acaba de terminar). */
object YearStory {
    fun inSeason(today: LocalDate): Boolean = today.monthValue == DECEMBER || today.monthValue == JANUARY

    fun yearFor(today: LocalDate): Int = if (today.monthValue == JANUARY) today.year - 1 else today.year

    private const val JANUARY = 1
    private const val DECEMBER = 12
}
