package dev.angel.sonora.core.security

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.KeyGenerator

/**
 * Crea la clave maestra AES-256-GCM en el Android Keystore antes de que Tink la busque (Tink la usa si ya existe).
 * Las claves que ya existen no se tocan: rehacerlas dejaría ilegible lo cifrado.
 */
internal object MasterKeys {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val KEY_BITS = 256

    /**
     * Se pide la clave y no `containsAlias`, que contesta "no está" también cuando el Keystore falla; así, desde Android
     * 12, una falla lanza UnrecoverableKeyException y solo es null si la clave de verdad no existe.
     */
    fun exists(alias: String): Boolean = KeyStore.getInstance(KEYSTORE).apply { load(null) }.getKey(alias, null) != null

    /** Llamar solo cuando todavía no hay nada cifrado con ella (ver [Keysets]). */
    fun ensure(context: Context, alias: String) {
        if (exists(alias)) return
        // StrongBox existe desde Android 9.
        val strongBox = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
        if (!strongBox) return generate(alias, strongBox = false)
        try {
            generate(alias, strongBox = true)
        } catch (_: ProviderException) {
            // StrongBoxUnavailableException (anunciado pero ocupado o sin espacio): se usa el TEE. Se atrapa la clase
            // base porque la específica no existe antes de Android 9.
            generate(alias, strongBox = false)
        }
    }

    private fun generate(alias: String, strongBox: Boolean) {
        val builder = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(KEY_BITS)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) builder.setIsStrongBoxBacked(true)
        val spec = builder.build()
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply { init(spec) }.generateKey()
    }
}
