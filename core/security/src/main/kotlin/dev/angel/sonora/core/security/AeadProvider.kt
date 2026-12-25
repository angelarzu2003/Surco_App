package dev.angel.sonora.core.security

import android.content.Context
import com.google.crypto.tink.Aead
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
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
        Keysets.open(context, KEYSET_NAME, KEY_TEMPLATE).getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    private companion object {
        const val KEYSET_NAME = "sonora_aead_keyset"
        const val KEY_TEMPLATE = "AES256_GCM"
    }
}
