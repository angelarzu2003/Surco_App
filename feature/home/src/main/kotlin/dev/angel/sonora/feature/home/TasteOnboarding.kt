package dev.angel.sonora.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.TasteSeed
import dev.angel.sonora.core.domain.recommendation.Recommender
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.SonoraTextField
import dev.angel.sonora.core.ui.format.genreLabel
import dev.angel.sonora.core.ui.glass.GlassChip
import dev.angel.sonora.core.ui.glass.LiquidButton
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.home.R as HomeR
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class OnboardingUiState(
    /** Artistas de tu biblioteca (los que más canciones tienen) y los que escribiste. */
    val artists: List<String> = emptyList(),
    val selectedArtists: Set<String> = emptySet(),
    val selectedGenres: Set<ExploreGenre> = emptySet(),
)

/** Arranque en frío (plan): elegir 3–5 artistas y géneros favoritos. */
@HiltViewModel
class TasteOnboardingViewModel @Inject constructor(library: LibraryRepository, private val recommender: Recommender) :
    ViewModel(screenScope()) {

    private val typed = MutableStateFlow<List<String>>(emptyList())
    private val artists = MutableStateFlow<Set<String>>(emptySet())
    private val genres = MutableStateFlow<Set<ExploreGenre>>(emptySet())

    init {
        // Lo elegido antes aparece marcado ("Cambiar mis gustos" en Tus datos).
        viewModelScope.launch {
            val seeds = recommender.observeSummary().first().seeds
            artists.value = seeds.filter { it.kind == TasteSeed.Kind.ARTIST }.map { it.value }.toSet()
            typed.value = artists.value.toList()
            genres.value =
                seeds.filter { it.kind == TasteSeed.Kind.GENRE }.mapNotNull { seed ->
                    ExploreGenre.entries.firstOrNull {
                        it.name ==
                            seed.value
                    }
                }.toSet()
        }
    }

    private val libraryArtists = library.observeArtists().map { list ->
        list.filter { it.name.isNotBlank() }.sortedByDescending { it.trackCount }.take(MAX_SUGGESTED).map { it.name }
    }

    val uiState: StateFlow<OnboardingUiState> = combine(libraryArtists, typed, artists, genres) { suggested, typed, selected, genres ->
        OnboardingUiState((typed + suggested).distinctBy { it.lowercase() }, selected, genres)
    }.keepTrying().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), OnboardingUiState())

    fun toggleArtist(name: String) {
        artists.value = if (name in artists.value) artists.value - name else artists.value + name
    }

    fun addArtist(name: String) {
        val clean = name.trim().takeIf { it.isNotEmpty() } ?: return
        typed.value = listOf(clean) + typed.value.filterNot { it.equals(clean, ignoreCase = true) }
        artists.value += clean
    }

    fun toggleGenre(genre: ExploreGenre) {
        genres.value = if (genre in genres.value) genres.value - genre else genres.value + genre
    }

    /** Omitir guarda una lista vacía: no vuelve a preguntar y el perfil se arma con lo que escuches. */
    fun save(skip: Boolean, onDone: () -> Unit) {
        // Un segundo toque mientras se guarda no lanza otro guardado (ni vuelve atrás dos veces).
        if (saving) return
        saving = true
        val seeds = if (skip) {
            emptyList()
        } else {
            artists.value.map { TasteSeed(TasteSeed.Kind.ARTIST, it) } + genres.value.map { TasteSeed(TasteSeed.Kind.GENRE, it.name) }
        }
        viewModelScope.launch {
            try {
                recommender.saveSeeds(seeds)
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                // Aunque falle el guardado, la pantalla no se queda trabada.
                Faults.note(ErrorCode.RECO_ONBOARDING, e)
            }
            onDone()
        }
    }

    private var saving = false

    private companion object {
        const val MAX_SUGGESTED = 24
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TasteOnboardingRoute(onBack: () -> Unit, viewModel: TasteOnboardingViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var artistInput by rememberSaveable { mutableStateOf("") }
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                title = { TopBarTitle(stringResource(HomeR.string.onboarding_title)) },
                navigationIcon = {
                    LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
                },
                actions = {
                    TextButton(onClick = { viewModel.save(skip = true, onBack) }) { Text(stringResource(HomeR.string.onboarding_skip)) }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(
                start = Dimens.ScreenPadding,
                end = Dimens.ScreenPadding,
                bottom =
                    LocalFloatingBarsPadding.current + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Text(
                    stringResource(HomeR.string.onboarding_hint),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(HomeR.string.onboarding_genres), style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ExploreGenre.entries.forEach { genre ->
                            GlassChip(selected = genre in state.selectedGenres, onClick = {
                                viewModel.toggleGenre(genre)
                            }, label = genreLabel(genre))
                        }
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(HomeR.string.onboarding_artists), style = MaterialTheme.typography.titleMedium)
                    SonoraTextField(
                        value = artistInput,
                        onValueChange = { artistInput = it },
                        label = { Text(stringResource(HomeR.string.onboarding_add_artist)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            viewModel.addArtist(artistInput)
                            artistInput = ""
                        }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.artists.forEach { artist ->
                            GlassChip(selected = artist in state.selectedArtists, onClick = {
                                viewModel.toggleArtist(artist)
                            }, label = artist)
                        }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    LiquidButton(onClick = { viewModel.save(skip = false, onBack) }) {
                        Text(stringResource(HomeR.string.onboarding_save))
                    }
                }
            }
        }
    }
}
