package dev.angel.sonora.feature.tidal

import android.app.Application
import com.tidal.sdk.auth.TidalAuth
import com.tidal.sdk.auth.model.AuthConfig
import com.tidal.sdk.auth.model.LoginConfig
import com.tidal.sdk.eventproducer.EventProducer
import com.tidal.sdk.eventproducer.model.ConsentCategory
import com.tidal.sdk.eventproducer.model.EventsConfig
import com.tidal.sdk.player.Player
import com.tidal.sdk.player.common.model.AssetPresentation
import com.tidal.sdk.player.common.model.AudioQuality
import com.tidal.sdk.player.common.model.MediaProduct
import com.tidal.sdk.player.common.model.ProductType
import com.tidal.sdk.player.playbackengine.model.Event
import com.tidal.sdk.player.playbackengine.model.PlaybackContext
import com.tidal.sdk.player.playbackengine.model.PlaybackState
import dev.angel.sonora.core.domain.config.StreamingConfig
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Adaptador del SDK oficial: es lo único de Surco que lo conoce. Nada se crea hasta abrir la pantalla de TIDAL. */
@Singleton
class SdkTidal @Inject constructor(private val application: Application, private val config: StreamingConfig) :
    TidalAccount,
    TidalPlayer {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val auth by lazy {
        TidalAuth.getInstance(
            AuthConfig(clientId = config.tidalClientId, credentialsKey = CREDENTIALS_KEY, scopes = SCOPES),
            application,
        )
    }
    private var player: Player? = null

    private val _playback = MutableStateFlow(TidalPlayback())
    override val playback: StateFlow<TidalPlayback> = _playback.asStateFlow()

    override val available: Boolean get() = config.tidalClientId.isNotBlank()

    override suspend fun isLoggedIn(): Boolean = withContext(Dispatchers.IO) { available && auth.credentialsProvider.isUserLoggedIn() }

    override fun loginUrl(): String = auth.auth.initializeLogin(REDIRECT_URI, LoginConfig()).toString()

    override suspend fun finishLogin(query: String): Boolean = withContext(Dispatchers.IO) { auth.auth.finalizeLogin(query).isSuccess }

    override suspend fun logout() {
        stop()
        player?.release()
        player = null
        withContext(Dispatchers.IO) { auth.auth.logout() }
    }

    /** El permiso temporal para la API; lo renueva el SDK. Null si no hay sesión. */
    suspend fun token(): String? = withContext(Dispatchers.IO) { auth.credentialsProvider.getCredentials().successData?.token }

    override fun play(track: TidalTrack, next: TidalTrack?) {
        val engine = engine()
        _playback.value = TidalPlayback(trackId = track.id, loading = true)
        engine.load(product(track))
        engine.setNext(next?.let(::product))
        engine.play()
    }

    override fun setNext(track: TidalTrack?) {
        player?.playbackEngine?.setNext(track?.let(::product))
    }

    override fun toggle() {
        val engine = player?.playbackEngine ?: return
        if (engine.playbackState == PlaybackState.PLAYING ||
            engine.playbackState == PlaybackState.STALLED
        ) {
            engine.pause()
        } else {
            engine.play()
        }
    }

    override fun seek(positionMs: Long) {
        player?.playbackEngine?.seek(positionMs.toFloat())
    }

    override fun positionMs(): Long = ((player?.playbackEngine?.assetPosition ?: 0f) * MS_PER_SECOND).toLong()

    override fun stop() {
        player?.playbackEngine?.reset()
        _playback.value = TidalPlayback()
    }

    private fun engine() = (player ?: createPlayer().also { player = it }).playbackEngine

    private fun createPlayer(): Player {
        // TIDAL exige avisar de cada reproducción (así paga a los artistas); lo demás va bloqueado.
        val events = EventProducer.getInstance(
            credentialsProvider = auth.credentialsProvider,
            config = EventsConfig(EVENTS_MAX_BYTES, setOf(ConsentCategory.PERFORMANCE, ConsentCategory.TARGETING), APP_VERSION),
            context = application,
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        )
        val created = Player(application, auth.credentialsProvider, events.eventSender, version = APP_VERSION)
        created.playbackEngine.streamingWifiAudioQuality = AudioQuality.HI_RES_LOSSLESS
        created.playbackEngine.streamingCellularAudioQuality = AudioQuality.LOSSLESS
        scope.launch { created.playbackEngine.events.collect(::onEvent) }
        return created
    }

    private fun onEvent(event: Event) {
        when (event) {
            is Event.MediaProductTransition -> _playback.update {
                TidalPlayback(event.mediaProduct.productId, playing = it.playing, quality = qualityOf(event.playbackContext))
            }

            is Event.PlaybackQualityChanged -> _playback.update { it.copy(quality = qualityOf(event.playbackContext)) }

            is Event.PlaybackStateChange -> _playback.update {
                it.copy(
                    playing = event.playbackState == PlaybackState.PLAYING,
                    loading = event.playbackState == PlaybackState.STALLED,
                )
            }

            is Event.StreamingPrivilegesRevoked -> _playback.update { it.copy(playing = false, problem = TidalProblem.OTHER_DEVICE) }

            is Event.Error -> _playback.update { it.copy(playing = false, loading = false, problem = problemOf(event)) }

            else -> Unit
        }
    }

    private fun product(track: TidalTrack) = MediaProduct(ProductType.TRACK, track.id)

    private companion object {
        const val CREDENTIALS_KEY = "surco-tidal"
        const val REDIRECT_URI = "surco://tidal-login"
        const val EVENTS_MAX_BYTES = 1_000_000
        const val APP_VERSION = "1.0"
        const val MS_PER_SECOND = 1000f

        /** Solo lo necesario: escuchar y buscar; `user.read` por el país del catálogo. */
        val SCOPES = setOf("playback", "search.read", "user.read")
    }
}

internal fun qualityOf(context: PlaybackContext): TidalQuality {
    val track = context as? PlaybackContext.Track
    return TidalQuality(
        codec = track?.audioCodec,
        bitDepth = track?.audioBitDepth,
        sampleRate = track?.audioSampleRate,
        preview = context.assetPresentation == AssetPresentation.PREVIEW,
    )
}

internal fun problemOf(error: Event.Error): TidalProblem = when (error) {
    is Event.Error.ContentNotAvailableForSubscription, is Event.Error.NotAllowed -> TidalProblem.SUBSCRIPTION
    is Event.Error.ContentNotAvailableInLocation -> TidalProblem.REGION
    is Event.Error.Network, is Event.Error.Retryable -> TidalProblem.NETWORK
    else -> TidalProblem.OTHER
}
