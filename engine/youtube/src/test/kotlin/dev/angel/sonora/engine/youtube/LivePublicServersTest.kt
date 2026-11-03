package dev.angel.sonora.engine.youtube

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.testing.FakeDeviceIntegrity
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.engine.streaming.chain.OpenSourcePolicy
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import dev.angel.sonora.engine.streaming.provider.InnerTubeProvider
import dev.angel.sonora.engine.streaming.provider.InternetArchiveProvider
import dev.angel.sonora.engine.streaming.provider.PublicInstances
import dev.angel.sonora.engine.streaming.provider.YtDlpProvider
import java.io.File
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Herramienta de desarrollo: Plan B sin configurar, Plan C (YouTube directo) e Internet Archive contra los servidores reales. Solo corre con
 * `-Psonora.liveSongs=<archivo>`; escribe el resultado en `<archivo>.servers.out`.
 */
class LivePublicServersTest {

    @Test
    fun `public servers answer with playable audio`() = runBlocking {
        val list = System.getProperty("sonora.liveSongs").orEmpty()
        assumeTrue("Sin -Psonora.liveSongs", list.isNotBlank())
        val client = OkHttpClient()
        val config = StreamingConfig()
        val settings = FakeSettingsRepository()
        val current = CurrentSettings(settings, FakeDeviceIntegrity())
        val instances = PublicInstances(client, config, OpenSourcePolicy)
        val report = StringBuilder()
        val song = RemoteTrack(TrackSource.YOUTUBE, "imCd-m32oAs", "Aftermath", "Caravan Palace", durationMs = 187_000)

        suspend fun check(name: String, block: suspend () -> List<String>) {
            val result = runCatching { block() }
            report.appendLine("$name: ${result.getOrElse { "ERROR $it ← ${it.cause}" }}")
        }
        fun firstBytes(url: String, headers: Map<String, String> = emptyMap()): String = client.newCall(
            Request.Builder().url(url).header("Range", "bytes=0-1023").apply { headers.forEach { (k, v) -> header(k, v) } }.build(),
        )
            .execute().use { "HTTP ${it.code} ${it.body.contentType()} ${it.body.bytes().size} bytes" }

        check("Plan B búsqueda") {
            YtDlpProvider(client, current, settings, instances).search("caravan palace aftermath", 3).map { it.title }
        }
        check("Plan B audio") {
            val best = YtDlpProvider(client, current, settings, instances).resolve(song).first()
            listOf(best.url.take(60), "${best.mimeType} ${best.bitrateKbps} kbps", firstBytes(best.url))
        }
        check("Plan C audio") {
            val best = InnerTubeProvider(client, config).resolve(song).first()
            listOf(best.url.take(60), "${best.mimeType} ${best.bitrateKbps} kbps", firstBytes(best.url, best.headers))
        }
        val archive = InternetArchiveProvider(client, config)
        check("Internet Archive búsqueda") { archive.search("electro swing", 5).map { "${it.artist} · ${it.title}" } }
        check("Internet Archive audio") {
            val track = archive.search("electro swing", 1).first()
            val best = archive.resolve(track).first()
            listOf(best.url.take(70), best.mimeType.orEmpty(), firstBytes(best.url))
        }
        File("$list.servers.out").writeText(report.toString())
    }
}
