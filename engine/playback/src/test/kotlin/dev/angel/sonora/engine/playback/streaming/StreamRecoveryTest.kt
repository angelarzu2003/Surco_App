package dev.angel.sonora.engine.playback.streaming

import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dev.angel.sonora.core.domain.config.PlaybackConfig
import dev.angel.sonora.core.domain.config.ResilienceConfig
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.AudioPreloader
import dev.angel.sonora.core.domain.streaming.NoSourceLeft
import dev.angel.sonora.core.domain.streaming.StreamResolver
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.core.testing.FakeStreamResolver
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Cuando YouTube rechaza la dirección, el siguiente plan se pide mientras aún suena lo cargado, y una sola vez. */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class StreamRecoveryTest {
    private val song = MediaItem.Builder().setMediaId("1").setUri("sonora://youtube/PvM79DJ2PmM").build()
    private val key = TrackSource.YOUTUBE to "PvM79DJ2PmM"
    private val player = OnlinePlayer(song)
    private val network = FakeNetworkStatus()
    private val reported = mutableListOf<String?>()
    private val prepared = LinkedBlockingQueue<List<Pair<TrackSource, String>>>()

    private val resolver = object : StreamResolver by FakeStreamResolver() {
        override fun reportPlaybackFailure(source: TrackSource, sourceId: String, error: String?) {
            reported += error
        }
    }
    private val preloader = object : AudioPreloader {
        override suspend fun preload(items: List<Pair<TrackSource, String>>) {
            prepared += items
        }
    }
    private val recovery =
        StreamRecovery(player, resolver, network, CoroutineScope(Dispatchers.Unconfined), PlaybackConfig(), ResilienceConfig(), preloader)

    private fun stop() = recovery.onPlayerError(PlaybackException("403", null, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))

    @Test
    fun `a rejected address is replaced before the music stops`() {
        recovery.onAddressRejected(song)

        assertEquals(listOf<String?>("ERROR_CODE_IO_BAD_HTTP_STATUS"), reported)
        assertEquals(listOf(key), prepared.poll(WAIT_S, TimeUnit.SECONDS))
    }

    @Test
    fun `when the music does stop the new address is kept`() {
        recovery.onAddressRejected(song)
        stop()

        assertEquals("la nueva no se descarta", 1, reported.size)
        assertEquals("y se vuelve a preparar", 1, player.prepares)
    }

    @Test
    fun `if the new address is rejected too, it is replaced again`() {
        recovery.onAddressRejected(song)
        stop()
        recovery.onAddressRejected(song)
        stop()

        assertEquals(2, reported.size)
        assertEquals(2, player.prepares)
    }

    @Test
    fun `an error nobody saw coming is reported when it stops`() {
        stop()

        assertEquals(1, reported.size)
        assertEquals(1, player.prepares)
    }

    @Test
    fun `when every source was tried it gives up after one more round`() {
        repeat(3) {
            recovery.onPlayerError(PlaybackException("nada", NothingLeft(), PlaybackException.ERROR_CODE_IO_UNSPECIFIED))
        }

        assertEquals(1, player.prepares)
    }

    @Test
    fun `a song that got a new file is opened again, even without network and without blaming anyone`() {
        network.canStream.value = false

        recovery.onPlayerError(PlaybackException("otro archivo", SongFileChanged(), PlaybackException.ERROR_CODE_IO_UNSPECIFIED))

        assertEquals(1, player.prepares)
        assertEquals(emptyList<String?>(), reported)
    }

    private class NothingLeft :
        IOException("Ningún plan"),
        NoSourceLeft

    @Test
    fun `of several songs in a row that will not open only the first is told`() {
        val songs = (1..3).map { MediaItem.Builder().setMediaId("$it").setUri("content://media/$it").build() }
        val local = LocalPlayer(songs)
        val told = mutableListOf<String>()
        val recovery = StreamRecovery(
            player = local,
            resolver = resolver,
            network = network,
            scope = CoroutineScope(Dispatchers.Unconfined),
            playbackConfig = PlaybackConfig(),
            resilienceConfig = ResilienceConfig(),
            preloader = preloader,
            onSkipped = { item, _ -> told += item.mediaId },
        )
        val missing = PlaybackException("no está", null, PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)

        recovery.onPlayerError(missing)
        recovery.onPlayerError(missing)
        assertEquals("pasó dos", 2, local.index)
        assertEquals(listOf("1"), told)

        // La tercera sonó; más tarde otra no abre: es una racha nueva (y la última ya no tiene siguiente).
        recovery.onPlaybackStateChanged(Player.STATE_READY)
        local.index = 1
        recovery.onPlayerError(missing)
        assertEquals(listOf("1", "2"), told)
        recovery.onPlayerError(missing)
        assertEquals(listOf("1", "2"), told)
    }

    /** Canciones del teléfono: solo recuerda en cuál va. */
    private class LocalPlayer(private val items: List<MediaItem>) : SimpleBasePlayer(Looper.getMainLooper()) {
        var index = 0
            set(value) {
                field = value
                invalidateState()
            }

        override fun getState(): State = State.Builder()
            .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
            .setPlaylist(items.map { MediaItemData.Builder(it.mediaId).setMediaItem(it).build() })
            .setCurrentMediaItemIndex(index)
            .setPlayWhenReady(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(Player.STATE_IDLE)
            .build()

        override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> = Futures.immediateVoidFuture()

        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
            index = mediaItemIndex
            return Futures.immediateVoidFuture()
        }
    }

    @Test
    fun `without network nothing is asked`() {
        network.canStream.value = false

        recovery.onAddressRejected(song)

        assertEquals(0, reported.size)
        assertNull(prepared.poll(SHORT_WAIT_MS, TimeUnit.MILLISECONDS))
    }

    private class OnlinePlayer(private val item: MediaItem) : SimpleBasePlayer(Looper.getMainLooper()) {
        var prepares = 0

        override fun getState(): State = State.Builder()
            .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
            .setPlaylist(listOf(MediaItemData.Builder("1").setMediaItem(item).build()))
            .setPlayWhenReady(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(Player.STATE_IDLE)
            .build()

        override fun handlePrepare(): ListenableFuture<*> {
            prepares++
            return Futures.immediateVoidFuture()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> = Futures.immediateVoidFuture()

        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> =
            Futures.immediateVoidFuture()
    }

    private companion object {
        const val WAIT_S = 5L
        const val SHORT_WAIT_MS = 200L
    }
}
