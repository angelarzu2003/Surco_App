package dev.angel.sonora.core.security

import android.content.Context
import android.content.SharedPreferences
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import java.security.GeneralSecurityException
import java.security.KeyStoreException
import javax.crypto.AEADBadTagException

/**
 * Los juegos de claves de Tink de la app (el de los ajustes y la base, y el de las descargas cifradas). Todos van en
 * [prefs], cifrados con la misma clave maestra del Keystore, así que de ella depende todo lo guardado:
 *
 * - Solo se crea cuando todavía no hay ningún juego guardado. "No está" también es lo que contesta el Keystore cuando
 *   falla un momento, y crear otra con el mismo nombre dejaría ilegibles los datos.
 * - Si de verdad se perdió (o la que hay no es la de antes), lo cifrado ya no se puede leer nunca: los juegos viejos se
 *   apartan y se empieza de nuevo. Antes la app se quedaba sin poder abrir nada, para siempre.
 */
internal class Keysets(
    private val prefs: SharedPreferences,
    private val master: MasterKey,
    /** Abre el juego guardado con ese nombre o, si no existe, lo crea. */
    private val read: (name: String) -> KeysetHandle,
    private val sleep: (Long) -> Unit = Thread::sleep,
) {

    /** La clave maestra del Keystore. */
    interface MasterKey {
        /** La crea si no existe; una que ya existe no se toca. */
        fun create()

        /** @throws GeneralSecurityException si el Keystore no contesta: eso no dice que se haya perdido. */
        fun exists(): Boolean
    }

    fun open(name: String): KeysetHandle = synchronized(LOCK) {
        val saved = saved()
        if (saved.isEmpty()) master.create()
        // Tink la crearía otra vez para guardar un juego nuevo: antes hay que ver que siga la que usan los demás.
        if (saved.isNotEmpty() && name !in saved && !master.exists()) throw KeyStoreException("No aparece la clave maestra")
        for (waitMs in CHECKS_MS) {
            if (waitMs > 0) sleep(waitMs)
            try {
                return read(name)
            } catch (e: GeneralSecurityException) {
                if (!isLost(e)) throw e
            }
        }
        startOver(saved)
        read(name)
    }

    /** El Keystore contesta y dice que la clave no está, o la que hay no descifra: esperar no lo arregla. */
    private fun isLost(error: GeneralSecurityException): Boolean = error is AEADBadTagException || !masterExists()

    private fun masterExists(): Boolean = try {
        master.exists()
    } catch (_: GeneralSecurityException) {
        true
    }

    private fun saved(): Set<String> = prefs.all.keys.filterNotTo(HashSet()) { it.endsWith(PassphraseVault.LOST_SUFFIX) }

    /** Los que ya no se pueden abrir se apartan (solo la última vez), no se borran. */
    private fun startOver(saved: Set<String>) {
        val edit = prefs.edit()
        saved.forEach { name ->
            edit.putString(name + PassphraseVault.LOST_SUFFIX, prefs.getString(name, null)).remove(name)
        }
        // Antes de crear la clave nueva tiene que quedar escrito: si no, se crearía encima de una que todavía se usa.
        if (!edit.commit()) throw KeyStoreException("No se pudieron apartar las claves perdidas")
        master.create()
    }

    companion object {
        /** Archivo de SharedPreferences con los juegos cifrados; excluido de los respaldos. */
        private const val PREFS = "sonora_keyset"
        private const val MASTER_KEY_ALIAS = "sonora_master_key"
        private const val MASTER_KEY_URI = "android-keystore://$MASTER_KEY_ALIAS"

        /** Se confirma tres veces en poco más de un segundo antes de dar la clave por perdida. */
        private val CHECKS_MS = listOf(0L, 300L, 1_000L)

        /** Los ajustes, la base y las descargas pueden pedir la clave a la vez al abrir la app. */
        private val LOCK = Any()

        /** Puede tardar la primera vez (Keystore); llamar fuera del hilo principal. */
        fun open(context: Context, name: String, template: String): KeysetHandle = Keysets(
            prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
            master = object : MasterKey {
                override fun create() = MasterKeys.ensure(context, MASTER_KEY_ALIAS)
                override fun exists() = MasterKeys.exists(MASTER_KEY_ALIAS)
            },
            read = {
                AndroidKeysetManager.Builder()
                    .withSharedPref(context, it, PREFS)
                    .withKeyTemplate(KeyTemplates.get(template))
                    .withMasterKeyUri(MASTER_KEY_URI)
                    .build()
                    .keysetHandle
            },
        ).open(name)
    }
}
