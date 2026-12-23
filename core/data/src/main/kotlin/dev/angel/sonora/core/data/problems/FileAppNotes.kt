package dev.angel.sonora.core.data.problems

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.data.di.ApplicationScope
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.domain.repository.AppNotes
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** [AppNotes] en `diagnostico/sesiones.txt`: las últimas [MAX_SESSIONS]. */
@Singleton
class FileAppNotes @Inject constructor(
    @ApplicationContext context: Context,
    @ApplicationScope private val scope: CoroutineScope,
    @IoDispatcher private val io: CoroutineDispatcher,
) : AppNotes {

    private val file = File(context.filesDir, "diagnostico/sesiones.txt")
    private val writing = Mutex()

    override fun session(line: String) {
        scope.launch(io) {
            writing.withLock {
                try {
                    val kept = (read() + line).takeLast(MAX_SESSIONS)
                    file.parentFile?.mkdirs()
                    file.writeText(kept.joinToString("") { it + "\n" })
                } catch (_: IOException) {
                    // Sin espacio: es solo una nota.
                }
            }
        }
    }

    override suspend fun sessions(): List<String> = withContext(io) {
        writing.withLock {
            try {
                read()
            } catch (_: IOException) {
                emptyList()
            }
        }
    }

    private fun read(): List<String> = if (file.isFile) file.readLines().filter { it.isNotBlank() } else emptyList()

    private companion object {
        const val MAX_SESSIONS = 120
    }
}
