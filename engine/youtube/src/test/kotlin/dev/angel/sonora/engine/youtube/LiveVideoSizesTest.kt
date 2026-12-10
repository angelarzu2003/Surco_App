package dev.angel.sonora.engine.youtube

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/**
 * Herramienta de desarrollo (no corre sola): cuánto pesa de verdad cada calidad de video de YouTube. Por cada formato
 * muestra el promedio, el pico y el tamaño exacto que declara YouTube (contentLength), para ver si el tamaño de
 * "Descargar" está bien calculado y cuánto se ahorra con AV1 frente a VP9 y H.264.
 * `./gradlew :engine:youtube:testDebugUnitTest --tests '*LiveVideoSizesTest*' -Psonora.liveVideos=<ids o "buscar:texto">`
 */
class LiveVideoSizesTest {

    @Test
    fun `real size of each YouTube video quality`() = runBlocking {
        val arg = System.getProperty("sonora.liveVideos").orEmpty()
        assumeTrue("Solo a mano: -Psonora.liveVideos=<ids> o buscar:<texto>", arg.isNotBlank())
        val provider = NewPipeProvider(OkHttpClient())
        val ids = if (arg.startsWith("buscar:")) {
            provider.blocking {
                val extractor = ServiceList.YouTube.getSearchExtractor(
                    arg.removePrefix("buscar:"),
                    listOf(YoutubeSearchQueryHandlerFactory.VIDEOS),
                    "",
                )
                extractor.fetchPage()
                extractor.initialPage.items.filterIsInstance<StreamInfoItem>()
                    .filter { it.duration in LONG_SECONDS }
                    .take(MAX_VIDEOS)
                    .mapNotNull { Regex("v=([A-Za-z0-9_-]{11})").find(it.url)?.groupValues?.get(1) }
            }
        } else {
            arg.split(',').filter { it.isNotBlank() }
        }
        for (id in ids) {
            val info = provider.blocking { StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$id") }
            val minutes = info.duration / SECONDS_PER_MINUTE.toDouble()
            println("=== $id · ${"%.1f".format(minutes)} min · ${info.name.take(60)}")
            val streams = info.videoOnlyStreams.filter { it.height >= MIN_HEIGHT }.sortedWith(compareBy({ -it.height }, { it.codec }))
            streams.forEach { s ->
                val item = s.itagItem
                val average = item?.averageBitrate?.takeIf { it > 0 }
                val peak = s.bitrate.takeIf { it > 0 }
                val exact = item?.contentLength?.takeIf { it > 0 }
                println(
                    "  ${s.height}p${s.fps} ${s.codec.orEmpty().take(12).padEnd(12)} itag ${s.itag}" +
                        " · promedio ${mbps(average)} · pico ${mbps(peak)}" +
                        " · estimado ${gb(average, info.duration)} · exacto ${exact?.let { "%.2f GB".format(it / 1e9) } ?: "—"}",
                )
            }
            info.audioStreams.sortedByDescending { it.averageBitrate }.take(3).forEach { a ->
                val exact = a.itagItem?.contentLength?.takeIf { it > 0 }
                val size = exact?.let { "%.0f MB".format(it / 1e6) } ?: "—"
                println("  audio ${a.format?.mimeType} ${a.averageBitrate} kbps · exacto $size")
            }
        }
    }

    private fun mbps(bitsPerSecond: Int?) = bitsPerSecond?.let { "%.1f Mbit/s".format(it / 1e6) } ?: "—"

    private fun gb(bitsPerSecond: Int?, seconds: Long) = bitsPerSecond?.let { "%.2f GB".format(it / 8.0 * seconds / 1e9) } ?: "—"

    private companion object {
        val LONG_SECONDS = 25L * 60..70L * 60
        const val MAX_VIDEOS = 3
        const val MIN_HEIGHT = 1080
        const val SECONDS_PER_MINUTE = 60
    }
}
