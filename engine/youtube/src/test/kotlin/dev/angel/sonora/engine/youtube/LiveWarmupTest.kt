package dev.angel.sonora.engine.youtube

import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager

/**
 * Herramienta de desarrollo (no corre sola): mide contra YouTube real cuánto tarda la primera canción del proceso con y
 * sin preparar antes el reproductor ([NewPipeProvider.prepare]). Cada corrida es un proceso nuevo, así que se compara
 * corriéndola dos veces:
 * `./gradlew :engine:youtube:testDebugUnitTest --tests '*LiveWarmupTest*' -Psonora.liveWarmup=<id1,id2>` (preparando) y
 * `-Psonora.liveWarmup=<id1,id2>,sin` (sin preparar). Con `,n` además se ensaya el descifrado del parámetro "n".
 */
class LiveWarmupTest {

    @Test
    fun `how long the first song takes with and without preparing the player`() = runBlocking {
        val args = System.getProperty("sonora.liveWarmup")?.split(',')?.filter { it.isNotBlank() }.orEmpty()
        val ids = args.filterNot { it in FLAGS }
        assumeTrue("Solo a mano: -Psonora.liveWarmup=<id1,id2>[,sin][,n]", ids.isNotEmpty())
        val provider = NewPipeProvider(OkHttpClient())

        if (SKIP in args) {
            println("WARMUP sin preparar")
        } else {
            println("WARMUP preparar: ${timed { provider.prepare() }} ms")
        }
        if (THROTTLING in args) {
            var outcome = "salió bien"
            val ms = timed {
                runCatching {
                    provider.blocking { YoutubeJavaScriptPlayerManager.getUrlWithThrottlingParameterDeobfuscated("", SAMPLE_URL) }
                }.onFailure { outcome = "falló: $it" }
            }
            println("WARMUP descifrar n de muestra: $ms ms, $outcome")
        }
        ids.forEachIndexed { index, id ->
            var formats = 0
            val ms = timed { formats = provider.resolve(RemoteTrack(TrackSource.YOUTUBE, id, "", "", durationMs = 0)).size }
            println("WARMUP canción ${index + 1} ($id): $ms ms, $formats formatos de audio")
        }
    }

    private inline fun timed(block: () -> Unit): Long {
        val started = System.nanoTime()
        block()
        return (System.nanoTime() - started) / NANOS_PER_MS
    }

    private companion object {
        const val SKIP = "sin"
        const val THROTTLING = "n"
        val FLAGS = setOf(SKIP, THROTTLING)
        const val NANOS_PER_MS = 1_000_000L

        /** Una dirección con la forma de las de YouTube; solo importa que traiga un parámetro "n" que descifrar. */
        const val SAMPLE_URL = "https://rr1---sn-example.googlevideo.com/videoplayback?expire=1&n=AbCdEfGhIjKlMnOpQr&itag=251"
    }
}
