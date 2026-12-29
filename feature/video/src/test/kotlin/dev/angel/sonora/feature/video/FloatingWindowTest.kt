package dev.angel.sonora.feature.video

import android.graphics.Rect
import android.os.Looper
import android.util.Rational
import android.util.Size
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class FloatingWindowTest {

    private class StubPlayer(private val now: State) : SimpleBasePlayer(Looper.getMainLooper()) {
        override fun getState() = now
    }

    private fun player(
        playback: Int = Player.STATE_READY,
        wants: Boolean = true,
        silenced: Int = Player.PLAYBACK_SUPPRESSION_REASON_NONE,
    ) = StubPlayer(
        SimpleBasePlayer.State.Builder()
            .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
            .setPlaylist(listOf(SimpleBasePlayer.MediaItemData.Builder("video").setMediaItem(MediaItem.EMPTY).build()))
            .setPlaybackState(playback)
            .setPlayWhenReady(wants, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackSuppressionReason(silenced)
            .build(),
    )

    @Test
    fun `a video that plays or is about to goes on in the floating window`() {
        assertTrue(player().isUnderWay)
        assertTrue("cargando a medio video también", player(Player.STATE_BUFFERING).isUnderWay)
        assertFalse("en pausa no hay nada que seguir viendo", player(wants = false).isUnderWay)
        assertFalse("ya terminó", player(Player.STATE_ENDED).isUnderWay)
        val call = Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
        assertFalse("callado por una llamada", player(silenced = call).isUnderWay)
    }

    @Test
    fun `it shrinks from the picture, without the black bars`() {
        val screen = Size(1600, 900)
        val whole = Rect(0, 0, 1600, 900)
        assertEquals("16:9 llena la caja", whole, shrinkFrom(whole, Rational(16, 9), screen))
        assertEquals("un video vertical, solo el centro", Rect(547, 0, 1053, 900), shrinkFrom(whole, Rational(9, 16), screen))
        assertEquals("uno muy ancho, sin las franjas de arriba y abajo", Rect(0, 50, 1600, 850), shrinkFrom(whole, Rational(2, 1), screen))
    }

    @Test
    fun `from the small video it takes some of what surrounds it, or Android would show the icon of the app`() {
        val screen = Size(1080, 2400)
        val small = Rect(471, 1795, 1038, 2114)
        listOf(Rational(16, 9), Rational(9, 16), Rational(1, 1)).forEach { ratio ->
            val from = shrinkFrom(small, ratio, screen)
            assertTrue("$ratio es más grande que la ventana flotante", maxOf(from.width(), from.height()) > 598)
            assertTrue("$ratio no se sale de la pantalla", Rect(0, 0, 1080, 2400).contains(from))
            assertEquals("$ratio conserva la forma", ratio.toFloat(), from.width() / from.height().toFloat(), 0.005f)
        }
        assertTrue("el video se ve entero", shrinkFrom(small, Rational(16, 9), screen).contains(small))
    }
}
