package dev.angel.sonora.engine.playback

import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import dagger.hilt.android.AndroidEntryPoint
import dev.angel.sonora.core.domain.config.PlaybackConfig
import dev.angel.sonora.core.domain.config.ResilienceConfig
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.backgroundScope
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.model.TrackFeatures
import dev.angel.sonora.core.domain.recommendation.Recommender
import dev.angel.sonora.core.domain.recommendation.TrackFeaturesStore
import dev.angel.sonora.core.domain.repository.Diagnostics
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.PlaybackHistoryRepository
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.streaming.AudioPreloader
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.OfflineCovers
import dev.angel.sonora.core.domain.streaming.StartupLog
import dev.angel.sonora.core.domain.streaming.StreamResolver
import dev.angel.sonora.engine.playback.auto.AutoBrowseTree
import dev.angel.sonora.engine.playback.cast.DlnaCastController
import dev.angel.sonora.engine.playback.crossfade.AutomixPolicy
import dev.angel.sonora.engine.playback.crossfade.Crossfader
import dev.angel.sonora.engine.playback.effects.AudioEffectsController
import dev.angel.sonora.engine.playback.effects.AudioSessionHolder
import dev.angel.sonora.engine.playback.effects.BitPerfectController
import dev.angel.sonora.engine.playback.route.AndroidAudioRouteMonitor
import dev.angel.sonora.engine.playback.streaming.RejectedAddressWatcher
import dev.angel.sonora.engine.playback.streaming.StartupMeter
import dev.angel.sonora.engine.playback.streaming.StreamRecovery
import dev.angel.sonora.engine.playback.streaming.StreamingMediaSource
import dev.angel.sonora.engine.playback.streaming.remoteKey
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/**
 * Reproduce en segundo plano con notificación, pantalla de bloqueo, controles de audífonos
 * y navegación para Android Auto. ExoPlayer ya reproduce sin pausas (gapless) entre pistas.
 */
@AndroidEntryPoint
class PlaybackService : MediaLibraryService() {

    @Inject lateinit var libraryRepository: LibraryRepository

    @Inject lateinit var playlistRepository: PlaylistRepository

    @Inject lateinit var historyRepository: PlaybackHistoryRepository

    @Inject lateinit var recommender: Recommender

    @Inject lateinit var trackFeatures: TrackFeaturesStore

    @Inject lateinit var playbackConfig: PlaybackConfig

    @Inject lateinit var settingsRepository: SettingsRepository

    @Inject lateinit var streamingMediaSource: StreamingMediaSource

    @Inject lateinit var streamResolver: StreamResolver

    @Inject lateinit var startupLog: StartupLog

    @Inject lateinit var audioPreloader: AudioPreloader

    @Inject lateinit var resilienceConfig: ResilienceConfig

    @Inject lateinit var networkStatus: NetworkStatus

    @Inject lateinit var offlineCovers: OfflineCovers

    @Inject lateinit var routeMonitor: AndroidAudioRouteMonitor

    @Inject lateinit var audioSession: AudioSessionHolder

    @Inject lateinit var autoTree: AutoBrowseTree

    @Inject lateinit var castController: DlnaCastController

    @Inject lateinit var diagnostics: Diagnostics

    @Inject lateinit var insights: PlaybackInsightsRecorder

    @Inject lateinit var skippedSongs: SkippedSongs

    @Inject lateinit var liveQueue: LiveQueue

    /** Resultados de las últimas búsquedas (Android Auto pide la búsqueda y luego sus páginas). */
    private val searchResults = java.util.concurrent.ConcurrentHashMap<String, List<MediaItem>>()

    /** Lo abrió ▶ con la app cerrada (audífonos, auto): Android exige que muestre su aviso en unos segundos. */
    private var openedByButton = false

    /** Un error aquí (la base o los ajustes sin responder) se anota y se pierde ese trabajo: no corta la música. */
    private val scope = backgroundScope(Dispatchers.Main)
    private var session: MediaLibrarySession? = null
    private var recorder: PlayEventRecorder? = null
    private var crossfader: Crossfader? = null

    /** "Saltar silencios" de Ajustes; lo lee el hilo que reproduce. */
    @Volatile
    private var skipSilence = false
    private var effects: AudioEffectsController? = null
    private var bitPerfect: Any? = null // BitPerfectController (Android 14+)
    private var sleepTimer: SleepTimerController? = null
    private var lastSession: LastSession? = null

    /** Lo de las canciones en línea: reintentos y precarga (StreamRecovery) y cuánto tardan en sonar (StartupMeter). */
    @OptIn(UnstableApi::class)
    private fun addStreamingListeners(player: ExoPlayer) {
        val recovery = StreamRecovery(
            player = player,
            resolver = streamResolver,
            network = networkStatus,
            scope = scope,
            playbackConfig = playbackConfig,
            resilienceConfig = resilienceConfig,
            preloader = audioPreloader,
            onSkipped = skippedSongs::add,
        )
        player.addListener(recovery)
        player.addAnalyticsListener(RejectedAddressWatcher(recovery::onAddressRejected))
        player.addListener(StartupMeter(player, startupLog))
        player.addListener(
            PlaybackDiagnostics(
                player = player,
                diagnostics = diagnostics,
                servedBy = { item ->
                    item.remoteKey()?.let { (source, id) -> streamResolver.lastServed(source, id)?.candidate?.provider?.name }
                },
                summary = { ProcessSummary.set(this, it) },
            ),
        )
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val mediaSourceFactory = streamingMediaSource.factory()
        val player = buildPlayer(mediaSourceFactory)
        addStreamingListeners(player)
        val eventRecorder = PlayEventRecorder(player, this, historyRepository, playbackConfig) {
            recommender.onPlayed(it)
        }.also { it.attach() }
        recorder = eventRecorder
        val fader = Crossfader(this, player, mediaSourceFactory, scope, eventRecorder::markNextTransitionAsCompleted).also { it.start() }
        crossfader = fader
        configureCrossfade(fader)

        // El visualizador escucha la misma sesión (cambia si el reproductor la recrea).
        audioSession.update(player.audioSessionId)
        player.addListener(
            object : Player.Listener {
                override fun onAudioSessionIdChanged(audioSessionId: Int) = audioSession.update(audioSessionId)
            },
        )
        val audioEffects = AudioEffectsController(player, { id -> trackFeatures.get(id)?.loudnessLufs }, scope, insights::effects)
            .also { it.start(player.audioSessionId) }
        effects = audioEffects
        val bitPerfectControl = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            BitPerfectController(this, player) { active ->
                audioEffects.setBitPerfect(active)
                routeMonitor.bitPerfect = active
            }.also { it.start() }
        } else {
            null
        }
        bitPerfect = bitPerfectControl
        settingsRepository.settings.map { it.audio }
            .distinctUntilChanged()
            .keepTrying(ErrorCode.PLAY_EFFECTS)
            .onEach { audio ->
                audioEffects.update(audio)
                applyOffload(player, audio.offloadActive)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) bitPerfectControl?.setEnabled(audio.bitPerfectUsb)
            }
            .launchIn(scope)

        val builder = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .setBitmapLoader(OfflineCoverBitmapLoader.create(this, offlineCovers))
        sessionActivity()?.let(builder::setSessionActivity)
        val built = builder.build().also { session = it }
        // Transmitir a la Xbox o la TV (DLNA): toma el lugar del reproductor en la sesión mientras dura.
        castController.attach(
            built,
            player,
            DlnaCastController.Hooks(
                onPlayerChanged = eventRecorder::follow,
                onCompleted = eventRecorder::markNextTransitionAsCompleted,
                stopsAfterTrack = { sleepTimer?.stopsAfterTrack == true },
                onStoppedAfterTrack = { sleepTimer?.onTrackEnded() },
            ),
        )
        startSleepTimer(built, player, fader)
        restoreLastSession(player)
    }

    /** Donde te quedaste: la cola vuelve en pausa al abrir la app. */
    private fun restoreLastSession(player: ExoPlayer) {
        liveQueue.starting()
        val last = LastSession(this, libraryRepository, liveQueue::toSave)
        lastSession = last
        scope.launch {
            // Aunque no se pueda leer la cola de antes, la de ahora sí se guarda.
            nullOnFault(ErrorCode.APP_BACKGROUND_TASK) { last.restoreInto(player) }
            last.watch(player, scope)
            liveQueue.started(player)
        }
    }

    /** El temporizador de apagado controla lo que suena de verdad (también en la Xbox) y frena el fundido. */
    private fun startSleepTimer(session: MediaSession, player: ExoPlayer, fader: Crossfader) {
        val timer = SleepTimerController(player, { session.player }, { fader.isMixing }, scope, System::currentTimeMillis) { chosen ->
            session.setSessionExtras(SleepTimerCommands.toBundle(chosen))
            fader.wake()
        }
        timer.start()
        fader.blocked = { timer.holdsTransitions }
        fader.gain = { timer.gain }
        sleepTimer = timer
    }

    /**
     * El reproductor: Hi-Res (24/32-bit) sale en coma flotante en vez de recortarse a 16-bit; el EQ va aparte
     * (DynamicsProcessing). La velocidad (0.5×–2×) la aplica el AudioTrack: el cambio de velocidad de Media3 solo
     * funciona en 16-bit.
     */
    @OptIn(UnstableApi::class)
    private fun buildPlayer(mediaSourceFactory: MediaSource.Factory): ExoPlayer {
        // Opus, AAC y MP3 salen del decodificador en 16 bits (ver LossyPcmRenderersFactory): coma flotante solo para Hi-Res.
        val renderers = LossyPcmRenderersFactory(this, skipSilence = { skipSilence })
            .setEnableAudioFloatOutput(true)
            .setEnableAudioOutputPlaybackParameters(true)
        // Arranque rápido: empieza a sonar con ~150 ms de audio en el búfer en vez de los 2.5 s por defecto.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                playbackConfig.minBuffer.inWholeMilliseconds.toInt(),
                playbackConfig.maxBuffer.inWholeMilliseconds.toInt(),
                playbackConfig.startBuffer.inWholeMilliseconds.toInt(),
                playbackConfig.rebufferBuffer.inWholeMilliseconds.toInt(),
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        return ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
            // Decodificador, formato de salida, cortes y errores de audio de cada canción, para "Reportar un problema".
            .also { it.addAnalyticsListener(insights) }
    }

    /**
     * Con offload, Media3 manda el audio comprimido al chip de audio cuando el teléfono lo admite para ese formato,
     * sin pausas entre canciones y con cambios de velocidad (Automix); si no, sigue como siempre.
     */
    @OptIn(UnstableApi::class)
    private fun applyOffload(player: ExoPlayer, enabled: Boolean) {
        val mode = if (enabled) {
            TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
        } else {
            TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
        }
        val preferences = TrackSelectionParameters.AudioOffloadPreferences.Builder()
            .setAudioOffloadMode(mode)
            .setIsGaplessSupportRequired(true)
            .setIsSpeedChangeSupportRequired(true)
            .build()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setAudioOffloadPreferences(preferences).build()
    }

    /** Fundido, Automix y silencios según los ajustes; el plan de Automix sale del análisis de cada canción. */
    private fun configureCrossfade(fader: Crossfader) {
        settingsRepository.settings
            .map { it.crossfadeSeconds * MS_PER_SECOND }
            .distinctUntilChanged()
            .keepTrying(ErrorCode.PLAY_EFFECTS)
            .onEach { fader.crossfadeMs = it }
            .launchIn(scope)
        settingsRepository.settings
            .map { it.automix }
            .distinctUntilChanged()
            .keepTrying(ErrorCode.PLAY_EFFECTS)
            .onEach { fader.automix = it }
            .launchIn(scope)
        settingsRepository.settings
            .map { it.skipSilence }
            .distinctUntilChanged()
            .keepTrying(ErrorCode.PLAY_EFFECTS)
            .onEach { skipSilence = it }
            .launchIn(scope)
        // Sin análisis de la que se va, el fundido elegido en Ajustes (o 6 s).
        fader.planner = { current, next, durationMs ->
            val fallback = fader.crossfadeMs.takeIf { it > 0 } ?: AutomixPolicy.FALLBACK_FADE_MS
            AutomixPolicy.plan(featuresOf(current), featuresOf(next), durationMs, fallback)
        }
    }

    private suspend fun featuresOf(item: MediaItem): TrackFeatures? = MediaIds.trackId(item.mediaId)?.let { trackFeatures.get(it) }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == Intent.ACTION_MEDIA_BUTTON) openedByButton = true
        return super.onStartCommand(intent, flags, startId)
    }

    /**
     * ▶ con la app cerrada y al final no hay nada que retomar (las canciones guardadas ya no existen): Media3 solo muestra
     * el aviso si algo suena, y Android cierra la app con un error si un servicio abierto así no lo muestra. Se muestra y
     * se quita enseguida.
     */
    private fun closeWithoutPlaying() {
        if (!openedByButton) return
        openedByButton = false
        val channel = NotificationChannelCompat.Builder(CLOSING_CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
            .setName(getString(androidx.media3.session.R.string.default_notification_channel_name))
            .build()
        NotificationManagerCompat.from(this).createNotificationChannel(channel)
        val notification = NotificationCompat.Builder(this, CLOSING_CHANNEL)
            .setSmallIcon(androidx.media3.session.R.drawable.media3_notification_small_icon)
            .build()
        try {
            ServiceCompat.startForeground(this, CLOSING_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (e: IllegalStateException) {
            // Android 12+: ya no se permite desde segundo plano; entonces tampoco se debía nada.
            Log.i(TAG, "Sin aviso al cerrar: ${e.javaClass.simpleName}")
        }
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        player?.let { lastSession?.save(it) }
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        castController.detach()
        sleepTimer?.release()
        sleepTimer = null
        effects?.release()
        effects = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) (bitPerfect as? BitPerfectController)?.release()
        bitPerfect = null
        crossfader?.release()
        crossfader = null
        recorder?.release()
        recorder = null
        session?.run {
            lastSession?.save(player)
            player.release()
            release()
        }
        session = null
        scope.cancel()
        liveQueue.stopped()
        super.onDestroy()
    }

    private fun sessionActivity(): PendingIntent? {
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: return null
        return PendingIntent.getActivity(
            this,
            0,
            launch,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {

        /**
         * Solo la propia app, el sistema, Android Auto, el asistente y quien tenga permiso de control de medios pueden
         * conectarse (S6, `PlaybackControllers`). La propia app puede además programar el temporizador de apagado.
         */
        @OptIn(UnstableApi::class)
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            if (controller.packageName != packageName) {
                if (!PlaybackControllers.allows(this@PlaybackService, controller)) {
                    // Solo el nombre del paquete: sirve para revisar en el teléfono si se rechazó algo que debía pasar.
                    Log.i(TAG, "Control rechazado: ${controller.packageName}")
                    return MediaSession.ConnectionResult.reject()
                }
                return super.onConnect(session, controller)
            }
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                .add(SleepTimerCommands.COMMAND)
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailableSessionCommands(commands).build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction != SleepTimerCommands.ACTION || controller.packageName != packageName) {
                return super.onCustomCommand(session, controller, customCommand, args)
            }
            sleepTimer?.set(SleepTimerCommands.fromBundle(args))
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        /** ▶ con la app cerrada ([PlaybackButtonReceiver]) o desde la tarjeta de música de Android: donde te quedaste. */
        @OptIn(UnstableApi::class)
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            val last = lastSession
            val loaded = last?.load()
            if (loaded == null) {
                if (isForPlayback) closeWithoutPlaying()
                throw UnsupportedOperationException("Nada que retomar")
            }
            if (isForPlayback) last.applyModes(loaded, mediaSession.player)
            MediaSession.MediaItemsWithStartPosition(loaded.items, loaded.index, loaded.positionMs)
        }

        /** La biblioteca solo se expone a la propia app, al sistema y a Android Auto. */
        @OptIn(UnstableApi::class)
        private fun canBrowse(browser: MediaSession.ControllerInfo): Boolean = browser.packageName == packageName ||
            browser.isTrusted ||
            browser.packageName in PlaybackControllers.TRUSTED_BROWSERS

        @OptIn(UnstableApi::class)
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            if (!canBrowse(browser)) {
                return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED))
            }
            // Android Auto: carpetas en cuadrícula, canciones en lista, y con búsqueda (también por voz).
            val extras = Bundle().apply {
                putBoolean(SEARCH_SUPPORTED, true)
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM)
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
            }
            val rootParams = LibraryParams.Builder().setExtras(extras).build()
            return Futures.immediateFuture(LibraryResult.ofItem(autoTree.root(), rootParams))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            if (!canBrowse(browser)) {
                return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED))
            }
            return scope.future { LibraryResult.ofItemList(ImmutableList.copyOf(autoTree.children(parentId).page(page, pageSize)), params) }
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> {
            if (!canBrowse(browser)) {
                return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED))
            }
            return scope.future {
                val found = autoTree.search(query).map { it.toMediaItem(MediaIds.track(it.id)) }
                if (searchResults.size >= MAX_SEARCHES) searchResults.clear()
                searchResults[query] = found
                session.notifySearchResultChanged(browser, query, found.size, params)
                LibraryResult.ofVoid()
            }
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            if (!canBrowse(browser)) {
                return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED))
            }
            return scope.future {
                val found = searchResults[query] ?: autoTree.search(query).map { it.toMediaItem(MediaIds.track(it.id)) }
                LibraryResult.ofItemList(ImmutableList.copyOf(found.page(page, pageSize)), params)
            }
        }

        /** Tocar una canción dentro de una carpeta del auto pone toda la carpeta desde ahí. */
        @OptIn(UnstableApi::class)
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            val requested = fromOutside(controller, mediaItems)
            val expanded = requested.singleOrNull()?.let { autoTree.expand(it) }
            if (expanded != null) {
                MediaSession.MediaItemsWithStartPosition(resolve(expanded.first), expanded.second, startPositionMs)
            } else {
                MediaSession.MediaItemsWithStartPosition(resolve(requested), startIndex, startPositionMs)
            }
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = scope.future { resolve(fromOutside(controller, mediaItems)).toMutableList() }

        /**
         * Una dirección de audio solo la puede dar la propia app. Los demás (Android Auto, el asistente) piden canciones
         * por su id o con una búsqueda, y los botones del sistema y los widgets no cambian la cola.
         */
        private fun fromOutside(controller: MediaSession.ControllerInfo, items: List<MediaItem>): List<MediaItem> =
            if (controller.packageName == packageName) {
                items
            } else {
                items.map { item ->
                    val metadata = item.requestMetadata.buildUpon().setMediaUri(null).build()
                    MediaItem.Builder().setMediaId(item.mediaId).setMediaMetadata(item.mediaMetadata).setRequestMetadata(metadata).build()
                }
            }

        /**
         * Completa los MediaItem que llegan sin URI: desde requestMetadata, buscando la canción por id o, si traen una
         * búsqueda ("pon Soda Stereo en Sonora"), con los resultados de esa búsqueda.
         */
        private suspend fun resolve(items: List<MediaItem>): List<MediaItem> {
            val missing = items
                .filter { it.localConfiguration == null && it.requestMetadata.mediaUri == null }
                .mapNotNull { MediaIds.trackId(it.mediaId) }
            val tracks = if (missing.isEmpty()) emptyMap() else libraryRepository.getTracks(missing).associateBy { it.id }

            return items.flatMap { item ->
                val query = item.requestMetadata.searchQuery
                when {
                    item.localConfiguration != null -> listOf(item)
                    item.requestMetadata.mediaUri != null -> listOf(item.buildUpon().setUri(item.requestMetadata.mediaUri).build())
                    !query.isNullOrBlank() -> autoTree.search(query).map { it.toMediaItem() }
                    else -> listOfNotNull(MediaIds.trackId(item.mediaId)?.let(tracks::get)?.toMediaItem())
                }
            }
        }
    }

    /** Una página de la lista para Media3 (página y tamaño que pide el navegador). */
    private fun <T> List<T>.page(page: Int, pageSize: Int): List<T> = drop((page.toLong() * pageSize).coerceIn(0, size.toLong()).toInt())
        .take(pageSize.coerceAtLeast(0))

    private companion object {
        const val MS_PER_SECOND = 1000L
        const val MAX_SEARCHES = 20

        /** El canal que ya usa Media3 para el aviso de la música: no aparece otro en los ajustes del teléfono. */
        const val CLOSING_CHANNEL = "default_channel_id"
        const val CLOSING_ID = 20_940

        /** Clave de la API de navegadores de medios: Android Auto muestra la lupa. */
        const val SEARCH_SUPPORTED = "android.media.browse.SEARCH_SUPPORTED"
        const val TAG = "PlaybackService"
    }
}

/** Puente mínimo de corrutinas a ListenableFuture (lo que pide la API de Media3). */
internal fun <T> CoroutineScope.future(block: suspend () -> T): ListenableFuture<T> {
    val result = SettableFuture.create<T>()
    launch {
        try {
            result.set(block())
        } catch (e: CancellationException) {
            result.cancel(false)
            throw e
        } catch (
            // Cualquier error debe llegar al future; si no, Media3 se queda esperando para siempre.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            result.setException(e)
        }
    }
    return result
}
