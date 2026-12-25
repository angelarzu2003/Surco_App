package dev.angel.sonora.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.Duplicates
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.repository.LibraryRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class DuplicatesViewModel @Inject constructor(library: LibraryRepository) : ViewModel(screenScope()) {
    /** null mientras se calcula; se actualiza solo al borrar copias (la biblioteca cambia). */
    val groups: StateFlow<List<List<Track>>?> = library.observeTracks(TrackFilter.All)
        .map(Duplicates::find)
        .keepTrying()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
