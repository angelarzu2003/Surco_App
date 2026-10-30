package dev.angel.sonora.core.domain.repository

import dev.angel.sonora.core.domain.model.Track

/**
 * "Editar datos…": el título, artista y álbum que el usuario escribe a mano para una canción del teléfono. Se guardan
 * en Sonora (no en el archivo, así no hace falta permiso de escritura), sobreviven a los reescaneos y "Buscar
 * carátulas" no los vuelve a cambiar.
 */
interface TrackEditor {
    suspend fun rename(track: Track, title: String, artist: String, album: String)
}
