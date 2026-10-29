package dev.angel.sonora.core.security

import android.content.Context
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Cifrado autenticado (AES-256-GCM) para todo lo que la app guarda cifrado. */
interface AeadProvider {
    /** Puede tardar la primera vez (Keystore); llamar fuera del hilo principal. */
    val aead: Aead
}

/**
 * El juego de claves de Tink se guarda cifrado con una clave maestra del Android Keystore. La clave maestra nunca sale
 * del Keystore y, si el teléfono tiene StrongBox (chip seguro aparte), se crea ahí (plan: "Keystore con hardware,
 * StrongBox si existe"); si no, en el entorno seguro del procesador (TEE).
 */
@Singleton
class KeystoreAeadProvider @Inject constructor(@ApplicationContext private val context: Context) : AeadProvider {

    override val aead: Aead by lazy {
        AeadConfig.register()
        MasterKeys.ensure(context, MASTER_KEY_ALIAS)
        AndroidKeysetManager.Builder()
            .withSharedPref(context, KEYSET_NAME, KEYSET_PREFS)
            .withKeyTemplate(KeyTemplates.get(KEY_TEMPLATE))
            .withMasterKeyUri(MASTER_KEY_URI)
            .build()
            .keysetHandle
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    companion object {
        /** Archivo de SharedPreferences con el keyset cifrado; excluido de los respaldos. */
        const val KEYSET_PREFS = "sonora_keyset"
        private const val KEYSET_NAME = "sonora_aead_keyset"
        private const val KEY_TEMPLATE = "AES256_GCM"
        internal const val MASTER_KEY_ALIAS = "sonora_master_key"
        internal const val MASTER_KEY_URI = "android-keystore://$MASTER_KEY_ALIAS"
    }
}
