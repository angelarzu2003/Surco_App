package dev.angel.sonora.feature.video

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import dev.angel.sonora.core.domain.streaming.YouTubeStreamHeaders

/**
 * Pide cada trozo de YouTube como lo pide la app de NewPipe: con las cabeceras del cliente que firmó la URL
 * ([YouTubeStreamHeaders]) y, para el audio y video (`/videoplayback`), con POST y el cuerpo "x\0" que manda el
 * reproductor de YouTube. Con el agente fijo "Sonora" y GET, la mayoría respondía 403 y el video no arrancaba.
 * Lo que no es de YouTube (subtítulos, otras fuentes) pasa sin cambios.
 */
@OptIn(UnstableApi::class)
internal class YouTubeRequestDataSource(private val upstream: DataSource, private val headers: YouTubeStreamHeaders) : DataSource {

    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long = upstream.open(adapt(dataSpec))

    private fun adapt(spec: DataSpec): DataSpec {
        val extra = headers.forUrl(spec.uri.toString())
        if (extra.isEmpty()) return spec
        val builder = spec.buildUpon().setHttpRequestHeaders(spec.httpRequestHeaders + extra)
        if (spec.httpMethod == DataSpec.HTTP_METHOD_GET && spec.uri.path?.startsWith(PLAYBACK_PATH) == true) {
            builder.setHttpMethod(DataSpec.HTTP_METHOD_POST).setHttpBody(POST_BODY)
        }
        return builder.build()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = upstream.read(buffer, offset, length)

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() = upstream.close()

    class Factory(private val upstream: DataSource.Factory, private val headers: YouTubeStreamHeaders) : DataSource.Factory {
        override fun createDataSource(): DataSource = YouTubeRequestDataSource(upstream.createDataSource(), headers)
    }

    private companion object {
        const val PLAYBACK_PATH = "/videoplayback"
        val POST_BODY = byteArrayOf(0x78, 0)
    }
}
