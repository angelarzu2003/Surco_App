package dev.angel.sonora.engine.streaming.download

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.repository.UserDataFolder
import dev.angel.sonora.core.testing.FakeDownloadStore
import dev.angel.sonora.core.testing.FakeProblemLog
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.core.testing.FakeUserDataFolder
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DownloadMoverTest {

    private class Folder(base: UserDataFolder = FakeUserDataFolder()) : UserDataFolder by base {
        val tidied = CompletableDeferred<Unit>()

        override suspend fun gatherDownloads() {
            tidied.complete(Unit)
        }
    }

    /** Al apagar "descargas en la carpeta", las que ya estaban ahí se quedaban con nombre de video, a la vista en la galería. */
    @Test
    fun `songs already in the folder are tidied even when new ones go elsewhere`() = runTest(timeout = 20.seconds) {
        opens(inFolder = false).tidied.await()
        opens(inFolder = true).tidied.await()
    }

    private suspend fun TestScope.opens(inFolder: Boolean): Folder {
        val folder = Folder()
        DownloadMover(
            settings = FakeSettingsRepository().apply { setDownloadsInSonoraFolder(inFolder) },
            store = FakeDownloadStore(),
            folder = folder,
            files = DownloadFiles(ApplicationProvider.getApplicationContext<Context>(), folder),
            config = StreamingConfig(),
            problems = FakeProblemLog(),
            scope = backgroundScope,
        ).start()
        return folder
    }
}
