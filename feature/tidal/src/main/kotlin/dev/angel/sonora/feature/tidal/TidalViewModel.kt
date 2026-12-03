package dev.angel.sonora.feature.tidal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** [loggedIn] null mientras se revisa la sesión. */
data class TidalUiState(
    val available: Boolean = true,
    val loggedIn: Boolean? = null,
    val loginFailed: Boolean = false,
    val query: String = "",
    val searching: Boolean = false,
    val searchFailed: Boolean = false,
    val results: List<TidalTrack>? = null,
    val current: TidalTrack? = null,
)

@HiltViewModel
class TidalViewModel @Inject constructor(
    private val account: TidalAccount,
    private val catalog: TidalCatalog,
    private val player: TidalPlayer,
) : ViewModel() {

    private val _state = MutableStateFlow(TidalUiState(available = account.available))
    val state: StateFlow<TidalUiState> = _state.asStateFlow()
    val playback: StateFlow<TidalPlayback> = player.playback

    private var queue: List<TidalTrack> = emptyList()
    private var loginStarted = false
    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            val logged = account.isLoggedIn()
            _state.update { it.copy(loggedIn = logged) }
        }
        viewModelScope.launch {
            playback.distinctUntilChangedBy { it.trackId }.collect { onTrack(it.trackId) }
        }
    }

    /** Devuelve la página de TIDAL que hay que abrir en el navegador. */
    fun startLogin(): String {
        loginStarted = true
        _state.update { it.copy(loginFailed = false) }
        return account.loginUrl()
    }

    /** Solo se acepta si el inicio de sesión se empezó aquí: cualquier página puede abrir `surco://tidal-login`. */
    fun finishLogin(query: String) {
        if (!loginStarted) return
        loginStarted = false
        _state.update { it.copy(loggedIn = null) }
        viewModelScope.launch {
            val ok = account.finishLogin(query)
            _state.update { it.copy(loggedIn = ok, loginFailed = !ok) }
        }
    }

    fun logout() {
        viewModelScope.launch {
            account.logout()
            queue = emptyList()
            _state.update { TidalUiState(available = account.available, loggedIn = false) }
        }
    }

    fun setQuery(query: String) = _state.update { it.copy(query = query) }

    fun search() {
        val query = state.value.query.trim()
        if (query.isEmpty()) return
        searchJob?.cancel()
        _state.update { it.copy(searching = true, searchFailed = false) }
        searchJob = viewModelScope.launch {
            val found = catalog.search(query)
            _state.update { it.copy(searching = false, searchFailed = found.isFailure, results = found.getOrNull() ?: it.results) }
        }
    }

    fun play(track: TidalTrack) {
        queue = state.value.results.orEmpty()
        _state.update { it.copy(current = track) }
        player.play(track, after(track.id))
    }

    fun toggle() = player.toggle()

    fun seek(positionMs: Long) = player.seek(positionMs)

    fun positionMs(): Long = player.positionMs()

    /** Sin controles fuera de esta pantalla, al cerrarla la música se detiene (no queda sonando sin cómo pararla). */
    override fun onCleared() = player.stop()

    /** Al pasar sola a la siguiente: se actualiza lo que se ve y se prepara la que sigue. */
    private fun onTrack(id: String?) {
        if (id == null) {
            _state.update { it.copy(current = null) }
            return
        }
        val track = queue.firstOrNull { it.id == id } ?: return
        if (track == state.value.current) return
        _state.update { it.copy(current = track) }
        player.setNext(after(id))
    }

    private fun after(id: String): TidalTrack? = queue.getOrNull(queue.indexOfFirst { it.id == id } + 1)
}
