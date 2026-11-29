package dev.angel.sonora.core.data.problems

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.data.di.ApplicationScope
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.domain.repository.Diagnostics
import dev.angel.sonora.core.domain.repository.ProblemEntry
import dev.angel.sonora.core.domain.repository.ProblemLog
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

/**
 * [ProblemLog] en un archivo de texto dentro de la app (`diagnostico/problemas.txt`): una línea por fallo y solo los
 * [MAX_ENTRIES] más recientes. Del error se guarda la clase y el mensaje recortado, nunca la traza.
 */
@Singleton
class FileProblemLog @Inject constructor(
    @ApplicationContext context: Context,
    @ApplicationScope private val scope: CoroutineScope,
    @IoDispatcher private val io: CoroutineDispatcher,
    private val diagnostics: Diagnostics,
) : ProblemLog {

    /** Las pruebas lo reemplazan para fijar la hora. */
    internal var now: () -> Long = System::currentTimeMillis

    private val file = File(context.filesDir, FILE)
    private val writing = Mutex()

    override fun record(where: String, error: Throwable) {
        val entry = ProblemEntry(now(), clean(where), describe(error))
        diagnostics.event("problema", "${entry.where}: ${entry.error}")
        scope.launch(io) { writing.withLock { append(entry) } }
    }

    override suspend fun recent(): List<ProblemEntry> = withContext(io) { writing.withLock { read() }.reversed() }

    private fun append(entry: ProblemEntry) {
        try {
            val kept = (read() + entry).takeLast(MAX_ENTRIES)
            file.parentFile?.mkdirs()
            file.writeText(kept.joinToString("") { "${it.atMs}$SEPARATOR${it.where}$SEPARATOR${it.error}\n" })
        } catch (_: IOException) {
            // Sin espacio: anotar el fallo no puede provocar otro.
        }
    }

    private fun read(): List<ProblemEntry> = try {
        if (file.isFile) file.readLines().mapNotNull(::parse) else emptyList()
    } catch (_: IOException) {
        emptyList()
    }

    private fun parse(line: String): ProblemEntry? {
        val parts = line.split(SEPARATOR, limit = PARTS)
        val at = parts.firstOrNull()?.toLongOrNull()
        return if (parts.size == PARTS && at != null) ProblemEntry(at, parts[1], parts[2]) else null
    }

    private fun describe(error: Throwable): String {
        val message = error.message?.let { ": " + clean(it).take(MAX_MESSAGE_CHARS) }.orEmpty()
        return error.javaClass.simpleName + message
    }

    /** Una sola línea y sin el separador, para que el archivo se pueda volver a leer. */
    private fun clean(text: String): String = text.replace(BREAKS, " ").trim()

    private companion object {
        const val FILE = "diagnostico/problemas.txt"
        const val SEPARATOR = "\t"
        const val PARTS = 3
        const val MAX_ENTRIES = 30
        const val MAX_MESSAGE_CHARS = 200
        val BREAKS = Regex("[\\t\\r\\n]+")
    }
}
