package dev.angel.sonora.feature.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.angel.sonora.core.domain.model.HomeRecommendations
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.component.CollageArtwork
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.component.withTextBelow
import dev.angel.sonora.core.ui.format.mixTitle
import dev.angel.sonora.core.ui.glass.GlassDefaults
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalBackdrop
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
    val mosaic = mosaicOf(discoveryLists(recs)) ?: return
    val play: (DiscoveryList, String) -> Unit = { list, title -> actions.playRecommended(list.mix.tracks, 0, title) }
    Column {
        SectionHeader(stringResource(HomeR.string.home_quick_access))
        LazyRow(
            contentPadding = PaddingValues(horizontal = Dimens.ScreenPadding),
            horizontalArrangement = Arrangement.spacedBy(CELL_SPACING),
        ) {
            item(key = mosaic.first.mix.id) { FeaturedCell(mosaic.first, play) }
            items(mosaic.columns, key = { column -> column.first().mix.id }) { column ->
                Column(Modifier.width(SMALL), verticalArrangement = Arrangement.spacedBy(ROW_SPACING)) {
                    column.forEach { list ->
                        val title = mixTitle(list.mix, list.clusterIndex)
                        DiscoveryCell(list.mix, title) { play(list, title) }
                    }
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

/** Una lista en grande y las demás de dos en dos a su lado. */
internal data class Mosaic<T>(val first: T, val columns: List<List<T>>)

/** null si no hay ninguna; hasta [MAX_CELLS] en total. */
internal fun <T> mosaicOf(items: List<T>): Mosaic<T>? {
    val shown = items.take(MAX_CELLS)
    return shown.firstOrNull()?.let { Mosaic(it, shown.drop(1).chunked(ROWS)) }
}

/** La lista más tuya, en grande, con ▶ de vidrio sobre su collage. */
@Composable
private fun FeaturedCell(list: DiscoveryList, onPlay: (DiscoveryList, String) -> Unit) {
    val title = mixTitle(list.mix, list.clusterIndex)
    val artists = remember(list.mix) { list.mix.tracks.map { it.artist }.filter { it.isNotBlank() }.distinct().take(NAMED_ARTISTS) }
    // ▶ refracta el collage que tiene detrás, no el fondo de la app.
    val backdrop = rememberLayerBackdrop()
    val liveGlass = GlassDefaults.liveGlass()
    val darkGlass = liveGlass && GlassDefaults.isDark()
    Column(Modifier.width(BIG).clip(RoundedCornerShape(Dimens.CardCorner).withTextBelow()).clickable { onPlay(list, title) }) {
        Box {
            CollageArtwork(
                collage(list.mix),
                contentDescription = null,
                modifier = Modifier.size(BIG).then(if (liveGlass) Modifier.layerBackdrop(backdrop) else Modifier),
                shape = RoundedCornerShape(Dimens.CardCorner),
            )
            CompositionLocalProvider(LocalBackdrop provides backdrop.takeIf { liveGlass }) {
                // Es el mismo toque que la celda: TalkBack no lo anuncia dos veces.
                LiquidIconButton(
                    Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    onClick = { onPlay(list, title) },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).clearAndSetSemantics {},
                    size = FEATURED_PLAY,
                    // En Rosa y Claro el vidrio es blanquecino, y sin él (Modo Eco) el botón es del color del tema: ahí va
                    // el del tema, porque blanco no se vería sobre una portada clara.
                    tint = Color.White.takeIf { darkGlass },
                )
            }
        }
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (artists.size == NAMED_ARTISTS) {
            Text(
                stringResource(HomeR.string.home_mix_artists, artists[0], artists[1]),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 2.dp),
            )
        }
    }
}

@Composable
private fun DiscoveryCell(mix: Mix, title: String, onClick: () -> Unit) {
    Column(Modifier.clip(MaterialTheme.shapes.small.withTextBelow()).clickable(onClick = onClick)) {
        CollageArtwork(collage(mix), contentDescription = null, modifier = Modifier.size(SMALL), shape = RoundedCornerShape(CORNER))
        Text(
            title,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
        )
    }
}

private fun collage(mix: Mix): List<String> = mix.tracks.mapNotNull { it.artworkUri }.distinct().take(COLLAGE)

/** Una grande y hasta 4 columnas de 2. */
private const val MAX_CELLS = 9
private const val ROWS = 2
private const val COLLAGE = 4
private const val NAMED_ARTISTS = 2
private val BIG = 206.dp
private val SMALL = 98.dp
private val CELL_SPACING = 12.dp
private val ROW_SPACING = 6.dp
private val FEATURED_PLAY = 46.dp
private val CORNER = 14.dp
