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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import dev.angel.sonora.core.domain.repository.QuickAccessRepository
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.component.CollageArtwork
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.home.R as HomeR
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** "Acceso rápido" de Inicio (ADR 0031). */
@HiltViewModel
class QuickAccessViewModel @Inject constructor(private val repository: QuickAccessRepository) : ViewModel() {

    val items: StateFlow<List<QuickAccessItem>?> = repository.observe()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    fun setPinned(target: QuickAccessTarget, pinned: Boolean) {
        viewModelScope.launch { repository.setPinned(target, pinned) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

/**
 * Como en YouTube Music: páginas de 3×3 portadas con el nombre debajo que se deslizan a la derecha, con puntos de
 * página. Mantener presionado fija o quita.
 */
@Composable
internal fun QuickAccessSection(onOpen: (QuickAccessTarget) -> Unit, viewModel: QuickAccessViewModel = hiltViewModel()) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    val list = items.orEmpty()
    if (list.isEmpty()) return
    val pages = list.chunked(PER_PAGE)
    val pager = rememberPagerState { pages.size }
    Column {
        SectionHeader(stringResource(HomeR.string.home_quick_access))
        HorizontalPager(
            state = pager,
            contentPadding = PaddingValues(horizontal = Dimens.ScreenPadding),
            pageSpacing = Dimens.ItemSpacing,
        ) { page ->
            Column(verticalArrangement = Arrangement.spacedBy(CELL_SPACING)) {
                pages[page].chunked(COLUMNS).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(CELL_SPACING)) {
                        row.forEach { item ->
                            QuickAccessCell(item, onOpen, viewModel::setPinned, Modifier.weight(1f))
                        }
                        // La última fila incompleta conserva el tamaño de las celdas.
                        repeat(COLUMNS - row.size) { Box(Modifier.weight(1f)) }
                    }
                }
            }
        }
        if (pages.size > 1) PageDots(pages.size, pager.currentPage)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickAccessCell(
    item: QuickAccessItem,
    onOpen: (QuickAccessTarget) -> Unit,
    onPin: (QuickAccessTarget, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val title = if (item.target == QuickAccessTarget.LikedTarget) stringResource(R.string.action_like) else item.title
    Column(
        modifier
            .clip(MaterialTheme.shapes.small)
            .combinedClickable(onClick = { onOpen(item.target) }, onLongClick = { menu = true }),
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

private fun placeholderFor(target: QuickAccessTarget) = when (target) {
    is QuickAccessTarget.AlbumTarget -> Icons.Rounded.Album
    is QuickAccessTarget.ArtistTarget -> Icons.Rounded.Person
    else -> Icons.AutoMirrored.Rounded.QueueMusic
}

@Composable
private fun PageDots(count: Int, current: Int) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        repeat(count) { index ->
            val color = if (index == current) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.outlineVariant
            Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        }
    }
}

private const val PER_PAGE = 9
private const val COLUMNS = 3
private const val PIN_BACKGROUND_ALPHA = 0.8f
private val CELL_SPACING = 12.dp
private val CORNER = 8.dp
