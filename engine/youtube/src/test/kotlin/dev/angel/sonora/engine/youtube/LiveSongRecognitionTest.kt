package dev.angel.sonora.engine.youtube

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.repository.SongQuery
import dev.angel.sonora.core.testing.FakeDeviceIntegrity
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.engine.streaming.artwork.OnlineArtworkSearch
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Herramienta de desarrollo, no una prueba normal: reconoce canciones reales contra Deezer, YouTube Music e iTunes.
 * Solo corre con `-Psonora.liveSongs=<archivo>` (una canción por línea: título, artista, álbum, duración en ms y
 * nombre del archivo, separados por tabulador) y escribe en `<archivo>.out` qué encontró para cada una.
 */
class LiveSongRecognitionTest {

    @Test
    fun `recognize real songs`() = runBlocking {
        val list = System.getProperty("sonora.liveSongs").orEmpty()
        assumeTrue("Sin -Psonora.liveSongs", list.isNotBlank())
        val client = OkHttpClient()
        val settings = CurrentSettings(FakeSettingsRepository(), FakeDeviceIntegrity())
        val search = OnlineArtworkSearch(client, StreamingConfig(), setOf(NewPipeProvider(client)), settings)
        var found = 0
        val report = StringBuilder()
        val lines = File(list).readLines().filter { it.isNotBlank() }
        for (line in lines) {
            val (title, artist, album, duration, file) = line.split('\t')
            val match = runCatching { search.identify(SongQuery(title, artist, album, duration.toLong())) }
            match.getOrNull()?.let { found++ }
            report.appendLine("$file\n  -> ${match.getOrElse { "ERROR $it" } ?: "sin coincidencia"}")
            delay(PAUSE_MS)
        }
        report.appendLine("Reconocidas: $found de ${lines.size}")
        File("$list.out").writeText(report.toString())
    }

    private companion object {
        const val PAUSE_MS = 300L
    }
}
