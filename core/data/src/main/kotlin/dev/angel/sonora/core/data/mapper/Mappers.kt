package dev.angel.sonora.core.data.mapper

import dev.angel.sonora.core.data.library.PhoneCover
import dev.angel.sonora.core.database.entity.AlbumRow
import dev.angel.sonora.core.database.entity.ArtistRow
import dev.angel.sonora.core.database.entity.FileFormat
import dev.angel.sonora.core.database.entity.GroupRow
import dev.angel.sonora.core.database.entity.PlaylistEntryRow
import dev.angel.sonora.core.database.entity.PlaylistWithCount
import dev.angel.sonora.core.database.entity.TrackEntity
import dev.angel.sonora.core.database.entity.TrackRow
import dev.angel.sonora.core.domain.model.AlbumSummary
import dev.angel.sonora.core.domain.model.ArtistSummary
import dev.angel.sonora.core.domain.model.FolderSummary
import dev.angel.sonora.core.domain.model.GenreSummary
import dev.angel.sonora.core.domain.model.Playlist
import dev.angel.sonora.core.domain.model.PlaylistEntry
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSource

internal fun TrackEntity.toDomain(liked: Boolean, downloaded: Boolean = false) = Track(
    id = TrackId(id),
    source = TrackSource.fromKey(source),
    uri = uri,
    title = title,
    artist = artist,
    album = album,
    albumId = albumId,
    durationMs = durationMs,
    trackNumber = trackNumber,
    year = year,
    genre = genre,
    folder = folder,
    mimeType = mimeType,
    bitrateKbps = bitrateKbps,
    sampleRateHz = sampleRateHz,
    bitDepth = bitDepth,
    sizeBytes = sizeBytes,
    // Sin etiquetas, la de Android puede ser una foto: no se enseña hasta que PhoneCoverCheck la revise.
    artworkUri = artworkUri.takeUnless { artist.isBlank() && PhoneCover.isUnchecked(it) },
    dateAddedEpochSec = dateAdded,
    liked = liked,
    downloaded = downloaded,
)

internal fun TrackRow.toDomain() = track.toDomain(liked, downloaded).withFile(file)

/** El formato de una descarga está en su archivo, no en la canción; null: no está descargada. */
internal fun Track.withFile(file: FileFormat?): Track = if (file == null) {
    this
} else {
    copy(
        mimeType = file.mimeType,
        bitrateKbps = file.bitrateKbps,
        sampleRateHz = file.sampleRateHz,
        bitDepth = file.bitDepth,
        sizeBytes = file.sizeBytes,
    )
}

internal fun List<TrackRow>.toDomain() = map { it.toDomain() }

internal fun PlaylistEntryRow.toDomain() = PlaylistEntry(
    entryId = entryId,
    position = position,
    track = track.toDomain(liked, downloaded).withFile(file),
)

internal fun PlaylistWithCount.toDomain(previewArtwork: List<String>) = Playlist(
    id = PlaylistId(playlist.id),
    name = playlist.name,
    description = playlist.description,
    coverUri = playlist.coverUri,
    trackCount = trackCount,
    createdAtMs = playlist.createdAt,
    updatedAtMs = playlist.updatedAt,
    previewArtwork = previewArtwork,
    sourceUrl = playlist.sourceUrl,
)

internal fun AlbumRow.toDomain() = AlbumSummary(id, title, artist, trackCount, year, artworkUri)

internal fun ArtistRow.toDomain() = ArtistSummary(name, trackCount, albumCount, artworkUri)

internal fun GroupRow.toGenre() = GenreSummary(name, trackCount, artworkUri)

internal fun GroupRow.toFolder() = FolderSummary(name, trackCount, artworkUri)
