package dev.angel.sonora.engine.streaming.provider

import dev.angel.sonora.core.domain.config.ResilienceConfig
import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.testing.FakeDeviceIntegrity
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.core.testing.FakeProviderHealthStore
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.engine.streaming.catalog.DefaultQualityOptionsFinder
import dev.angel.sonora.engine.streaming.chain.Clock
import dev.angel.sonora.engine.streaming.chain.OpenSourcePolicy
import dev.angel.sonora.engine.streaming.chain.ProviderHealth
import java.io.File
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Herramienta de desarrollo (no corre sola): busca y baja una canción FLAC real de internet. Dentro de la revisión de
 * siempre tardaba hasta 43 min y fallaba si se cortaba la red (10/12), como las otras pruebas en vivo va a mano:
 * `./gradlew :engine:streaming:testDebugUnitTest --tests '*LiveFlacIntegrationTempTest*' -Psonora.liveFlac=true`
 */
class LiveFlacIntegrationTempTest {

    @Test
    fun `FLAC quality search finds and downloads an available song`() = runBlocking {
        assumeTrue("Solo a mano: -Psonora.liveFlac=true", System.getProperty("sonora.liveFlac") == "true")
        val config = StreamingConfig()
        val settingsRepository = FakeSettingsRepository()
        val settings = CurrentSettings(settingsRepository, FakeDeviceIntegrity(), config)
        val flacFinder = FlacMusicFinderProvider()
        val provider = OwnedFlacProvider(OkHttpClient(), settings, flacFinder)
        val qualityFinder = DefaultQualityOptionsFinder(
            providers = setOf(provider),
            settings = settings,
            library = FakeLibraryRepository(),
            health = ProviderHealth(FakeProviderHealthStore(), ResilienceConfig(), Clock { 0L }),
            network = FakeNetworkStatus(),
            client = OkHttpClient(),
            config = config,
            policy = OpenSourcePolicy,
        )
        val option = requireNotNull(qualityFinder.findFlac("Always", "Panic! At The Disco", 0L).firstOrNull()) {
            "No se encontró la pista FLAC esperada"
        }
        assertEquals(ProviderId.OWNED_FLAC, option.candidate.provider)
        assertTrue(option.candidate.codec.isLossless)

        val repository = findRepositoryRoot()
        val target = File(repository, "engine")
            .resolve("streaming")
            .resolve("build")
            .resolve("live-flac-button-sample.flac")
        target.parentFile?.mkdirs() ?: error("No se pudo crear el directorio de prueba")

        val downloaded = flacFinder.downloadUrl(option.candidate.url, target)

        assertTrue(downloaded.file.length() > 0)
        assertTrue(downloaded.file.readBytes().take(4).toByteArray().contentEquals("fLaC".toByteArray()))
        assertTrue(downloaded.info != null)
        println("FLAC live guardado: ${target.absolutePath}")
        println(
            "Pista: ${option.artist} - ${option.title}; bytes=${target.length()}; " +
                "duración=${downloaded.durationMs} ms",
        )
    }

    private fun findRepositoryRoot(): File {
        var directory = File(requireNotNull(System.getProperty("user.dir"))).absoluteFile
        while (!File(directory, "settings.gradle.kts").isFile) {
            directory = directory.parentFile ?: error("No se encontró la raíz del repositorio")
        }
        return directory
    }
}
