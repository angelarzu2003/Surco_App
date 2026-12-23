package dev.angel.sonora.engine.recommender.ia

import android.content.Context
import android.os.Build
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Que un modelo de IA cambiado por otra app no se use nunca.
 *
 * Los modelos viven en la carpeta compartida `Surco/ia`. Ahí puede escribir cualquier app con acceso a todos los
 * archivos, y Android no permite reservar una carpeta compartida para una sola app. Lo que ninguna otra app puede leer
 * ni escribir (aunque se llame igual: Android separa la memoria de cada app por su firma) es la memoria privada de
 * Surco. Ahí se guardan:
 * - la suma sha256 de cada archivo tal como llegó de GitHub al bajarlo. Antes se usaban las del `manifiesto.json` de la
 *   misma carpeta, que otra app podía cambiar junto con los archivos, y se comprobaban una sola vez por versión;
 * - el sello de cada archivo cuando se comprobó: tamaño, fecha de modificación y fecha de cambio (ctime). El ctime lo
 *   pone el sistema en cada escritura y una app normal no puede fijarlo: un archivo tocado cambia de sello.
 *
 * Al abrir un modelo basta comparar los sellos (instantáneo). Si alguno cambió, se vuelve a calcular la suma de ese
 * archivo antes de usarlo; si no coincide, el modelo no se usa hasta volver a bajarlo. Un modelo sin sumas guardadas
 * (copiado a mano) tampoco se usa.
 */
@Singleton
class IaIntegrity internal constructor(private val store: Store, private val stamp: (File) -> String?) {

    @Inject constructor(@ApplicationContext context: Context) : this(PrefsStore(context), ::fileStamp)

    /** Lo que se puede hacer con una carpeta de modelo. */
    enum class Status {
        /** Todo coincide con lo que se bajó: se puede usar. */
        TRUSTED,

        /** Algún archivo cambió de sello: hay que calcular su suma ([fullCheck]) antes de usarlo. */
        NEEDS_CHECK,

        /** No hay sumas guardadas para esta carpeta (no se bajó desde Surco): no se usa. */
        UNKNOWN,

        /** Un archivo no coincide con lo que se bajó: no se usa. */
        TAMPERED,
    }

    /** Dónde se guardan sumas y sellos: las preferencias privadas de la app (un mapa en las pruebas). */
    internal interface Store {
        fun get(key: String): String?
        fun set(key: String, value: String?)
    }

    /**
     * Comprueba en [dir] (la carpeta `.parcial` de una descarga) los archivos de [sums]. Devuelve el sello de cada uno
     * que coincide y no cambió mientras se leía: se le pasan a [trust] al mover la carpeta a su sitio, que no cambia el
     * ctime de los archivos, y así no hay que leerlos otra vez (más de 1 GB en el modelo completo).
     */
    fun verify(dir: File, sums: Map<String, String>): Map<String, String> = sums.mapNotNull { (name, expected) ->
        val file = File(dir, name)
        val before = stamp(file) ?: return@mapNotNull null
        (name to before).takeIf { sha256(file) == expected.lowercase() && stamp(file) == before }
    }.toMap()

    /**
     * Al bajar un modelo en [dir]: las sumas que llegaron de GitHub y los sellos de [verify]. Lo que no tenga sello se
     * comprueba con [fullCheck] antes de usarse.
     */
    fun trust(dir: File, sums: Map<String, String>, stamps: Map<String, String> = emptyMap()) {
        sums(dir)?.keys?.forEach { store.set(stampKey(dir, it), null) }
        store.set(tamperedKey(dir), null)
        store.set(sumsKey(dir), sums.entries.joinToString("\n") { (name, sum) -> "$name\t${sum.lowercase()}" })
        stamps.filterKeys { it in sums }.forEach { (name, value) -> store.set(stampKey(dir, name), value) }
    }

    /** Si hay sumas guardadas de [name] en [dir]: solo entonces se puede confiar en ese archivo. */
    fun covers(dir: File, name: String): Boolean = sums(dir)?.containsKey(name) == true

    /** Rápido, sin leer los archivos: ¿se puede usar [dir] tal como está? [required] deben tener suma guardada. */
    fun quickCheck(dir: File, required: Collection<String>): Status {
        val sums = sums(dir)?.takeIf { it.keys.containsAll(required) } ?: return Status.UNKNOWN
        if (store.get(tamperedKey(dir))?.let { it == combinedStamp(dir, sums.keys) } == true) return Status.TAMPERED
        val unchanged = sums.keys.all { name -> stamp(File(dir, name))?.let { it == store.get(stampKey(dir, name)) } == true }
        return if (unchanged) Status.TRUSTED else Status.NEEDS_CHECK
    }

    /**
     * Lento (lee entero cada archivo que cambió de sello): calcula su suma y, si coincide, guarda el sello nuevo. Si un
     * archivo cambia mientras se lee, no se sabe qué se comprobó y cuenta como cambiado. El resultado
     * [Status.TAMPERED] se recuerda mientras los archivos sigan igual: no se vuelve a leer todo en cada apertura.
     */
    fun fullCheck(dir: File): Status {
        val sums = sums(dir) ?: return Status.UNKNOWN
        for ((name, expected) in sums) {
            val file = File(dir, name)
            val key = stampKey(dir, name)
            val before = stamp(file)
            if (before != null && before == store.get(key)) continue
            if (before == null || sha256(file) != expected || stamp(file) != before) {
                store.set(key, null)
                store.set(tamperedKey(dir), combinedStamp(dir, sums.keys))
                return Status.TAMPERED
            }
            store.set(key, before)
        }
        return Status.TRUSTED
    }

    private fun sums(dir: File): Map<String, String>? = store.get(sumsKey(dir))?.lineSequence()
        ?.mapNotNull { line -> line.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1] } }
        ?.toMap()
        ?.takeIf { it.isNotEmpty() }

    private fun combinedStamp(dir: File, names: Collection<String>): String =
        names.sorted().joinToString("|") { stamp(File(dir, it)) ?: "-" }

    private fun key(dir: File): String = dir.canonicalPath

    private fun sumsKey(dir: File) = "sumas:${key(dir)}"

    private fun tamperedKey(dir: File) = "alterado:${key(dir)}"

    private fun stampKey(dir: File, name: String) = "sello:${key(dir)}/$name"

    private class PrefsStore(context: Context) : Store {
        private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        override fun get(key: String): String? = prefs.getString(key, null)

        override fun set(key: String, value: String?) {
            prefs.edit { if (value == null) remove(key) else putString(key, value) }
        }
    }

    companion object {
        private const val PREFS = "ia_integridad"
        private const val HASH_BUFFER = 256 * 1024

        /** sha256 en hexadecimal. */
        fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

        private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

        /** sha256 en hexadecimal; null si no se puede leer. */
        fun sha256(file: File): String? = try {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(HASH_BUFFER)
                var read = input.read(buffer)
                while (read >= 0) {
                    digest.update(buffer, 0, read)
                    read = input.read(buffer)
                }
            }
            digest.digest().toHex()
        } catch (e: IOException) {
            Faults.note(ErrorCode.IA_FILES, e)
            null
        }

        /**
         * Tamaño, modificación y cambio (ctime) del archivo; null si no existe o no es un archivo normal. Con
         * nanosegundos desde Android 8.1: con solo segundos, un cambio en el mismo segundo de la comprobación no se notaría.
         */
        internal fun fileStamp(file: File): String? = try {
            val st = Os.stat(file.path)
            when {
                !OsConstants.S_ISREG(st.st_mode) -> null

                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 ->
                    "${st.st_size}:${st.st_mtim.tv_sec}.${st.st_mtim.tv_nsec}:${st.st_ctim.tv_sec}.${st.st_ctim.tv_nsec}"

                else -> "${st.st_size}:${st.st_mtime}:${st.st_ctime}"
            }
        } catch (_: ErrnoException) {
            null
        }
    }
}
