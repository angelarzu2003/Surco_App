package dev.angel.sonora.ui

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.repository.LinkImportState
import dev.angel.sonora.core.domain.repository.PlaylistLinkImporter
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/** Estado de "Importar desde un enlace" para [LinkImportSheet]. */
@HiltViewModel
class LinkImportViewModel @Inject constructor(private val importer: PlaylistLinkImporter) : ViewModel(screenScope()) {
    val state: StateFlow<LinkImportState> = importer.state

    /** Acepta el enlace solo o dentro de un texto compartido ("Escucha esta lista: https://…"). */
    fun start(text: String) = importer.start(importer.findLink(text) ?: text.trim())

    fun reset() = importer.reset()
}
