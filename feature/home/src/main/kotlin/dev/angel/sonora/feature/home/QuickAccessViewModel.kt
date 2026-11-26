package dev.angel.sonora.feature.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.model.QuickAccessItem
import dev.angel.sonora.core.domain.model.QuickAccessTarget
import dev.angel.sonora.core.domain.model.QuickMixKind
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackSort
import dev.angel.sonora.core.domain.recommendation.GenreDiscovery
import dev.angel.sonora.core.domain.recommendation.Recommender
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.QuickAccessRepository
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalTrackActions
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.component.CollageArtwork
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.home.R as HomeR
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** "Acceso rápido" de Inicio (ADR 0031). */
@HiltViewModel
class QuickAccessViewModel @Inject constructor(
    private val repository: QuickAccessRepository,
    private val library: LibraryRepository,
    private val discovery: GenreDiscovery,
    private val recommender: Recommender,
) : ViewModel() {

    val items: StateFlow<List<QuickAccessItem>?> = repository.observe()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    fun setPinned(target: QuickAccessTarget, pinned: Boolean) {
        viewModelScope.launch { repository.setPinned(target, pinned) }
    }

    /**
     * Las canciones de un mix, en su orden (las que ya no están en la biblioteca se saltan). Como en YouTube Music,
     * un mix no son solo tus favoritas: si quedan menos de [MIX_SIZE], se intercalan canciones nuevas del mismo estilo
     * (una nueva cada [NEW_EVERY] tuyas). Sin red se queda con las tuyas.
     */
    fun mixTracks(item: QuickAccessItem, onReady: (List<Track>) -> Unit) {
        viewModelScope.launch {
            val byId = library.getTracks(item.tracks).associateBy { it.id }
            val mine = item.tracks.mapNotNull(byId::get).takeIf { it.isNotEmpty() } ?: return@launch
            val fresh = if (mine.size >= MIX_SIZE) emptyList() else discovery.page(mine, 0).take(MIX_SIZE - mine.size)
            onReady(blend(mine, fresh))
        }
    }

    /**
     * "Mix de <artista>" al tocar un artista: sus canciones que tienes o ya escuchaste (las más escuchadas primero) con la
     * radio de su canción más escuchada intercalada (parecidas, la mayoría de él o de su estilo). Sigue solo al acabarse.
     */
    fun artistMix(name: String, onReady: (List<Track>) -> Unit) {
        viewModelScope.launch {
            val mine = library.observeTracks(TrackFilter.Artist(name), TrackSort.MOST_PLAYED).first().take(ARTIST_OWN)
            val seed = mine.firstOrNull() ?: return@launch
            val radio = try {
                recommender.radio(seed).tracks.filterNot { track -> mine.any { it.id == track.id } }
            } catch (e: CancellationException) {
                throw e
            } catch (
                // Sin red o sin respuesta: el mix queda con sus canciones.
                @Suppress("TooGenericExceptionCaught", "SwallowedException") _: Exception,
            ) {
                emptyList()
            }
            onReady(blend(mine.shuffled(), radio.take(MIX_SIZE)))
        }
    }

    internal companion object {
        const val STOP_TIMEOUT_MS = 5_000L

        /** Canciones del propio artista en su mix. */
        const val ARTIST_OWN = 15
        const val MIX_SIZE = 30
        const val NEW_EVERY = 2

        /** Tus canciones con una nueva cada [NEW_EVERY]; las nuevas que sobran van al final. */
        fun <T> blend(mine: List<T>, fresh: List<T>): List<T> = buildList {
            val news = fresh.iterator()
            mine.forEachIndexed { i, track ->
                add(track)
                if ((i + 1) % NEW_EVERY == 0 && news.hasNext()) add(news.next())
            }
            news.forEachRemaining(::add)
        }
    }
}

/**
 * Una sola cuadrícula de hasta 3×3 portadas con el nombre debajo, sin deslizar a los lados (antes eran páginas y la
 * última quedaba con huecos). Solo filas completas: con 7 se ven 6. Mantener presionado fija o quita.
 */
@Composable
internal fun QuickAccessSection(onOpen: (QuickAccessTarget) -> Unit, viewModel: QuickAccessViewModel = hiltViewModel()) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    val list = items.orEmpty()
    val actions = LocalTrackActions.current
    // Un mix se reproduce (y sigue solo con música parecida); lo demás abre su pantalla.
    val open: (QuickAccessItem, String) -> Unit = { item, title ->
        when (val target = item.target) {
            is QuickAccessTarget.MixTarget -> viewModel.mixTracks(item) { tracks -> actions.playRecommended(tracks, 0, title) }

            // Un artista suena como su mix; su pantalla queda en el menú (mantener presionado).
            is QuickAccessTarget.ArtistTarget -> viewModel.artistMix(target.name) { tracks ->
                actions.playRecommended(tracks, 0, title)
            }

            else -> onOpen(item.target)
        }
    }
    val shown = visibleCells(list)
    if (shown.isEmpty()) return
    Column {
        SectionHeader(stringResource(HomeR.string.home_quick_access))
        Column(
            Modifier.padding(horizontal = Dimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(CELL_SPACING),
        ) {
            shown.chunked(COLUMNS).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(CELL_SPACING)) {
                    row.forEach { item -> QuickAccessCell(item, open, viewModel::setPinned, onOpen, Modifier.weight(1f)) }
                    // Con menos de 3 (pocas en total) las celdas conservan su tamaño.
                    repeat(COLUMNS - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Hasta [MAX_CELLS] y solo filas completas; si hay menos de una fila, las que haya. */
internal fun <T> visibleCells(items: List<T>): List<T> {
    val capped = items.take(MAX_CELLS)
    return if (capped.size < COLUMNS) capped else capped.take(capped.size / COLUMNS * COLUMNS)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickAccessCell(
    item: QuickAccessItem,
    onOpen: (QuickAccessItem, String) -> Unit,
    onPin: (QuickAccessTarget, Boolean) -> Unit,
    onShow: (QuickAccessTarget) -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val target = item.target
    val title = when {
        target == QuickAccessTarget.LikedTarget -> stringResource(R.string.action_like)
        target is QuickAccessTarget.MixTarget -> mixTitle(target)
        else -> item.title
    }
    Column(
        modifier
            .clip(MaterialTheme.shapes.small)
            .combinedClickable(onClick = { onOpen(item, title) }, onLongClick = { menu = true }),
    ) {
        Box {
            val shape = if (item.target is QuickAccessTarget.ArtistTarget) CircleShape else RoundedCornerShape(CORNER)
            val cover = Modifier.fillMaxWidth().aspectRatio(1f)
            when {
                item.target == QuickAccessTarget.LikedTarget -> Box(
                    cover.clip(shape).background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Favorite, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }

                item.artwork.size > 1 -> CollageArtwork(item.artwork, null, cover.clip(shape))

                else -> Artwork(item.artwork.firstOrNull(), null, cover, shape = shape, placeholder = placeholderFor(item.target))
            }
            if (item.pinned) {
                Icon(
                    Icons.Rounded.PushPin,
                    stringResource(HomeR.string.home_quick_access_pinned),
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(20.dp)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = PIN_BACKGROUND_ALPHA), CircleShape)
                        .padding(3.dp),
                )
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = {
                        Text(stringResource(if (item.pinned) HomeR.string.home_quick_access_unpin else HomeR.string.home_quick_access_pin))
                    },
                    leadingIcon = { Icon(Icons.Rounded.PushPin, null) },
                    onClick = {
                        menu = false
                        onPin(item.target, !item.pinned)
                    },
                )
                if (item.target is QuickAccessTarget.ArtistTarget) {
                    DropdownMenuItem(
                        text = { Text(stringResource(HomeR.string.home_quick_access_show_artist)) },
                        leadingIcon = { Icon(Icons.Rounded.Person, null) },
                        onClick = {
                            menu = false
                            onShow(item.target)
                        },
                    )
                }
            }
        }
        Text(
            title,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
        )
    }
}

@Composable
private fun mixTitle(target: QuickAccessTarget.MixTarget): String = when (target.kind) {
    QuickMixKind.FAVORITES -> stringResource(HomeR.string.home_mix_favorites)
    QuickMixKind.ARTIST -> stringResource(HomeR.string.home_mix_artist, target.artist)
    QuickMixKind.MORNING -> stringResource(HomeR.string.home_mix_morning)
    QuickMixKind.AFTERNOON -> stringResource(HomeR.string.home_mix_afternoon)
    QuickMixKind.NIGHT -> stringResource(HomeR.string.home_mix_night)
    QuickMixKind.REDISCOVER -> stringResource(HomeR.string.home_mix_rediscover)
}

private fun placeholderFor(target: QuickAccessTarget) = when (target) {
    is QuickAccessTarget.AlbumTarget -> Icons.Rounded.Album
    is QuickAccessTarget.ArtistTarget -> Icons.Rounded.Person
    else -> Icons.AutoMirrored.Rounded.QueueMusic
}

/** 3 filas de 3. */
private const val MAX_CELLS = 9
private const val COLUMNS = 3
private const val PIN_BACKGROUND_ALPHA = 0.8f
private val CELL_SPACING = 12.dp
private val CORNER = 8.dp
