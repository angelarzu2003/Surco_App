package dev.angel.sonora.core.data.problems

import android.content.Context
import android.os.Build
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.domain.repository.AppNotes
import dev.angel.sonora.core.domain.repository.Diagnostics
import dev.angel.sonora.core.domain.repository.SelfCheck
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * [Diagnostics] en dos archivos dentro de la app (`diagnostico/registro.txt` y el anterior, `registro.1.txt`): cuando
 * el actual pasa de [ROTATE_BYTES] se vuelve el anterior, así nunca ocupa más de ~2 MB. Se escribe en un solo hilo
 * aparte (la pantalla no espera). Cada línea pasa por [Redaction]: sin direcciones web, rutas ni `content://`.
 *
 * Siempre anota (pedido por el dueño: encendido desde la 2.0.105 y sin interruptor desde el 27/12/2026): cuando a alguien
 * le falla algo, el registro ya tiene qué pasó sin tener que encenderlo y repetirlo.
 */
@Singleton
class FileDiagnostics @Inject constructor(@ApplicationContext private val context: Context) : Diagnostics {

    private val writer = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "diagnostico").apply { isDaemon = true } }

    override fun event(area: String, message: String) {
        val line = line(area, message)
        writer.execute { append(context, line) }
    }

    override suspend fun text(): String? = withContext(Dispatchers.IO) {
        val folder = File(context.filesDir, DIR)
        val body = listOf(File(folder, OLD), File(folder, CURRENT)).filter { it.isFile }.joinToString("") { read(it) }
        body.takeIf { it.isNotBlank() }?.let { header(context) + it }
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        File(context.filesDir, DIR).deleteRecursively()
        Unit
    }

    companion object {
        private const val DIR = "diagnostico"
        private const val CURRENT = "registro.txt"
        private const val OLD = "registro.1.txt"
        private const val ROTATE_BYTES = 1024L * 1024
        private const val MAX_LINE = 2_000

        /**
         * Escribe ya, en este hilo: para el manejador de cierres (la app se va a cerrar, no hay a quién esperar). Se
         * puede llamar sin Hilt.
         */
        fun appendNow(context: Context, area: String, message: String) = append(context, line(area, message))

        /** Versión, teléfono y Android: lo que hace falta para leer el registro. */
        fun header(context: Context): String {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            return "Surco ${info.versionName} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · " +
                "${Build.MANUFACTURER} ${Build.MODEL}\n\n"
        }

        private fun line(area: String, message: String): String {
            val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).format(Date())
            return "$time [$area] ${Redaction.clean(message).take(MAX_LINE)}\n"
        }

        @Synchronized
        private fun append(context: Context, line: String) {
            try {
                val folder = File(context.filesDir, DIR).apply { mkdirs() }
                val current = File(folder, CURRENT)
                if (current.length() > ROTATE_BYTES) {
                    val old = File(folder, OLD)
                    old.delete()
                    current.renameTo(old)
                }
                File(folder, CURRENT).appendText(line)
            } catch (_: IOException) {
                // Sin espacio: anotar no puede provocar otro fallo.
            }
        }

        private fun read(file: File): String = try {
            file.readText()
        } catch (_: IOException) {
            ""
        }
    }
}

/** Registro de cómo va la app, sus sesiones y su revisión diaria (sin datos del usuario). */
@Module
@InstallIn(SingletonComponent::class)
abstract class DiagnosticsModule {
    @Binds
    abstract fun bindDiagnostics(impl: FileDiagnostics): Diagnostics

    @Binds
    abstract fun bindAppNotes(impl: FileAppNotes): AppNotes

    @Binds
    abstract fun bindSelfCheck(impl: AppSelfCheck): SelfCheck
}
