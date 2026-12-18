package dev.angel.sonora.engine.playback.streaming

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * Una dirección que el servidor rechaza (403, 404, 410…) no se reintenta: seguirá rechazada. Media3 la pedía tres
 * veces más (unos 5 s) antes de avisar el error; recién entonces [StreamRecovery] pedía la canción a otro plan. En un
 * teléfono, dos direcciones rechazadas seguidas hacían que la canción tardara 22–27 s en sonar (registro, 17/12).
 * Los cortes de red y los errores del servidor (5xx) sí se reintentan, como antes.
 */
@OptIn(UnstableApi::class)
internal class RejectedAddressPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        if (isRejected(loadErrorInfo.exception)) C.TIME_UNSET else super.getRetryDelayMsFor(loadErrorInfo)

    companion object {
        /** El servidor contestó con un 4xx, en la excepción o en alguna de sus causas. */
        fun isRejected(error: Throwable?): Boolean = generateSequence(error) { it.cause }.take(MAX_CAUSES).any {
            it is HttpDataSource.InvalidResponseCodeException && it.responseCode in CLIENT_ERRORS
        }

        private val CLIENT_ERRORS = 400..499
        private const val MAX_CAUSES = 8
    }
}
