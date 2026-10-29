package dev.angel.sonora.core.security

import android.content.Context
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import com.google.crypto.tink.streamingaead.StreamingAeadConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Descargas cifradas (plan, Seguridad: "Tink, AES-GCM por bloques, se descifra al vuelo al reproducir"). AES-256-GCM
 * en segmentos de 1 MB con claves derivadas por archivo (HKDF): adelantar la canción solo descifra el segmento de
 * destino. El keyset vive cifrado con la misma clave maestra del Keystore que los ajustes.
 *
 * El nombre base del archivo (fuente e id) va como dato asociado: un archivo cifrado copiado sobre otro no se descifra.
 */
@Singleton
class DownloadCipher(primitive: () -> StreamingAead) {

    @Inject
    constructor(@ApplicationContext context: Context) : this({ keystorePrimitive(context) })

    /** Puede tardar la primera vez (Keystore); llamar fuera del hilo principal. */
    private val streamingAead: StreamingAead by lazy(primitive)

    /** Lo que se escriba en el flujo devuelto queda cifrado en [sink]; cerrarlo escribe el último segmento. */
    fun encrypting(sink: OutputStream, baseName: String): OutputStream = streamingAead.newEncryptingStream(sink, baseName.toByteArray())

    /**
     * Canal de solo lectura con posición: `size()` es el tamaño del audio sin cifrar. Tink elige la clave con la primera
     * lectura (antes no sabe el tamaño), así que se lee un byte y se vuelve al principio; si la clave o el nombre no
     * corresponden, falla aquí y no a mitad de la reproducción.
     */
    fun openDecrypting(file: File): SeekableByteChannel {
        val channel = streamingAead.newSeekableDecryptingChannel(FileInputStream(file).channel, baseNameOf(file).toByteArray())
        try {
            channel.read(ByteBuffer.allocate(1))
            channel.position(0)
        } catch (e: IOException) {
            channel.close()
            throw e
        }
        return channel
    }

    companion object {
        /** Extensión que se agrega al archivo de audio cifrado (`yt_abc.m4a.senc`). */
        const val EXTENSION = "senc"
        private const val KEYSET_NAME = "sonora_download_keyset"
        private const val KEY_TEMPLATE = "AES256_GCM_HKDF_1MB"

        fun isEncrypted(path: String): Boolean = path.endsWith(".$EXTENSION")

        /** Los nombres de descarga no llevan puntos antes de la extensión (DownloadFiles los genera así). */
        fun baseNameOf(file: File): String = file.name.substringBefore('.')

        private fun keystorePrimitive(context: Context): StreamingAead {
            StreamingAeadConfig.register()
            MasterKeys.ensure(context, KeystoreAeadProvider.MASTER_KEY_ALIAS)
            return AndroidKeysetManager.Builder()
                .withSharedPref(context, KEYSET_NAME, KeystoreAeadProvider.KEYSET_PREFS)
                .withKeyTemplate(KeyTemplates.get(KEY_TEMPLATE))
                .withMasterKeyUri(KeystoreAeadProvider.MASTER_KEY_URI)
                .build()
                .keysetHandle
                .getPrimitive(RegistryConfiguration.get(), StreamingAead::class.java)
        }
    }
}
