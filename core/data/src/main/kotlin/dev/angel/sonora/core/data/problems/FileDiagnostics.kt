package dev.angel.sonora.core.data.problems

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.domain.repository.Diagnostics
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * [Diagnostics] en dos archivos dentro de la app (`diagnostico/registro.txt` y el anterior, `registro.1.txt`): cuando
 * el actual pasa de [ROTATE_BYTES] se vuelve el anterior, así nunca ocupa más de ~2 MB. Se escribe en un solo hilo
 * aparte (la pantalla no espera). Cada línea pasa por [redact]: sin direcciones web, rutas ni `content://`.
 */
@Singleton
class FileDiagnostics @Inject constructor(@ApplicationContext private val context: Context) : Diagnostics {

    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    private val writer = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "diagnostico").apply { isDaemon = true } }
    private val state = MutableStateFlow(isEnabled(context))

    override val enabled: StateFlow<Boolean> = state.asStateFlow()

    override fun setEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_ENABLED, enabled) }
        state.value = enabled
        if (enabled) event("registro", "encendido")
    }

    override fun event(area: String, message: String) {
        if (!state.value) return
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
        private const val PREFS = "diagnostico"
        private const val KEY_ENABLED = "enabled"
        private const val ROTATE_BYTES = 1024L * 1024
        private const val MAX_LINE = 2_000

        /**
         * Encendido de fábrica en las dos (desde 2.0.105, pedido por el dueño): cuando a alguien le falla algo, el registro
         * ya tiene qué pasó sin tener que encenderlo y repetirlo. Quien lo apagó en Ajustes lo sigue teniendo apagado.
         * No guarda canciones, búsquedas, listas ni cuentas, y ocupa como mucho ~2 MB.
         */
        fun isEnabled(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, true)

        /**
         * Escribe ya, en este hilo: para el manejador de cierres (la app se va a cerrar, no hay a quién esperar). Se
         * puede llamar sin Hilt.
         */
        fun appendNow(context: Context, area: String, message: String) {
            if (isEnabled(context)) append(context, line(area, message))
        }

        /** Versión, teléfono y Android: lo que hace falta para leer el registro. */
        fun header(context: Context): String {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            return "Surco ${info.versionName} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · " +
                "${Build.MANUFACTURER} ${Build.MODEL}\n\n"
        }

        private fun line(area: String, message: String): String {
            val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).format(Date())
            return "$time [$area] ${redact(message).take(MAX_LINE)}\n"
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

        /**
         * Sin nada del usuario: de cada URL queda el esquema y el host; se ocultan `content://` y las rutas del
         * almacenamiento (igual que en los reportes de cierre). Las líneas de una traza (`at paquete.Clase(...)`) quedan.
         */
        fun redact(text: String): String = text.lines().joinToString("\n") { line ->
            if (STACK_FRAME.matches(line)) {
                line
            } else {
                line.replace(CONTENT_URI, "content://<oculto>")
                    .replace(URL) { "${it.groupValues[1]}://${it.groupValues[2]}/…" }
                    .replace(STORAGE_PATH, "<ruta>")
            }
        }

        private val STACK_FRAME = Regex("""^\s*at [\w$.<>]+\(.*\)\s*$""")
        private val CONTENT_URI = Regex("""content://\S+""")
        private val URL = Regex("""\b(https?)://([^/\s?#:]+(?::\d+)?)\S*""")
        private val STORAGE_PATH = Regex("""/(?:storage|sdcard|data/user|data/data)/\S+""")
    }
}

/** Registro de cómo va la app (sin datos del usuario). */
@Module
@InstallIn(SingletonComponent::class)
abstract class DiagnosticsModule {
    @Binds
    abstract fun bindDiagnostics(impl: FileDiagnostics): Diagnostics
}
