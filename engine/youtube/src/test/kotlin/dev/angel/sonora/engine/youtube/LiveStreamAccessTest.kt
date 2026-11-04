package dev.angel.sonora.engine.youtube

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.engine.streaming.provider.InnerTubeProvider
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Herramienta de desarrollo (no corre sola): pide el audio de canciones reales de YouTube como lo hace la app y muestra
 * qué responde YouTube con cada forma de pedirlo.
 * `./gradlew :engine:youtube:testDebugUnitTest --tests '*LiveStreamAccessTest*' -Psonora.liveStream=<id1,id2>`
 */
class LiveStreamAccessTest {

    @Test
    fun `how YouTube answers each way of asking for the audio`() = runBlocking {
        val ids = System.getProperty("sonora.liveStream")?.split(',')?.filter { it.isNotBlank() }.orEmpty()
        assumeTrue("Solo a mano: -Psonora.liveStream=<ids>", ids.isNotEmpty())
        val client = OkHttpClient()
        val provider = NewPipeProvider(client)
        for (id in ids) {
            println("=== $id")
            // Videos (función oculta): las direcciones visionOS de video, pedidas con rango abierto como el reproductor.
            provider.blocking { provider.visionOsFormats(id) }.filter { it.mimeType.startsWith("video/") }.take(2).forEach { format ->
                val request = Request.Builder().url(format.url).header("Range", "bytes=0-")
                    .header("User-Agent", org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper.getVisionOsUserAgent(null))
                val code = runCatching { client.newCall(request.build()).execute().use { it.code } }.getOrElse { "error $it" }
                println("  [VIDEO] ${format.mimeType.substringBefore(';')} itag ${format.itag} -> $code")
            }
            val track = RemoteTrack(TrackSource.YOUTUBE, id, "", "", durationMs = 0)
            val started = System.nanoTime()
            val newPipe = provider.resolve(track)
            println("  Plan A NewPipe: ${(System.nanoTime() - started) / 1_000_000} ms")
            val innerStart = System.nanoTime()
            val innerTube = runCatching { InnerTubeProvider(client, StreamingConfig()).resolve(track) }
                .onFailure { println("  Plan C falló: $it") }.getOrDefault(emptyList())
            println("  Plan C InnerTube iOS: ${(System.nanoTime() - innerStart) / 1_000_000} ms")
            (newPipe.take(1) + innerTube.take(2)).forEach { candidate ->
                val clientParam = Regex("[?&]c=([^&]+)").find(candidate.url)?.groupValues?.get(1)
                println(
                    "  [${candidate.provider}] ${candidate.mimeType} ${candidate.bitrateKbps} kbps · c=$clientParam · cabeceras=${candidate.headers.keys}",
                )
                val variants = listOf(
                    "POST x0 + cabeceras" to Triple("POST", candidate.headers, true),
                    "GET + cabeceras" to Triple("GET", candidate.headers, false),
                    "GET + agente Sonora" to Triple("GET", mapOf("User-Agent" to "Sonora/0.1 (Android; ExoPlayer)"), false),
                    "POST x0 + agente Sonora" to Triple("POST", mapOf("User-Agent" to "Sonora/0.1 (Android; ExoPlayer)"), true),
                )
                for (range in listOf("bytes=0-", "bytes=0-1048575", "bytes=0-4194303", "bytes=0-10485759", "bytes=1000000-")) {
                    val request = Request.Builder().url(candidate.url).header("Range", range)
                    candidate.headers.forEach { (k, v) -> request.header(k, v) }
                    val code = runCatching { client.newCall(request.build()).execute().use { it.code } }.getOrElse { "error $it" }
                    println("    OkHttp GET $range -> $code")
                }
                // Como DefaultHttpDataSource de Media3: HttpURLConnection, rango abierto y sin compresión.
                for (post in listOf(false, true)) {
                    val connection = java.net.URL(candidate.url).openConnection() as java.net.HttpURLConnection
                    connection.instanceFollowRedirects = false
                    connection.setRequestProperty("Range", "bytes=0-")
                    connection.setRequestProperty("Accept-Encoding", "identity")
                    candidate.headers.forEach { (k, v) -> connection.setRequestProperty(k, v) }
                    if (post) {
                        connection.requestMethod = "POST"
                        connection.doOutput = true
                        connection.outputStream.use { it.write(byteArrayOf(0x78, 0)) }
                    }
                    val code = runCatching { connection.responseCode }.getOrElse { "error $it" }
                    connection.disconnect()
                    println("    HttpURLConnection ${if (post) "POST" else "GET"} rango abierto -> $code")
                }
                for ((name, variant) in variants) {
                    val (method, headers, post) = variant
                    val builder = Request.Builder().url(candidate.url).header("Range", "bytes=0-1023")
                    headers.forEach { (k, v) -> builder.header(k, v) }
                    if (post) builder.method(method, byteArrayOf(0x78, 0).toRequestBody()) else builder.get()
                    val code = try {
                        client.newCall(builder.build()).execute().use { it.code }
                    } catch (e: java.io.IOException) {
                        "error ${e.message}"
                    }
                    println("    $name -> $code")
                }
            }
        }
    }
}
