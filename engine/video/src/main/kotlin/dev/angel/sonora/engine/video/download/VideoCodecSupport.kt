package dev.angel.sonora.engine.video.download

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import androidx.annotation.RequiresApi

/** Qué formatos de video puede descargar este teléfono. */
object VideoCodecSupport {

    /**
     * AV1 se descarga si Android puede meterlo en un MP4 (desde Android 14) y el teléfono lo reproduce con su chip:
     * con el decodificador de software, un 1440p se traba y gasta mucha batería. Se calcula una vez.
     */
    val av1Downloads: Boolean by lazy {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && hardwareDecoder(MediaFormat.MIMETYPE_VIDEO_AV1)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun hardwareDecoder(mime: String): Boolean = runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            !info.isEncoder && info.isHardwareAccelerated && info.supportedTypes.any { it.equals(mime, ignoreCase = true) } &&
                info.supports1440p(mime)
        }
    }.getOrDefault(false)

    private fun MediaCodecInfo.supports1440p(mime: String): Boolean =
        getCapabilitiesForType(mime).videoCapabilities?.isSizeSupported(QHD_WIDTH, QHD_HEIGHT) ?: false

    private const val QHD_WIDTH = 2560
    private const val QHD_HEIGHT = 1440
}
