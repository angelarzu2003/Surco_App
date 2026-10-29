package dev.angel.sonora.core.ui.format

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.ui.R
import java.text.DecimalFormat

/** Nombres visibles de fuentes, proveedores y géneros de la fase de streaming. */
@Composable
fun sourceLabel(source: TrackSource): String = stringResource(
    when (source) {
        TrackSource.LOCAL -> R.string.source_local
        TrackSource.AUDIUS -> R.string.source_audius
        TrackSource.JAMENDO -> R.string.source_jamendo
        TrackSource.YOUTUBE -> R.string.source_youtube
        TrackSource.ARCHIVE -> R.string.source_archive
    },
)

@Composable
fun providerLabel(provider: ProviderId): String = stringResource(
    when (provider) {
        ProviderId.AUDIUS -> R.string.provider_audius
        ProviderId.JAMENDO -> R.string.provider_jamendo
        ProviderId.ARCHIVE -> R.string.source_archive
        ProviderId.NEWPIPE -> R.string.provider_newpipe
        ProviderId.YTDLP -> R.string.provider_ytdlp
        ProviderId.INNERTUBE -> R.string.provider_innertube
        ProviderId.FALLBACK -> R.string.provider_fallback
    },
)

@Composable
fun genreLabel(genre: ExploreGenre): String = stringResource(
    when (genre) {
        ExploreGenre.ELECTRONIC -> R.string.genre_electronic
        ExploreGenre.HIP_HOP -> R.string.genre_hip_hop
        ExploreGenre.LOFI -> R.string.genre_lofi
        ExploreGenre.POP -> R.string.genre_pop
        ExploreGenre.ROCK -> R.string.genre_rock
        ExploreGenre.JAZZ -> R.string.genre_jazz
        ExploreGenre.CLASSICAL -> R.string.genre_classical
        ExploreGenre.AMBIENT -> R.string.genre_ambient
        ExploreGenre.LATIN -> R.string.genre_latin
        ExploreGenre.RNB -> R.string.genre_rnb
        ExploreGenre.CHILL -> R.string.genre_chill
        ExploreGenre.WORKOUT -> R.string.genre_workout
    },
)

private const val BYTES_PER_MB = 1024.0 * 1024.0

/** 5_242_880 → "5"; 3_670_016 → "3.5". */
fun formatMegabytes(bytes: Long): String = DecimalFormat("0.#").format(bytes / BYTES_PER_MB)

/** "850 MB" o "1.4 GB" (el separador decimal del idioma del teléfono). */
fun formatStorage(bytes: Long): String {
    val megabytes = bytes / BYTES_PER_MB
    return if (megabytes < MB_PER_GB) {
        DecimalFormat("0.#").format(megabytes) + " MB"
    } else {
        DecimalFormat("0.#").format(megabytes / MB_PER_GB) + " GB"
    }
}

private const val MB_PER_GB = 1024.0
