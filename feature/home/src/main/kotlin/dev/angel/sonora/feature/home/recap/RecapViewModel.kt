package dev.angel.sonora.feature.home.recap

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.Recap
import dev.angel.sonora.core.domain.model.RecapPeriod
import dev.angel.sonora.core.domain.repository.RecapRepository
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RecapUiState(
    val loading: Boolean = true,
    val periods: List<RecapPeriod> = emptyList(),
    val selected: RecapPeriod? = null,
    val recap: Recap? = null,
)

@HiltViewModel
class RecapViewModel @Inject constructor(private val recaps: RecapRepository) : ViewModel(screenScope()) {

    private val _state = MutableStateFlow(RecapUiState())
    val state: StateFlow<RecapUiState> = _state.asStateFlow()
    private var loading: Job? = null

    init {
        viewModelScope.launch {
            val periods = keepTrying { recaps.periods() }
            _state.update { it.copy(periods = periods) }
            // Empieza por el mes más reciente con escuchas.
            periods.firstOrNull()?.let(::select) ?: _state.update { it.copy(loading = false) }
        }
    }

    fun select(period: RecapPeriod) {
        if (period == _state.value.selected && _state.value.recap != null) return
        _state.update { it.copy(selected = period, loading = true) }
        loading?.cancel()
        loading = viewModelScope.launch {
            val recap = keepTrying { recaps.recap(period) }
            _state.update { it.copy(recap = recap, loading = false) }
        }
    }
}
