package dev.angel.sonora.engine.playback.streaming

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import dev.angel.sonora.core.domain.streaming.NoSourceLeft
import java.io.IOException

/**
 * Una dirección que el servidor rechaza (403, 404, 410…) no se reintenta: seguirá rechazada. Media3 la pedía tres
 * veces más (unos 5 s) antes de avisar el error; recién entonces [StreamRecovery] pedía la canción a otro plan. En un
 * teléfono, dos direcciones rechazadas seguidas hacían que la canción tardara 22–27 s en sonar (registro, 17/12).
 * Tampoco cuando la cadena ya probó todas las fuentes ([NoSourceLeft]) ni cuando la canción cambió de archivo
 * ([SongFileChanged]): hay que abrirla desde el principio.
 * Los cortes de red y los errores del servidor (5xx) sí se reintentan, como antes.
 */
@OptIn(UnstableApi::class)
internal class RejectedAddressPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        if (isPointless(loadErrorInfo.exception)) C.TIME_UNSET else super.getRetryDelayMsFor(loadErrorInfo)

    private fun isPointless(error: IOException) = isRejected(error) || nothingLeft(error) || fileChanged(error)

    companion object {
        /** El servidor contestó con un 4xx, en la excepción o en alguna de sus causas. */
        fun isRejected(error: Throwable?): Boolean = causes(error).any {
            it is HttpDataSource.InvalidResponseCodeException && it.responseCode in CLIENT_ERRORS
        }

        /** Ninguna fuente pudo con la canción. */
        fun nothingLeft(error: Throwable?): Boolean = causes(error).any { it is NoSourceLeft }

        /** Lo que se estaba leyendo es de otro archivo. */
        fun fileChanged(error: Throwable?): Boolean = causes(error).any { it is SongFileChanged }

        private fun causes(error: Throwable?): Sequence<Throwable> = generateSequence(error) { it.cause }.take(MAX_CAUSES)

        private val CLIENT_ERRORS = 400..499
        private const val MAX_CAUSES = 8
    }
}
