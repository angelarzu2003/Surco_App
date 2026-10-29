package dev.angel.sonora.core.data.settings

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.PredefinedAeadParameters
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.ThemeMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EncryptedSettingsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun newAead(): Aead {
        AeadConfig.register()
        return KeysetHandle.newBuilder()
            .addEntry(KeysetHandle.generateEntryFromParameters(PredefinedAeadParameters.AES256_GCM).withRandomId().makePrimary())
            .build()
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    private fun TestScope.repository(file: File, aead: Aead) = DataStoreSettingsRepository(
        DataStoreFactory.create(
            serializer = EncryptedSettingsSerializer { aead },
            corruptionHandler = ReplaceFileCorruptionHandler { StoredSettings() },
            scope = backgroundScope,
            produceFile = { file },
        ),
    )

    @Test
    fun `settings round trip and the file is not readable as text`() = runTest {
        val aead = newAead()
        val serializer = EncryptedSettingsSerializer { aead }
        val settings = StoredSettings(themeMode = "LIGHT", crossfadeSeconds = 6, excludedFolders = setOf("Music/Secret/"))

        val bytes = ByteArrayOutputStream().also { serializer.writeTo(settings, it) }.toByteArray()
        assertFalse(bytes.decodeToString().contains("Secret"))
        assertEquals(settings, serializer.readFrom(ByteArrayInputStream(bytes)))
    }

    @Test(expected = CorruptionException::class)
    fun `a file encrypted with another key is reported as corrupt`() = runTest {
        val bytes = ByteArrayOutputStream().also { EncryptedSettingsSerializer { newAead() }.writeTo(StoredSettings(), it) }
        EncryptedSettingsSerializer { newAead() }.readFrom(ByteArrayInputStream(bytes.toByteArray()))
    }

    @Test
    fun `defaults are dark theme without crossfade`() = runTest {
        val settings = repository(tmp.newFile("a.enc").also { it.delete() }, newAead()).settings.first()
        assertEquals(AppSettings(), settings)
        assertEquals(ThemeMode.DARK, settings.themeMode)
    }

    @Test
    fun `changes persist across instances and crossfade is clamped`() = runTest {
        val aead = newAead()
        val file = File(tmp.root, "settings.enc")
        val first = repository(file, aead)
        first.setThemeMode(ThemeMode.LIGHT)
        first.setCrossfadeSeconds(30)
        first.setFolderExcluded("Music/Podcasts/", excluded = true)
        first.setFolderExcluded("Music/Audiolibros/", excluded = true)
        first.setFolderExcluded("Music/Audiolibros/", excluded = false)

        assertEquals(ThemeMode.LIGHT, first.settings.first().themeMode)
        // Se lee el archivo directamente: confirma que quedó guardado (y cifrado) en disco.
        val reopened = EncryptedSettingsSerializer { aead }.readFrom(file.inputStream()).toDomain()
        assertEquals(ThemeMode.LIGHT, reopened.themeMode)
        assertEquals(AppSettings.MAX_CROSSFADE_SECONDS, reopened.crossfadeSeconds)
        assertEquals(setOf("Music/Podcasts/"), reopened.excludedFolders)
    }

    @Test
    fun `unknown theme values fall back to the default`() {
        assertEquals(ThemeMode.DARK, StoredSettings(themeMode = "NEON").toDomain().themeMode)
        assertEquals(0, StoredSettings(crossfadeSeconds = -4).toDomain().crossfadeSeconds)
    }

    @Test
    fun `recent searches are newest first, unique, trimmed and not kept while history is paused`() = runTest {
        val repo = repository(File(tmp.root, "searches.enc"), newAead())
        repo.addSearch("  luz   de neón ")
        repo.addSearch("marea")
        repo.addSearch("LUZ DE NEÓN")
        repo.addSearch("x")
        assertEquals(listOf("LUZ DE NEÓN", "marea"), repo.recentSearches.first())

        repo.updateRecommendations { it.copy(historyPaused = true) }
        repo.addSearch("faros")
        assertEquals(listOf("LUZ DE NEÓN", "marea"), repo.recentSearches.first())

        repo.removeSearch("marea")
        assertEquals(listOf("LUZ DE NEÓN"), repo.recentSearches.first())
        repo.clearSearches()
        assertEquals(emptyList<String>(), repo.recentSearches.first())
    }

    @Test
    fun `the pink theme survives a restart`() = runTest {
        val file = File(tmp.root, "pink.enc")
        val aead = newAead()
        repository(file, aead).setThemeMode(ThemeMode.PINK)
        assertEquals(ThemeMode.PINK, EncryptedSettingsSerializer { aead }.readFrom(file.inputStream()).toDomain().themeMode)
    }
}
