package dev.angel.sonora.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.repository.ExportImportState
import dev.angel.sonora.core.domain.repository.ServiceExportImporter
import dev.angel.sonora.core.domain.repository.SongPreview
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * "Importar de otra app" ([ServiceImportSheet]): elige el archivo, deja ver y elegir sus listas y muestra cómo va.
 * [previews]: el contenido de cada lista que se abrió (por su índice); null mientras carga.
 */
@HiltViewModel
class ServiceImportViewModel @Inject constructor(private val importer: ServiceExportImporter) : ViewModel(screenScope()) {
    val state: StateFlow<ExportImportState> = importer.state

    private val _previews = MutableStateFlow<Map<Int, List<SongPreview?>?>>(emptyMap())
    val previews: StateFlow<Map<Int, List<SongPreview?>?>> = _previews.asStateFlow()

    fun start(uri: String) {
        _previews.value = emptyMap()
        importer.start(uri)
    }

    /** Abre (o vuelve a mostrar) el contenido de la lista [index]; se pide una sola vez. */
    fun preview(index: Int) {
        if (index in _previews.value) return
        _previews.update { it + (index to null) }
        viewModelScope.launch {
            // Si falla se ve vacía: sin esto se quedaba cargando para siempre.
            val songs = nullOnFault(ErrorCode.PLAYLIST_IMPORT) { importer.preview(index) }.orEmpty()
            _previews.update { it + (index to songs) }
        }
    }

    fun confirm(playlists: Set<Int>, liked: Boolean, history: Boolean) = importer.confirm(playlists, liked, history)

    /** Deja la búsqueda a medias; no queda nada creado. */
    fun cancel() = importer.cancel()

    /** Al tocar el resultado o cancelar la elección: lo quita (no corta una importación en curso). */
    fun dismiss() {
        _previews.value = emptyMap()
        importer.reset()
    }
}
