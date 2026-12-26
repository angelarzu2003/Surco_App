package dev.angel.sonora.engine.playback.streaming

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.streaming.NoSourceLeft
import java.io.IOException
import java.net.SocketTimeoutException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Una dirección rechazada (4xx) no se pide otra vez; un corte de red o un 5xx sí. */
@RunWith(AndroidJUnit4::class)
class RejectedAddressPolicyTest {
    private val spec = DataSpec(Uri.parse("https://rr1---sn-example.googlevideo.com/videoplayback"))
    private val policy = RejectedAddressPolicy()

    private fun http(code: Int) = HttpDataSource.InvalidResponseCodeException(code, null, null, emptyMap(), spec, ByteArray(0))

    private fun retryDelay(error: IOException): Long = policy.getRetryDelayMsFor(
        LoadErrorHandlingPolicy.LoadErrorInfo(
            LoadEventInfo(0, spec, 0),
            MediaLoadData(C.DATA_TYPE_MEDIA),
            error,
            1,
        ),
    )

    @Test
    fun `an address youtube rejects goes straight to the next plan`() {
        assertEquals(C.TIME_UNSET, retryDelay(http(403)))
        assertEquals(C.TIME_UNSET, retryDelay(http(404)))
        assertEquals(C.TIME_UNSET, retryDelay(http(410)))
        assertEquals(C.TIME_UNSET, retryDelay(IOException("envuelta", http(403))))
    }

    @Test
    fun `when every source was tried the song is not asked for again`() {
        assertEquals(C.TIME_UNSET, retryDelay(NothingLeft()))
    }

    @Test
    fun `a song whose file changed is not read any further`() {
        assertEquals(C.TIME_UNSET, retryDelay(SongFileChanged()))
    }

    private class NothingLeft :
        IOException("Ningún plan"),
        NoSourceLeft

    @Test
    fun `a network cut or a server error is still retried`() {
        assertNotEquals(C.TIME_UNSET, retryDelay(SocketTimeoutException("lenta")))
        assertNotEquals(C.TIME_UNSET, retryDelay(http(503)))
    }
}
