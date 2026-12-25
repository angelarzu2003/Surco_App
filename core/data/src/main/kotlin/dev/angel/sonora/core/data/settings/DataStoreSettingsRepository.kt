package dev.angel.sonora.core.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.AudioEffectsSettings
import dev.angel.sonora.core.domain.model.EqBands
import dev.angel.sonora.core.domain.model.EqPreset
import dev.angel.sonora.core.domain.model.LyricsSource
import dev.angel.sonora.core.domain.model.PerformanceMode
import dev.angel.sonora.core.domain.model.QualityProfile
import dev.angel.sonora.core.domain.model.RecommendationSettings
import dev.angel.sonora.core.domain.model.RefreshRates
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.ThemeMode
import dev.angel.sonora.core.domain.repository.SearchHistoryRepository
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.security.AeadProvider
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
class DataStoreSettingsRepository internal constructor(private val store: DataStore<StoredSettings>) :
    SettingsRepository,
    SearchHistoryRepository {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        aeadProvider: AeadProvider,
        @IoDispatcher io: CoroutineDispatcher,
    ) : this(
        DataStoreFactory.create(
            serializer = EncryptedSettingsSerializer { aeadProvider.aead },
            corruptionHandler = ReplaceFileCorruptionHandler { StoredSettings() },
            scope = CoroutineScope(io + SupervisorJob()),
            produceFile = { File(context.filesDir, SETTINGS_FILE) },
        ),
    )

    override val settings: Flow<AppSettings> = store.data.map { it.toDomain() }

    override suspend fun setThemeMode(mode: ThemeMode) {
        store.updateData { it.copy(themeMode = mode.name) }
    }

    override suspend fun setDynamicColor(enabled: Boolean) {
        store.updateData { it.copy(dynamicColor = enabled) }
    }

    override suspend fun setPastelPalette(id: String, customColor: Int?) {
        store.updateData { it.copy(pastelPalette = id, customColor = customColor ?: it.customColor) }
    }

    override suspend fun setVisualizer(enabled: Boolean) {
        store.updateData { it.copy(visualizer = enabled) }
    }

    override suspend fun setMusicFolders(uris: Set<String>) {
        store.updateData { it.copy(musicFolders = uris) }
    }

    override suspend fun setPerformanceMode(mode: PerformanceMode) {
        store.updateData { it.copy(performanceMode = mode.name) }
    }

    override suspend fun setReorderLocked(locked: Boolean) {
        store.updateData { it.copy(reorderLocked = locked) }
    }

    override suspend fun setHiddenVideos(enabled: Boolean) {
        store.updateData { it.copy(hiddenVideos = enabled) }
    }

    override suspend fun setLyricsSources(sources: List<LyricsSource>) {
        store.updateData { stored -> stored.copy(lyricsSources = sources.map { it.key }) }
    }

    override suspend fun setSkipSponsors(enabled: Boolean) {
        store.updateData { it.copy(skipSponsors = enabled) }
    }

    override suspend fun setVideoBackgroundAudio(enabled: Boolean) {
        store.updateData { it.copy(videoBackgroundAudio = enabled) }
    }

    override suspend fun setAutoBackupFolder(folder: String?) {
        store.updateData { it.copy(autoBackupFolder = folder) }
    }

    override suspend fun setRestoreOffered() {
        store.updateData { it.copy(restoreOffered = true) }
    }

    override suspend fun setPhoneAccessAsked() {
        store.updateData { it.copy(phoneAccessAsked = true) }
    }

    override suspend fun setDataFolderAsked() {
        store.updateData { it.copy(dataFolderAsked = true) }
    }

    override suspend fun setDownloadsInSonoraFolder(enabled: Boolean) {
        store.updateData { it.copy(downloadsInFolder = enabled) }
    }

    override suspend fun setHistoryInDataFolder(enabled: Boolean) {
        store.updateData { it.copy(historyInDataFolder = enabled) }
    }

    override suspend fun setAutomix(enabled: Boolean) {
        store.updateData { it.copy(automix = enabled) }
    }

    override suspend fun setSkipSilence(enabled: Boolean) {
        store.updateData { it.copy(skipSilence = enabled) }
    }

    override suspend fun setCrossfadeSeconds(seconds: Int) {
        store.updateData { it.copy(crossfadeSeconds = seconds.coerceIn(0, AppSettings.MAX_CROSSFADE_SECONDS)) }
    }

    override suspend fun setFolderExcluded(path: String, excluded: Boolean) {
        store.updateData {
            it.copy(excludedFolders = if (excluded) it.excludedFolders + path else it.excludedFolders - path)
        }
    }

    override suspend fun setFoldersExcluded(paths: Set<String>, excluded: Boolean) {
        store.updateData {
            it.copy(excludedFolders = if (excluded) it.excludedFolders + paths else it.excludedFolders - paths)
        }
    }

    override suspend fun setRefreshRate(hz: Int) {
        store.updateData { it.copy(refreshRateHz = hz) }
    }

    override suspend fun updateStreaming(transform: (StreamingSettings) -> StreamingSettings) {
        store.updateData { stored ->
            val before = stored.streaming.toDomain()
            val after = transform(before)
            // Otro servicio, otro certificado: las huellas fijadas del anterior ya no aplican.
            val pins = if (after.ytDlpUrl != before.ytDlpUrl) emptySet() else after.ytDlpPins
            stored.copy(streaming = after.copy(ytDlpPins = pins).toStored())
        }
    }

    override suspend fun updateAudio(transform: (AudioEffectsSettings) -> AudioEffectsSettings) {
        store.updateData { it.copy(audio = transform(it.audio.toDomain()).toStored()) }
    }

    override suspend fun updateRecommendations(transform: (RecommendationSettings) -> RecommendationSettings) {
        store.updateData { stored ->
            val current = stored.recommendations
            val next =
                transform(RecommendationSettings(current.historyPaused, current.onboardingDone, current.mixSources, current.languages))
            stored.copy(recommendations = StoredRecommendations(next.historyPaused, next.onboardingDone, next.mixSources, next.languages))
        }
    }

    override val recentSearches: Flow<List<String>> = store.data.map { it.recentSearches }

    override suspend fun addSearch(query: String) {
        val text = query.trim().replace(SPACES, " ")
        if (text.length < MIN_SEARCH_LENGTH) return
        store.updateData { stored ->
            if (stored.recommendations.historyPaused) return@updateData stored
            val rest = stored.recentSearches.filterNot { it.equals(text, ignoreCase = true) }
            stored.copy(recentSearches = (listOf(text) + rest).take(MAX_RECENT_SEARCHES))
        }
    }

    override suspend fun removeSearch(query: String) {
        store.updateData { it.copy(recentSearches = it.recentSearches - query) }
    }

    override suspend fun clearSearches() {
        store.updateData { it.copy(recentSearches = emptyList()) }
    }

    companion object {
        private const val MAX_RECENT_SEARCHES = 20
        private const val MIN_SEARCH_LENGTH = 2
        private val SPACES = Regex("\\s+")

        /** Cifrado con una clave que no sale del teléfono; excluido de los respaldos. */
        const val SETTINGS_FILE = "datastore/settings.enc"
    }
}

internal fun StoredSettings.toDomain(): AppSettings {
    val defaults = AppSettings()
    return AppSettings(
        themeMode = ThemeMode.entries.firstOrNull { it.name == themeMode } ?: defaults.themeMode,
        performanceMode = PerformanceMode.entries.firstOrNull { it.name == performanceMode } ?: defaults.performanceMode,
        // Cualquier frecuencia de pantalla (ahora se ofrecen las del teléfono: 30, 144…) o "la máxima" de antes.
        refreshRateHz = refreshRateHz.takeIf { it == AppSettings.REFRESH_RATE_MAX || it in RefreshRates.VALID }
            ?: defaults.refreshRateHz,
        dynamicColor = dynamicColor,
        pastelPalette = pastelPalette.ifBlank { defaults.pastelPalette },
        customColor = customColor,
        crossfadeSeconds = crossfadeSeconds.coerceIn(0, AppSettings.MAX_CROSSFADE_SECONDS),
        automix = automix,
        skipSilence = skipSilence,
        visualizer = visualizer,
        reorderLocked = reorderLocked,
        hiddenVideos = hiddenVideos,
        skipSponsors = skipSponsors,
        lyricsSources = lyricsSources?.mapNotNull { key -> LyricsSource.ONLINE.firstOrNull { it.key == key } }?.distinct()
            ?: defaults.lyricsSources,
        videoBackgroundAudio = videoBackgroundAudio,
        autoBackupFolder = autoBackupFolder,
        restoreOffered = restoreOffered,
        phoneAccessAsked = phoneAccessAsked,
        dataFolderAsked = dataFolderAsked,
        downloadsInSonoraFolder = downloadsInFolder,
        historyInDataFolder = historyInDataFolder,
        excludedFolders = excludedFolders,
        musicFolders = musicFolders,
        streaming = streaming.toDomain(),
        audio = audio.toDomain(),
        recommendations = RecommendationSettings(
            recommendations.historyPaused,
            recommendations.onboardingDone,
            recommendations.mixSources,
            recommendations.languages,
        ),
    )
}

internal fun StoredAudio.toDomain(): AudioEffectsSettings {
    val preset = EqPreset.entries.firstOrNull { it.name == preset } ?: EqPreset.FLAT
    // Ganancias guardadas solo si son válidas (10 bandas dentro del rango); si no, las del preset.
    val gains = gainsDb.takeIf { it.size == EqBands.COUNT }?.map { it.coerceIn(EqBands.MIN_DB, EqBands.MAX_DB) } ?: preset.gainsDb
    return AudioEffectsSettings(
        equalizerEnabled = equalizerEnabled,
        preset = preset,
        gainsDb = gains,
        preampDb = preampDb.coerceIn(EqBands.MIN_DB, 0f),
        normalizeVolume = normalizeVolume,
        bitPerfectUsb = bitPerfectUsb,
        batteryOffload = batteryOffload,
    )
}

internal fun AudioEffectsSettings.toStored() = StoredAudio(
    equalizerEnabled = equalizerEnabled,
    preset = preset.name,
    gainsDb = gainsDb,
    preampDb = preampDb,
    normalizeVolume = normalizeVolume,
    bitPerfectUsb = bitPerfectUsb,
    batteryOffload = batteryOffload,
)

internal fun StoredStreaming.toDomain(): StreamingSettings {
    val defaults = StreamingSettings()
    return StreamingSettings(
        audiusEnabled = audiusEnabled,
        archiveEnabled = archiveEnabled,
        ownedFlacCatalogUrl = ownedFlacCatalogUrl.trim().trimEnd('/'),
        jamendoEnabled = jamendoEnabled,
        jamendoClientId = jamendoClientId.trim(),
        acoustIdKey = acoustIdKey.trim(),
        youtubeEnabled = youtubeEnabled,
        newPipeEnabled = newPipeEnabled,
        ytDlpUrl = ytDlpUrl.trim().trimEnd('/'),
        ytDlpToken = ytDlpToken.trim(),
        ytDlpPins = ytDlpPins,
        innerTubeEnabled = innerTubeEnabled,
        publicServersAllowed = publicServersAllowed,
        downloadOnWifiOnly = downloadOnWifiOnly,
        offlineMode = offlineMode,
        cacheSizeMb = cacheSizeMb.takeIf { it in StreamingSettings.CACHE_SIZES_MB } ?: defaults.cacheSizeMb,
        downloadLimitMb = downloadLimitMb.takeIf { it in StreamingSettings.DOWNLOAD_LIMITS_MB } ?: defaults.downloadLimitMb,
        streamQuality = QualityProfile.entries.firstOrNull { it.name == streamQuality } ?: defaults.streamQuality,
        downloadQuality = QualityProfile.entries.firstOrNull { it.name == downloadQuality } ?: defaults.downloadQuality,
        encryptDownloads = encryptDownloads,
        keepTopPlayed = keepTopPlayed,
        keepLiked = keepLiked,
        keepPlaylists = keepPlaylists,
        keepWhileCharging = keepWhileCharging,
        keepExcept = keepExcept,
    )
}

internal fun StreamingSettings.toStored() = StoredStreaming(
    audiusEnabled = audiusEnabled,
    archiveEnabled = archiveEnabled,
    ownedFlacCatalogUrl = ownedFlacCatalogUrl,
    jamendoEnabled = jamendoEnabled,
    jamendoClientId = jamendoClientId,
    acoustIdKey = acoustIdKey,
    youtubeEnabled = youtubeEnabled,
    newPipeEnabled = newPipeEnabled,
    ytDlpUrl = ytDlpUrl,
    ytDlpToken = ytDlpToken,
    ytDlpPins = ytDlpPins,
    innerTubeEnabled = innerTubeEnabled,
    publicServersAllowed = publicServersAllowed,
    downloadOnWifiOnly = downloadOnWifiOnly,
    offlineMode = offlineMode,
    cacheSizeMb = cacheSizeMb,
    downloadLimitMb = downloadLimitMb,
    streamQuality = streamQuality.name,
    downloadQuality = downloadQuality.name,
    encryptDownloads = encryptDownloads,
    keepTopPlayed = keepTopPlayed,
    keepLiked = keepLiked,
    keepPlaylists = keepPlaylists,
    keepWhileCharging = keepWhileCharging,
    keepExcept = keepExcept,
)
