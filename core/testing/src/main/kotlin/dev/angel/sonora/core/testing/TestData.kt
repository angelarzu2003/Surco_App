package dev.angel.sonora.core.testing

import dev.angel.sonora.core.domain.model.Playlist
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSource

fun testTrack(
    id: Long,
    title: String = "Canción $id",
    artist: String = "Artista",
    album: String = "Álbum",
    albumId: Long? = 1,
    durationMs: Long = 200_000,
    mimeType: String? = "audio/flac",
    bitDepth: Int? = 16,
    sampleRateHz: Int? = 44_100,
    bitrateKbps: Int? = 900,
    liked: Boolean = false,
    folder: String? = "Music/",
) = Track(
    id = TrackId(id),
    source = TrackSource.LOCAL,
    uri = "content://media/external/audio/media/$id",
    title = title,
    artist = artist,
    album = album,
    albumId = albumId,
    durationMs = durationMs,
    trackNumber = id.toInt(),
    year = 2024,
    genre = "Rock",
    folder = folder,
    mimeType = mimeType,
    bitrateKbps = bitrateKbps,
    sampleRateHz = sampleRateHz,
    bitDepth = bitDepth,
    sizeBytes = 10_000_000,
    artworkUri = null,
    dateAddedEpochSec = id,
    liked = liked,
)

fun testPlaylist(id: Long, name: String = "Lista $id", trackCount: Int = 0) = Playlist(
    id = PlaylistId(id),
    name = name,
    description = "",
    coverUri = null,
    trackCount = trackCount,
    createdAtMs = 0,
    updatedAtMs = 0,
    previewArtwork = emptyList(),
)
