package dev.angel.sonora.engine.playback

import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dev.angel.sonora.core.domain.config.PlaybackConfig
import dev.angel.sonora.core.domain.model.ImportedPlay
import dev.angel.sonora.core.domain.model.PlayEndReason
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.PlaybackHistoryRepository
import java.time.Duration
import java.util.Collections
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@UnstableApi
@RunWith(AndroidJUnit4::class)
class PlayEventRecorderTest {

    private val ids = listOf(MediaIds.queueInstance(TrackId(1)), MediaIds.queueInstance(TrackId(2)))
    private val events: MutableList<PlayEvent> = Collections.synchronizedList(mutableListOf())
    private val history = object : PlaybackHistoryRepository {
        override suspend fun record(event: PlayEvent) {
            events += event
        }

        override suspend fun importPlays(plays: List<ImportedPlay>): Int = 0
    }

    @Test
    fun `a song that starts on the phone and ends on the Xbox counts as one complete listen`() {
        val phone = TestPlayer(ids).apply { set(playing = true) }
        val xbox = TestPlayer(ids)
        val recorder = PlayEventRecorder(phone, ApplicationProvider.getApplicationContext(), history, PlaybackConfig())
        recorder.attach()
        idle(Duration.ofSeconds(20))

        // Empieza a transmitir: el teléfono se detiene y suena en la Xbox.
        recorder.follow(xbox)
        phone.set(playing = false)
        xbox.set(playing = true)
        idle(Duration.ofSeconds(100))

        // Termina allá y pasa sola a la siguiente.
        recorder.markNextTransitionAsCompleted()
        xbox.set(index = 1)
        idle(Duration.ZERO)

        val event = awaitEvent()
        assertEquals(TrackId(1), event.trackId)
        assertEquals(PlayEndReason.COMPLETED, event.endReason)
        // 20 s en el teléfono + 100 s en la Xbox, sin contar dos veces ni perder lo de antes.
        assertTrue("escuchó ${event.listenedMs} ms", event.listenedMs in 119_000L..121_000L)
    }

    @Test
    fun `skipping on the Xbox is a skip`() {
        val xbox = TestPlayer(ids).apply { set(playing = true) }
        val recorder = PlayEventRecorder(TestPlayer(ids), ApplicationProvider.getApplicationContext(), history, PlaybackConfig())
        recorder.attach()
        recorder.follow(xbox)
        idle(Duration.ofSeconds(30))

        xbox.set(index = 1)
        idle(Duration.ZERO)

        assertEquals(PlayEndReason.SKIPPED, awaitEvent().endReason)
    }

    @Test
    fun `the last song of the queue counts as complete, and playing it again is another listen`() {
        val phone = TestPlayer(ids).apply { set(index = 1, playing = true) }
        val recorder = PlayEventRecorder(phone, ApplicationProvider.getApplicationContext(), history, PlaybackConfig())
        recorder.attach()
        idle(Duration.ofSeconds(100))

        phone.set(state = Player.STATE_ENDED)
        idle(Duration.ZERO)
        val first = awaitEvent()
        assertEquals(TrackId(2), first.trackId)
        assertEquals(PlayEndReason.COMPLETED, first.endReason)

        phone.set(state = Player.STATE_READY)
        idle(Duration.ofSeconds(40))
        phone.set(index = 0)
        idle(Duration.ZERO)
        val second = awaitEvent(2)
        assertEquals(TrackId(2), second.trackId)
        assertEquals(PlayEndReason.SKIPPED, second.endReason)
        assertTrue("solo lo de la segunda vez: ${second.listenedMs} ms", second.listenedMs in 39_000L..41_000L)
    }

    @Test
    fun `a listen starts when it sounds, not when yesterday's queue comes back`() {
        var clock = 1_000L
        val phone = TestPlayer(ids)
        val recorder = PlayEventRecorder(phone, ApplicationProvider.getApplicationContext(), history, PlaybackConfig(), { clock })
        recorder.attach()
        clock = 9_000_000L
        phone.set(playing = true)
        idle(Duration.ofSeconds(60))
        clock = 9_060_000L
        phone.set(index = 1)
        idle(Duration.ZERO)
        assertEquals(9_000_000L, awaitEvent().startedAtMs)
    }

    private fun idle(duration: Duration) = shadowOf(Looper.getMainLooper()).idleFor(duration)

    private fun awaitEvent(number: Int = 1): PlayEvent = runBlocking {
        withTimeout(5_000) {
            while (events.size < number) delay(10)
        }
        events[number - 1]
    }

    /** Un reproductor mínimo: una cola fija, la canción actual y si suena. */
    private class TestPlayer(ids: List<String>) : SimpleBasePlayer(Looper.getMainLooper()) {
        private val playlist = ids.map { id ->
            MediaItemData.Builder(id).setMediaItem(MediaItem.Builder().setMediaId(id).build()).build()
        }
        private var index = 0
        private var playing = false
        private var state = Player.STATE_READY

        fun set(index: Int = this.index, playing: Boolean = this.playing, state: Int = this.state) {
            this.index = index
            this.playing = playing
            this.state = state
            invalidateState()
        }

        override fun getState(): State = State.Builder()
            .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
            .setPlaylist(playlist)
            .setCurrentMediaItemIndex(index)
            .setPlayWhenReady(playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(state)
            .build()

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> = Futures.immediateVoidFuture()
    }
}
