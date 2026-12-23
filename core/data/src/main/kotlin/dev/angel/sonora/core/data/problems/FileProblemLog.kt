package dev.angel.sonora.core.data.problems

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.data.di.ApplicationScope
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.ErrorReason
import dev.angel.sonora.core.domain.repository.Diagnostics
import dev.angel.sonora.core.domain.repository.ProblemCount
import dev.angel.sonora.core.domain.repository.ProblemEntry
import dev.angel.sonora.core.domain.repository.ProblemLog
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * [ProblemLog] en dos archivos de texto dentro de la app: los últimos [MAX_ENTRIES] fallos (`diagnostico/problemas.txt`)
 * y cuántas veces pasó cada uno (`diagnostico/conteo.txt`). Del error se guardan la clase y el mensaje recortado y sin
 * nada personal (ver [Redaction]), nunca la traza.
 *
 * Sin internet, lo mismo puede fallar cientos de veces seguidas: si se repite antes de [REPEAT_MS] solo se cuenta. El
 * conteo de esas repeticiones se escribe con la siguiente anotación o al pedirlo; si Android cierra la app antes, se
 * pierden unas pocas, que no cambian nada.
 */
@Singleton
class FileProblemLog @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope,
    @IoDispatcher private val io: CoroutineDispatcher,
    private val diagnostics: Diagnostics,
) : ProblemLog {

    /** Las pruebas lo reemplazan para fijar la hora. */
    internal var now: () -> Long = System::currentTimeMillis

    private val entriesFile = File(context.filesDir, "$DIR/problemas.txt")
    private val countsFile = File(context.filesDir, "$DIR/conteo.txt")
    private val writing = Mutex()
    private val lastWritten = ConcurrentHashMap<String, Long>()
    private val version by lazy {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }

    /** Lo que se repitió y todavía no está en el archivo, por código. Solo se toca dentro de [writing]. */
    private val pending = HashMap<String, ProblemCount>()

    override fun record(what: ErrorCode, error: Throwable?, detail: String?) {
        val entry = ProblemEntry(now(), what, ErrorReason.of(error), describe(error, detail))
        val last = lastWritten[entry.code]
        val repeated = last != null && entry.atMs - last in 0 until REPEAT_MS
        if (!repeated) {
            lastWritten[entry.code] = entry.atMs
            val more = if (entry.detail.isEmpty()) "" else " · ${entry.detail}"
            diagnostics.event(AREA, "${entry.code} ${what.what} (${entry.reason.what})$more")
        }
        scope.launch(io) {
            writing.withLock {
                count(entry)
                if (!repeated) {
                    append(entry)
                    flush()
                }
            }
        }
    }

    override suspend fun recent(): List<ProblemEntry> = withContext(io) {
        writing.withLock { lines(entriesFile).mapNotNull(::parseEntry) }.reversed()
    }

    override suspend fun counts(): List<ProblemCount> = withContext(io) { writing.withLock { flush() } }
        .sortedWith(compareByDescending<ProblemCount> { it.what.serious }.thenByDescending { it.times })

    private fun count(entry: ProblemEntry) {
        val before = pending[entry.code]
        pending[entry.code] = ProblemCount(
            what = entry.what,
            reason = entry.reason,
            times = (before?.times ?: 0) + 1,
            firstMs = before?.firstMs ?: entry.atMs,
            lastMs = entry.atMs,
            version = version,
        )
    }

    /** Suma lo pendiente a lo guardado y devuelve el total. Si se borró el registro, se empieza de cero. */
    private fun flush(): List<ProblemCount> {
        val stored = lines(countsFile).mapNotNull(::parseCount).associateByTo(LinkedHashMap()) { it.code }
        if (pending.isEmpty()) return stored.values.toList()
        pending.forEach { (code, more) ->
            val old = stored[code]
            stored[code] = if (old == null) more else more.copy(times = old.times + more.times, firstMs = old.firstMs)
        }
        pending.clear()
        val text = stored.values.joinToString("") {
            listOf(it.what.code, it.reason.code, it.times, it.firstMs, it.lastMs, it.version).joinToString(SEPARATOR, postfix = "\n")
        }
        write(countsFile, text)
        return stored.values.toList()
    }

    private fun append(entry: ProblemEntry) {
        val line = listOf(entry.atMs, entry.what.code, entry.reason.code, entry.detail).joinToString(SEPARATOR)
        write(entriesFile, (lines(entriesFile) + line).takeLast(MAX_ENTRIES).joinToString("") { it + "\n" })
    }

    private fun write(file: File, text: String) {
        try {
            file.parentFile?.mkdirs()
            file.writeText(text)
        } catch (_: IOException) {
            // Sin espacio: anotar el fallo no puede provocar otro.
        }
    }

    private fun lines(file: File): List<String> = try {
        if (file.isFile) file.readLines() else emptyList()
    } catch (_: IOException) {
        emptyList()
    }

    /** Las líneas de antes de los códigos (tres partes) no se entienden y se dejan de lado. */
    private fun parseEntry(line: String): ProblemEntry? {
        val parts = line.split(SEPARATOR, limit = ENTRY_PARTS).takeIf { it.size == ENTRY_PARTS } ?: return null
        val at = parts[0].toLongOrNull()
        val what = ErrorCode.of(parts[1])
        val reason = ErrorReason.of(parts[2])
        return if (at == null || what == null || reason == null) null else ProblemEntry(at, what, reason, parts[ENTRY_PARTS - 1])
    }

    private fun parseCount(line: String): ProblemCount? {
        val parts = line.split(SEPARATOR).takeIf { it.size == COUNT_PARTS } ?: return null
        val what = ErrorCode.of(parts[0])
        val reason = ErrorReason.of(parts[1])
        val numbers = parts.subList(2, COUNT_PARTS - 1).mapNotNull { it.toLongOrNull() }
        if (what == null || reason == null || numbers.size != COUNT_PARTS - NOT_NUMBERS) return null
        val (times, first, last) = numbers
        return ProblemCount(what, reason, times.toInt(), first, last, parts.last())
    }

    /** Una sola línea y sin el separador, para que el archivo se pueda volver a leer. */
    private fun describe(error: Throwable?, detail: String?): String {
        val name = error?.javaClass?.simpleName
        val message = error?.message?.let(Redaction::clean)
        return listOfNotNull(detail, listOfNotNull(name, message).joinToString(": ").ifEmpty { null })
            .joinToString(" · ").replace(BREAKS, " ").trim().take(MAX_DETAIL_CHARS)
    }

    private companion object {
        const val AREA = "fallo"
        const val DIR = "diagnostico"
        const val SEPARATOR = "\t"
        const val ENTRY_PARTS = 4
        const val COUNT_PARTS = 6

        /** Los dos códigos y la versión. */
        const val NOT_NUMBERS = 3
        const val MAX_ENTRIES = 60
        const val MAX_DETAIL_CHARS = 220
        const val REPEAT_MS = 60_000L
        val BREAKS = Regex("[\\t\\r\\n]+")
    }
}
