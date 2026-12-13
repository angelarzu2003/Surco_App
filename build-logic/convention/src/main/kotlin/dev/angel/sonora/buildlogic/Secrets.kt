package dev.angel.sonora.buildlogic

import java.util.Properties
import org.gradle.api.Project

/**
 * Claves de servicios que van dentro de la app, leídas de `secrets.properties` en la raíz (ignorado por git, ver
 * `secrets.properties.example`) o de `-Psonora.<nombre>=…`. Vacía si no está: la app pide la clave en Ajustes.
 */
fun Project.sonoraSecret(name: String): String {
    val given = providers.gradleProperty("sonora.$name").orNull?.takeIf { it.isNotBlank() }
    if (given != null) return given.trim()
    val file = rootProject.file(SECRETS_PROPERTIES)
    if (!file.isFile) return ""
    return Properties().apply { file.inputStream().use(::load) }.getProperty(name).orEmpty().trim()
}

private const val SECRETS_PROPERTIES = "secrets.properties"

/**
 * Como [sonoraSecret], escondida para la versión de producción (ADR 0041): XOR con una secuencia que sale de la huella
 * del certificado de firma ([HiddenSecretCodec]), en Base64 y con el prefijo `h1:`. En el APK no se lee a simple vista y
 * una copia firmada con otra llave obtiene basura. Sin huella (compilaciones de prueba) va tal cual.
 */
fun Project.sonoraHiddenSecret(name: String, certSha256: String): String {
    val plain = sonoraSecret(name)
    if (plain.isEmpty() || certSha256.isBlank()) return plain
    val hidden = HiddenSecretCodec.xor(plain.toByteArray(Charsets.UTF_8), certSha256)
    return HiddenSecretCodec.PREFIX + java.util.Base64.getEncoder().encodeToString(hidden)
}

/** El mismo cálculo que `HiddenSecrets` de la app: si cambia aquí, hay que cambiarlo allá. */
object HiddenSecretCodec {
    const val PREFIX = "h1:"

    fun xor(data: ByteArray, certSha256: String): ByteArray {
        val cert = certSha256.replace(":", "").trim().lowercase()
        val out = ByteArray(data.size)
        var block = ByteArray(0)
        for (i in data.indices) {
            if (i % BLOCK == 0) {
                val seed = "$cert:surco:${i / BLOCK}".toByteArray(Charsets.UTF_8)
                block = java.security.MessageDigest.getInstance("SHA-256").digest(seed)
            }
            out[i] = (data[i].toInt() xor block[i % BLOCK].toInt()).toByte()
        }
        return out
    }

    private const val BLOCK = 32
}
