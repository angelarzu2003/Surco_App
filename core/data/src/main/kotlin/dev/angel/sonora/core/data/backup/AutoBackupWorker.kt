package dev.angel.sonora.core.data.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.repository.AutoBackupControl
import dev.angel.sonora.core.domain.repository.LibraryBackup
import dev.angel.sonora.core.domain.repository.ProblemLog
import dev.angel.sonora.core.domain.repository.SettingsRepository
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Copia automática de Me gusta y listas en la carpeta que eligió el usuario (Ajustes → Tus datos): un archivo
 * "sonora-respaldo-AAAA-MM-DD.json" por semana; se conservan los [KEEP] más recientes. Sin carpeta no hace nada.
 */
@HiltWorker
class AutoBackupWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val settings: SettingsRepository,
    private val backup: LibraryBackup,
    private val problems: ProblemLog,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val folder = settings.settings.first().autoBackupFolder ?: return Result.success()
        return try {
            val tree = folder.toUri()
            val resolver = applicationContext.contentResolver
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val name = "$PREFIX${LocalDate.now()}.json"
            val file = DocumentsContract.createDocument(resolver, parent, MIME, name) ?: throw IOException("No se pudo crear $name")
            exportTo(file)
            prune(tree)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (
            // Carpeta borrada o permiso retirado: se reintenta la próxima semana (el usuario puede elegir otra).
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            problems.record(ErrorCode.DATA_AUTO_BACKUP, e)
            Result.failure()
        }
    }

    /**
     * Una copia que falla a la mitad (sin espacio) se borra: es la de fecha más nueva, así que se veía como la buena y al
     * limpiar se quedaba ella y se borraba una completa.
     */
    private suspend fun exportTo(file: Uri) {
        var saved = false
        try {
            backup.export(file.toString())
            saved = true
        } finally {
            if (!saved) runCatching { DocumentsContract.deleteDocument(applicationContext.contentResolver, file) }
        }
    }

    /** Borra las copias más viejas (los nombres llevan la fecha, así que ordenar por nombre es ordenar por fecha). */
    private fun prune(tree: Uri) {
        val resolver = applicationContext.contentResolver
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val copies = mutableListOf<Pair<String, String>>()
        resolver.query(
            children,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1).orEmpty()
                if (name.startsWith(PREFIX)) copies += cursor.getString(0) to name
            }
        }
        copies.sortedByDescending { it.second }.drop(KEEP).forEach { (id, _) ->
            DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, id))
        }
    }

    private companion object {
        const val PREFIX = "sonora-respaldo-"
        const val MIME = "application/json"
        const val KEEP = 4
    }
}

/** Programa (o cancela) la copia automática semanal y la copia "ahora". */
class AutoBackup @Inject constructor(@ApplicationContext private val context: Context) : AutoBackupControl {
    override fun schedule(enabled: Boolean) {
        val work = WorkManager.getInstance(context)
        if (!enabled) {
            work.cancelUniqueWork(WEEKLY)
            return
        }
        val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(DAYS, TimeUnit.DAYS).build()
        work.enqueueUniquePeriodicWork(WEEKLY, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    override fun runNow() {
        val request = OneTimeWorkRequestBuilder<AutoBackupWorker>().build()
        WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, request)
    }

    override val lastRunFailed: Flow<Boolean>
        get() = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(NOW)
            .map { runs -> runs.lastOrNull()?.state == WorkInfo.State.FAILED }

    private companion object {
        const val WEEKLY = "auto-backup"
        const val NOW = "auto-backup-now"
        const val DAYS = 7L
    }
}
