package dev.angel.sonora.core.domain.repository

import dev.angel.sonora.core.domain.model.Track

/** Una canción a la que Surco le cambió el nombre ([track], como se ve ahora) y lo que dice su archivo. */
data class RenamedTrack(val track: Track, val title: String, val artist: String, val album: String)

/** "Restaurar nombres originales": los nombres cambiados en Surco no tocan el archivo, así que se pueden volver a leer de él. */
interface OriginalNames {
    /** Las canciones del teléfono cuyo nombre en Surco no es el del archivo. Las que no se pueden leer no salen. */
    suspend fun renamed(): List<RenamedTrack>
}
