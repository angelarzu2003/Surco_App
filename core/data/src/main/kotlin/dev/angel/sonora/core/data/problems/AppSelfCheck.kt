package dev.angel.sonora.core.data.problems

import android.content.Context
import android.os.PowerManager
import androidx.core.content.edit
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkQuery
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.database.SonoraDatabase
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.repository.ProblemLog
import dev.angel.sonora.core.domain.repository.SelfCheck
import dev.angel.sonora.core.domain.repository.UserDataFolder
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * [SelfCheck]: seis revisiones que no cambian nada, cada una por su cuenta (si una falla, las demás siguen). Lo pesado
 * (leer toda la base) se hace una vez al día y con la app en segundo plano.
 */
@Singleton
class AppSelfCheck @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: SonoraDatabase,
    private val downloads: DownloadStore,
    private val folder: UserDataFolder,
    private val problems: ProblemLog,
    @IoDispatcher private val io: CoroutineDispatcher,
) : SelfCheck {

    /** Las pruebas lo reemplazan. */
    internal var now: () -> Long = System::currentTimeMillis
    internal var freeBytes: () -> Long = { context.filesDir.usableSpace }

    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    override suspend fun runIfDue() {
        if (now() - prefs.getLong(KEY_AT, 0L) in 0 until EVERY_MS) return
        run()
    }

    override suspend fun last(): List<String> = withContext(io) {
        prefs.getString(KEY_RESULT, null)?.lines().orEmpty()
    }

    internal suspend fun run(): List<String> = withContext(io) {
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(Date(now()))
        val lines = listOf("Revisada: $date") + listOf(
            check("Base de datos") { database() },
            check("Descargas") { downloads() },
            check("Espacio libre") { space() },
            check("Segundo plano") { battery() },
            check("Última copia") { backup() },
            check("Tareas de fondo") { work() },
        )
        prefs.edit {
            putLong(KEY_AT, now())
            putString(KEY_RESULT, lines.joinToString("\n"))
        }
        lines
    }

    private suspend fun check(name: String, what: suspend () -> String): String = "$name: " + try {
        what()
    } catch (e: CancellationException) {
        throw e
    } catch (
        // Una revisión que no se puede hacer también dice algo: queda escrita y sigue la próxima.
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        "no se pudo revisar (${e.javaClass.simpleName})"
    }

    private fun database(): String {
        val open = db.openHelper.readableDatabase
        val damage = open.query("PRAGMA quick_check($MAX_DAMAGE)").use { rows ->
            generateSequence { if (rows.moveToNext()) rows.getString(0) else null }.filter { it != "ok" }.count()
        }
        val loose = open.query("PRAGMA foreign_key_check").use { it.count }
        if (damage == 0 && loose == 0) return "bien"
        val found = "$damage daños, $loose datos sueltos"
        problems.record(ErrorCode.DATA_DATABASE, detail = found)
        return found
    }

    private suspend fun downloads(): String {
        val all = downloads.observeAll().first()
        val failed = all.filter { it.state == DownloadState.FAILED }
        if (failed.isNotEmpty()) {
            // El motivo ya viene sin direcciones ni títulos ("HTTP 403").
            val why = failed.groupingBy { it.error ?: "sin motivo" }.eachCount().entries.sortedByDescending { it.value }.take(MAX_REASONS)
            problems.record(ErrorCode.DOWNLOAD_FAILED, detail = "${failed.size}: " + why.joinToString { "${it.key} (${it.value})" })
        }
        val done = all.filter { it.state == DownloadState.DONE }
        val lost = done.count { download ->
            val file = downloads.file(download.track.id)?.let { File(it.path) }
            // Con la memoria SD fuera o la carpeta sin permiso no se sabe: solo cuenta si la carpeta sí se ve.
            file == null || (!file.exists() && file.parentFile?.canRead() == true)
        }
        if (lost > 0) problems.record(ErrorCode.DOWNLOAD_FILE_MISSING, detail = "$lost de ${done.size}")
        return "${done.size} listas, ${failed.size} fallidas, $lost sin su archivo, ${all.size - done.size - failed.size} en espera"
    }

    private fun space(): String {
        val free = freeBytes()
        val text = String.format(Locale.ROOT, "%.1f GB", free.toDouble() / BYTES_PER_GB)
        if (free < LOW_SPACE) problems.record(ErrorCode.PHONE_LOW_SPACE, detail = text)
        return text
    }

    private fun battery(): String {
        val free = context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) != false
        if (free) return "permitido"
        problems.record(ErrorCode.PHONE_BATTERY_LIMIT)
        return "Android puede cortar la app"
    }

    private fun backup(): String {
        val newest = folder.rootDir?.let { File(it, "datos") }?.listFiles()?.filter { it.isFile }?.maxOfOrNull { it.lastModified() }
            ?: return "no hay (o falta el permiso de la carpeta)"
        return "hace ${(now() - newest).coerceAtLeast(0) / MS_PER_DAY} días"
    }

    private suspend fun work(): String {
        val failed = WorkManager.getInstance(context)
            .getWorkInfosFlow(WorkQuery.fromStates(WorkInfo.State.FAILED)).first().size
        return if (failed == 0) "bien" else "$failed terminaron con error"
    }

    private companion object {
        const val PREFS = "revision"
        const val KEY_AT = "at"
        const val KEY_RESULT = "result"
        const val EVERY_MS = 20L * 60 * 60 * 1000
        const val MS_PER_DAY = 24L * 60 * 60 * 1000
        const val MAX_DAMAGE = 20
        const val MAX_REASONS = 4
        const val BYTES_PER_GB = 1_000_000_000L
        const val LOW_SPACE = 500_000_000L
    }
}
