package dev.angel.sonora.engine.youtube

import java.io.File
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Herramienta de desarrollo: lee listas reales desde su enlace. Solo corre con `-Psonora.liveSongs=<archivo>` (usa la
 * misma propiedad que [LiveSongRecognitionTest]); los enlaces van en `<archivo>.links`, uno por línea, y el resultado
 * en `<archivo>.links.out`.
 */
class LiveLinkPlaylistTest {

    @Test
    fun `read real playlists`() = runBlocking {
        val list = System.getProperty("sonora.liveSongs").orEmpty()
        assumeTrue("Sin -Psonora.liveSongs", list.isNotBlank() && File("$list.links").isFile)
        val client = OkHttpClient()
        val reader = LinkPlaylistReader(client, NewPipeProvider(client))
        val report = StringBuilder()
        File("$list.links").readLines().filter { it.isNotBlank() }.forEach { link ->
            val result = runCatching { reader.read(link) { _, _ -> } }
            result.onSuccess { playlist ->
                report.appendLine("$link\n  \"${playlist.name}\": ${playlist.found.size} de ${playlist.total}")
                playlist.found.take(SHOWN).forEach {
                    report.appendLine("   - ${it.artist} · ${it.title} (${it.durationMs / 1000} s) ${it.sourceId}")
                }
            }.onFailure { report.appendLine("$link\n  ERROR $it") }
        }
        File("$list.links.out").writeText(report.toString())
    }

    private companion object {
        const val SHOWN = 8
    }
}
