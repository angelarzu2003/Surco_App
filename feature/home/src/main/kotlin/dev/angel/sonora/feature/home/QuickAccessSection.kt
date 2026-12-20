package dev.angel.sonora.feature.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.model.HomeRecommendations
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.component.CollageArtwork
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.format.mixTitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.home.R as HomeR

/**
 * "Acceso rápido" de Inicio: listas para conocer música nueva según tus gustos ("Para ti", "Descubre con IA",
 * "Descubrimientos", parecidas a lo que escuchas y un mix por cada grupo de gusto). Tocar una la reproduce y sigue
 * sola con música parecida. Antes aquí iban tus propios mixes y artistas (ADR 0031): eso lo cubre ahora "Selecciones
 * rápidas" con las canciones que más escuchas.
 */
@Composable
internal fun QuickAccessSection(recs: HomeRecommendations) {
    val actions = LocalTrackActions.current
    val shown = visibleCells(discoveryLists(recs))
    if (shown.isEmpty()) return
    Column {
        SectionHeader(stringResource(HomeR.string.home_quick_access))
        Column(
            Modifier.padding(horizontal = Dimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(CELL_SPACING),
        ) {
            shown.chunked(COLUMNS).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(CELL_SPACING)) {
                    row.forEach { list ->
                        val title = mixTitle(list.mix, list.clusterIndex)
                        DiscoveryCell(list.mix, title, Modifier.weight(1f)) {
                            actions.playRecommended(list.mix.tracks, 0, title)
                        }
                    }
                    // Con menos de 3 (pocas en total) las celdas conservan su tamaño.
                    repeat(COLUMNS - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Una lista de "Acceso rápido"; [clusterIndex] numera los mixes por grupo de gusto ("Mi mix 2"). */
internal data class DiscoveryList(val mix: Mix, val clusterIndex: Int = 0)

/** Las listas de descubrimiento, en orden: lo más tuyo primero y luego un mix por cada grupo de gusto. */
internal fun discoveryLists(recs: HomeRecommendations): List<DiscoveryList> {
    val singles = listOfNotNull(recs.forYou, recs.aiDiscoveries, recs.discoveries, recs.similarTo).map(::DiscoveryList)
    val clusters = recs.clusterMixes.filter { it.kind == MixKind.CLUSTER }.mapIndexed { i, mix -> DiscoveryList(mix, i) }
    val others = recs.clusterMixes.filter { it.kind != MixKind.CLUSTER }.map(::DiscoveryList)
    return (singles + clusters + others).filter { it.mix.items.isNotEmpty() }
}

/** Hasta [MAX_CELLS] y solo filas completas; si hay menos de una fila, las que haya. */
internal fun <T> visibleCells(items: List<T>): List<T> {
    val capped = items.take(MAX_CELLS)
    return if (capped.size < COLUMNS) capped else capped.take(capped.size / COLUMNS * COLUMNS)
}

@Composable
private fun DiscoveryCell(mix: Mix, title: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clip(MaterialTheme.shapes.small).clickable(onClick = onClick)) {
        CollageArtwork(
            mix.tracks.mapNotNull { it.artworkUri }.distinct().take(COLLAGE),
            contentDescription = null,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(CORNER)),
        )
        Text(
            title,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
        )
    }
}

/** 3 filas de 3. */
private const val MAX_CELLS = 9
private const val COLUMNS = 3
private const val COLLAGE = 4
private val CELL_SPACING = 12.dp
private val CORNER = 8.dp
