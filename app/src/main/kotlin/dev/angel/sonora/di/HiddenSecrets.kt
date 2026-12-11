package dev.angel.sonora.di

import java.security.MessageDigest
import java.util.Base64

/**
 * Las claves de servicios de la versión de producción van escondidas en el APK (ADR 0041; las esconde
 * `sonoraHiddenSecret` de build-logic): XOR con una secuencia que sale de la huella del certificado con que está firmada
 * la app. Con la firma original sale la clave; con otra (copia modificada), basura, y se devuelve vacía: la app pide la
 * clave en Ajustes, como sin `secrets.properties`. Lo que no lleva el prefijo va tal cual (compilaciones de prueba).
 */
internal object HiddenSecrets {
    private const val PREFIX = "h1:"
    private const val BLOCK = 32
    private const val PRINTABLE_FIRST = 0x20
    private const val PRINTABLE_LAST = 0x7E

    fun reveal(value: String, certSha256: String): String {
        if (!value.startsWith(PREFIX)) return value
        val data = runCatching { Base64.getDecoder().decode(value.removePrefix(PREFIX)) }.getOrNull() ?: return ""
        val plain = xor(data, certSha256)
        // Una clave es texto ASCII imprimible; con otra huella sale basura.
        return if (plain.all { it.toInt() in PRINTABLE_FIRST..PRINTABLE_LAST }) String(plain, Charsets.US_ASCII) else ""
    }

    /** Igual que `HiddenSecretCodec.xor` de build-logic. */
    internal fun xor(data: ByteArray, certSha256: String): ByteArray {
        val cert = certSha256.replace(":", "").trim().lowercase()
        val out = ByteArray(data.size)
        var block = ByteArray(0)
        for (i in data.indices) {
            if (i % BLOCK == 0) block = MessageDigest.getInstance("SHA-256").digest("$cert:surco:${i / BLOCK}".toByteArray(Charsets.UTF_8))
            out[i] = (data[i].toInt() xor block[i % BLOCK].toInt()).toByte()
        }
        return out
    }
}
