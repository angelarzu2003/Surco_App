package dev.angel.sonora.feature.settings

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.repository.ExportImportState
import dev.angel.sonora.core.domain.repository.ServiceExportImporter
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/** "Importar de YouTube Music o Spotify" en Tus datos: elige el archivo y muestra cómo va. */
@HiltViewModel
class ServiceImportViewModel @Inject constructor(private val importer: ServiceExportImporter) : ViewModel() {
    val state: StateFlow<ExportImportState> = importer.state

    fun start(uri: String) = importer.start(uri)

    /** Al tocar el resultado: lo quita (no corta una importación en curso). */
    fun dismiss() = importer.reset()
}
