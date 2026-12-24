package dev.angel.sonora.feature.home.recap

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.Recap
import dev.angel.sonora.core.domain.model.RecapPeriod
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.EmptyState
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SkeletonLines
import dev.angel.sonora.core.ui.glass.GlassCard
import dev.angel.sonora.core.ui.glass.LiquidButton
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.core.ui.tour.TourSpot
import dev.angel.sonora.core.ui.tour.tourSpot
import dev.angel.sonora.feature.home.R as HomeR
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.launch

/** Resumen mensual y anual (plan, extras de la Fase 6). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecapRoute(onBack: () -> Unit, onOpenYear: (Int) -> Unit = {}, viewModel: RecapViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = { TopBarTitle(stringResource(HomeR.string.recap_title)) },
                navigationIcon = {
                    LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
                },
            )
        },
    ) { padding ->
        when {
            state.periods.isEmpty() && state.loading -> SkeletonLines(Modifier.padding(padding).padding(24.dp))

            state.periods.isEmpty() -> EmptyState(
                icon = Icons.Rounded.Insights,
                title = stringResource(HomeR.string.recap_empty_title),
                message = stringResource(HomeR.string.recap_empty_message),
                modifier = Modifier.padding(padding),
            )

            else -> RecapContent(state, viewModel::select, onOpenYear, Modifier.padding(padding))
        }
    }
}

@Composable
private fun RecapContent(state: RecapUiState, onSelect: (RecapPeriod) -> Unit, onOpenYear: (Int) -> Unit, modifier: Modifier = Modifier) {
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = LocalFloatingBarsPadding.current + 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "periods") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = Dimens.ScreenPadding),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.periods, key = { "${it.year}-${it.month}" }) { period ->
                    FilterChip(
                        selected = period == state.selected,
                        onClick = { onSelect(period) },
                        label = { Text(periodLabel(period, LocalLocale.current.platformLocale)) },
                    )
                }
            }
        }
        val recap = state.recap
        // Con un año elegido, se puede ver como historia ("Tu año en Surco").
        if (recap != null && recap.period.isYear && !recap.isEmpty) {
            item(key = "year_story") {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    LiquidButton(onClick = { onOpenYear(recap.period.year) }, tint = MaterialTheme.colorScheme.primary) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                        Text(stringResource(HomeR.string.year_story_open))
                    }
                }
            }
        }
        item(key = "recap") {
            when {
                recap == null || (state.loading && recap.period != state.selected) ->
                    SkeletonLines(Modifier.padding(24.dp), lines = 5)

                recap.isEmpty -> Text(
                    stringResource(HomeR.string.recap_period_empty),
                    modifier = Modifier.padding(horizontal = Dimens.ScreenPadding),
                )

                else -> ShareableRecap(recap)
            }
        }
    }
}

/**
 * La tarjeta se dibuja en una capa gráfica que también sirve para convertirla en imagen al compartir. Con [buttonInView]
 * solo se desliza la tarjeta y "Compartir" queda siempre a la vista (la pantalla debe darle un alto fijo).
 */
@Composable
internal fun ShareableRecap(recap: Recap, modifier: Modifier = Modifier, buttonInView: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()
    val chooserTitle = stringResource(HomeR.string.recap_share)
    Column(
        modifier.padding(horizontal = Dimens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(if (buttonInView) Modifier.weight(1f, fill = false).clip(PosterShape).verticalScroll(rememberScrollState()) else Modifier) {
            RecapPoster(
                recap,
                Modifier.drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                },
            )
        }
        PrimaryButton(
            onClick = { scope.launch { shareRecapImage(context, layer.toImageBitmap(), chooserTitle) } },
            modifier = Modifier.align(Alignment.CenterHorizontally),
        ) {
            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
            Text(chooserTitle)
        }
    }
}

/** Entrada desde Inicio: el mes en curso, con lo que lleva escuchado se ve al abrir. */
@Composable
fun RecapCard(onOpen: () -> Unit) {
    val today = LocalDate.now()
    val month = periodLabel(RecapPeriod(today.year, today.monthValue), LocalLocale.current.platformLocale)
    // En diciembre y enero invita a "Tu año en Surco" (al tocarla se abre la historia; ver homeScreen).
    val season = YearStory.inSeason(today)
    val title = if (season) {
        stringResource(
            HomeR.string.year_story_title,
            YearStory.yearFor(today),
        )
    } else {
        stringResource(HomeR.string.recap_title)
    }
    val message = if (season) {
        stringResource(
            HomeR.string.year_story_card_message,
        )
    } else {
        stringResource(HomeR.string.recap_card_message, month)
    }
    GlassCard(Modifier.padding(top = 24.dp).tourSpot(TourSpot.YEAR).clickable(onClick = onOpen)) {
        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (season) Icons.Rounded.AutoAwesome else Icons.Rounded.Insights,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
        }
    }
}

/** "Octubre 2026" o "2026". */
internal fun periodLabel(period: RecapPeriod, locale: Locale): String {
    val month = period.month ?: return period.year.toString()
    val name = Month.of(month).getDisplayName(TextStyle.FULL_STANDALONE, locale).replaceFirstChar { it.titlecase(locale) }
    return "$name ${period.year}"
}

/** La hora favorita como la escribe el teléfono ("22:00" o "10:00 p.m."). */
internal fun hourLabel(hour: Int, locale: Locale): String =
    LocalTime.of(hour, 0).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
