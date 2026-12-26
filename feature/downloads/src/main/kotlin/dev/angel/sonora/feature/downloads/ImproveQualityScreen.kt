package dev.angel.sonora.feature.downloads

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.component.EmptyState
import dev.angel.sonora.core.ui.glass.GlassDefaults
import dev.angel.sonora.core.ui.glass.GlassWeight
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.glass.liquidGlass
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.downloads.R as DownloadsR

/** "Mejorar calidad": busca una versión mejor de cada canción y deja elegir cuáles bajar. Se abre desde Ajustes. */
const val IMPROVE_QUALITY_ROUTE = "downloads/quality"

/** Lo que se puede hacer en las dos pestañas. */
internal class ImproveQualityActions(
    val analyze: (again: Boolean) -> Unit = {},
    val pause: () -> Unit = {},
    val toggle: (TrackId) -> Unit = {},
    val toggleAll: () -> Unit = {},
    val limitTo: (QualityLevel?) -> Unit = {},
    val pick: (TrackId, QualityLevel) -> Unit = { _, _ -> },
    val download: () -> Unit = {},
    val removeDownloads: (List<Track>) -> Unit = {},
)

@Composable
fun ImproveQualityRoute(onBack: () -> Unit, viewModel: ImproveQualityViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val askForNotice = rememberNoticePermission()
    val messenger = LocalMessenger.current
    val resources = LocalResources.current
    val waitsForWifi = state?.connection?.waitsForWifi == true
    val actions = remember(viewModel, askForNotice, messenger, resources, waitsForWifi) {
        ImproveQualityActions(
            analyze = { again ->
                viewModel.analyze(again)
                askForNotice()
            },
            pause = viewModel::pause,
            toggle = viewModel::toggle,
            toggleAll = viewModel::toggleAll,
            limitTo = viewModel::limitTo,
            pick = viewModel::pick,
            download = {
                val count = viewModel.download()
                val text = if (waitsForWifi) DownloadsR.plurals.improve_started_wifi else DownloadsR.plurals.improve_started
                if (count > 0) messenger.show(resources.getQuantityString(text, count, count))
            },
            removeDownloads = viewModel::removeDownloads,
        )
    }
    ImproveQualityScreen(state, actions, onBack)
}

/** Para poder avisar cuando termine; sin permiso busca igual, solo que sin avisar. */
@Composable
private fun rememberNoticePermission(): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    return remember(context, launcher) {
        {
            val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!granted) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ImproveQualityScreen(state: ImproveQualityUiState?, actions: ImproveQualityActions, onBack: () -> Unit) {
    // Si ya se terminó de buscar, se abre donde se elige (así llega el aviso); después manda lo que se toque.
    val startsChoosing = rememberSaveable(state != null) { state?.step == ReviewStep.DONE && state.choices.isNotEmpty() }
    var tapped by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val choosing = tapped ?: startsChoosing
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                navigationIcon = {
                    LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
                },
                title = { TopBarTitle(stringResource(DownloadsR.string.improve_title), fontWeight = FontWeight.SemiBold) },
            )
        },
    ) { padding ->
        when {
            state == null -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { CircularProgressIndicator() }

            state.review.songs == 0 -> EmptyState(
                icon = Icons.Rounded.HighQuality,
                title = stringResource(DownloadsR.string.improve_no_music_title),
                message = stringResource(DownloadsR.string.improve_no_music_text),
                modifier = Modifier.padding(padding),
            )

            else -> Column(Modifier.fillMaxSize().padding(padding)) {
                QualityTabs(
                    choosing = choosing,
                    count = state.choices.size,
                    onSelect = { tapped = it },
                    modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
                )
                if (choosing) {
                    QualityChoicesTab(state, actions, onAnalyze = { tapped = false })
                } else {
                    QualityReviewTab(state, actions, onChoose = { tapped = true })
                }
            }
        }
    }
}

/** "Analizar" y "Elegir (23)": una cápsula de vidrio con la activa resaltada, que se desliza al cambiar. */
@Composable
private fun QualityTabs(choosing: Boolean, count: Int, onSelect: (choosing: Boolean) -> Unit, modifier: Modifier = Modifier) {
    val position by animateFloatAsState(
        targetValue = if (choosing) 1f else 0f,
        animationSpec = if (LocalEcoMode.current) snap() else spring(stiffness = Spring.StiffnessMediumLow),
        label = "pestaña",
    )
    val fill = GlassDefaults.selectedFill()
    Row(
        modifier
            .fillMaxWidth()
            .liquidGlass(CircleShape, GlassWeight.Control)
            .height(Dimens.MinTouchTarget)
            .drawBehind {
                val inset = TAB_INSET.toPx()
                val pill = Size(size.width / 2 - inset * 2, size.height - inset * 2)
                val side = if (layoutDirection == LayoutDirection.Rtl) 1f - position else position
                drawRoundRect(fill, Offset(side * size.width / 2 + inset, inset), pill, CornerRadius(pill.height / 2))
            }
            .selectableGroup(),
    ) {
        val choose = if (count == 0) {
            stringResource(DownloadsR.string.improve_tab_choose)
        } else {
            stringResource(DownloadsR.string.improve_tab_choose_count, count)
        }
        QualityTab(stringResource(DownloadsR.string.improve_tab_review), !choosing, { onSelect(false) }, Modifier.weight(1f))
        QualityTab(choose, choosing, { onSelect(true) }, Modifier.weight(1f))
    }
}

@Composable
private fun QualityTab(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier.fillMaxHeight().selectable(selected, interaction, indication = null, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) colors.onBackground else colors.onSurfaceVariant,
        )
    }
}

private val TAB_INSET = 4.dp
