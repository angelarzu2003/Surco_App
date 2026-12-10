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

    private fun idle(duration: Duration) = shadowOf(Looper.getMainLooper()).idleFor(duration)

    private fun awaitEvent(): PlayEvent = runBlocking {
        withTimeout(5_000) {
            while (events.isEmpty()) delay(10)
        }
        events.first()
    }

    /** Un reproductor mínimo: una cola fija, la canción actual y si suena. */
    private class TestPlayer(ids: List<String>) : SimpleBasePlayer(Looper.getMainLooper()) {
        private val playlist = ids.map { id ->
            MediaItemData.Builder(id).setMediaItem(MediaItem.Builder().setMediaId(id).build()).build()
        }
        private var index = 0
        private var playing = false

        fun set(index: Int = this.index, playing: Boolean = this.playing) {
            this.index = index
            this.playing = playing
            invalidateState()
        }

        override fun getState(): State = State.Builder()
            .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
            .setPlaylist(playlist)
            .setCurrentMediaItemIndex(index)
            .setPlayWhenReady(playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(Player.STATE_READY)
            .build()

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> = Futures.immediateVoidFuture()
    }
}
