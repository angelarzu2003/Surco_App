package dev.angel.sonora.core.ui.format

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.domain.model.Mood
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.ui.R

/** "Porque escuchas Faros, Ruta", "Se parece a «Marea alta»"… */
@Composable
fun reasonText(reason: RecommendationReason): String = when (reason) {
    is RecommendationReason.TasteCluster -> stringResource(R.string.reason_cluster, reason.label)

    is RecommendationReason.SimilarTo -> stringResource(R.string.reason_similar, reason.title)

    RecommendationReason.Session -> stringResource(R.string.reason_session)

    RecommendationReason.TimeOfDay -> stringResource(R.string.reason_time_of_day)

    is RecommendationReason.Artist -> stringResource(R.string.reason_artist, reason.name)

    is RecommendationReason.RelatedArtist -> stringResource(R.string.reason_related, reason.relatedTo)

    is RecommendationReason.Discovery -> reason.genre?.let { stringResource(R.string.reason_discovery, genreName(it)) }
        ?: stringResource(R.string.reason_discovery_any)

    is RecommendationReason.Seed -> stringResource(R.string.reason_seed, genreName(reason.value))

    RecommendationReason.Popular -> stringResource(R.string.reason_popular)

    RecommendationReason.AiDiscovery -> stringResource(R.string.reason_ai_discovery)
}

/** Los géneros de Explorar se guardan por nombre ("LOFI"); los libres de las etiquetas, tal cual. */
@Composable
fun genreName(value: String): String = ExploreGenre.entries.firstOrNull { it.name == value }?.let { genreLabel(it) } ?: value

@Composable
fun moodLabel(mood: Mood): String = stringResource(
    when (mood) {
        Mood.ENERGY -> R.string.mood_energy
        Mood.CHILL -> R.string.mood_chill
        Mood.FOCUS -> R.string.mood_focus
        Mood.PARTY -> R.string.mood_party
    },
)

/** Título de un mix generado; [index] numera los mixes por grupo de gusto. */
@Composable
fun mixTitle(mix: Mix, index: Int = 0): String = when (mix.kind) {
    MixKind.FOR_YOU -> stringResource(R.string.home_for_you)

    MixKind.CLUSTER -> stringResource(R.string.home_mix_number, index + 1)

    MixKind.SIMILAR_TO -> stringResource(R.string.home_similar_to, mix.label)

    MixKind.DISCOVERIES -> stringResource(R.string.home_discoveries)

    MixKind.RADIO -> stringResource(R.string.radio_started, mix.label)

    MixKind.MOOD -> Mood.entries.firstOrNull { it.name == mix.label }?.let { stringResource(R.string.mood_title, moodLabel(it)) }
        ?: mix.label

    MixKind.SUPERMIX -> stringResource(R.string.home_supermix)

    MixKind.REPLAY -> stringResource(R.string.home_replay)

    MixKind.AI_DISCOVERIES -> stringResource(R.string.home_ai_discoveries)
}
