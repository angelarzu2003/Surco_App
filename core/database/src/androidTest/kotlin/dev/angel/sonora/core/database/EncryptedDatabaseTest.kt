package dev.angel.sonora.core.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.database.di.DatabaseModule
import dev.angel.sonora.core.database.entity.PlaylistEntity
import dev.angel.sonora.core.security.KeystoreAeadProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Corre en un teléfono o emulador (`gradlew :core:database:connectedDebugAndroidTest`):
 * SQLCipher nativo + clave guardada con el Android Keystore, que no existen en la JVM.
 */
@RunWith(AndroidJUnit4::class)
class EncryptedDatabaseTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    @After
    fun cleanUp() {
        context.deleteDatabase(SonoraDatabase.NAME)
    }

    @Test
    fun theDatabaseIsEncryptedOnDiskAndReopensWithTheSameKey() = runTest {
        val first = DatabaseModule.provideDatabase(context, KeystoreAeadProvider(context))
        first.playlistDao().insertPlaylist(
            PlaylistEntity(name = "Secreta", description = "", coverUri = null, createdAt = 1, updatedAt = 1),
        )
        first.close()

        // Un SQLite normal empieza con "SQLite format 3"; uno cifrado no.
        val header = context.getDatabasePath(SonoraDatabase.NAME).inputStream().use { it.readNBytes(SQLITE_HEADER.length) }
        assertFalse(header.decodeToString() == SQLITE_HEADER)

        val reopened = DatabaseModule.provideDatabase(context, KeystoreAeadProvider(context))
        assertEquals(listOf("Secreta"), reopened.playlistDao().observePlaylists().first().map { it.playlist.name })
        reopened.close()
    }

    private companion object {
        const val SQLITE_HEADER = "SQLite format 3"
    }
}
