package dev.angel.sonora.buildlogic

import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Properties
import org.gradle.api.Project

/** Datos de la llave de producción, leídos de `keystore.properties` en la raíz (ignorado por git). */
data class ReleaseSigning(val storeFile: File, val storePassword: String, val keyAlias: String, val keyPassword: String)

/**
 * `keystore.properties` (ver `keystore.properties.example`):
 * ```
 * storeFile=C:/Users/tu-usuario/sonora-release.jks
 * storePassword=…
 * keyAlias=sonora
 * keyPassword=…
 * ```
 * null si no existe: el release sale sin firmar, como antes.
 */
fun Project.releaseSigning(): ReleaseSigning? {
    val file = rootProject.file(KEYSTORE_PROPERTIES)
    if (!file.isFile) return null
    val properties = Properties().apply { file.inputStream().use(::load) }
    val store = properties.getProperty("storeFile")?.let(rootProject::file)?.takeIf { it.isFile } ?: return null
    val storePassword = properties.getProperty("storePassword") ?: return null
    return ReleaseSigning(
        storeFile = store,
        storePassword = storePassword,
        keyAlias = properties.getProperty("keyAlias") ?: return null,
        keyPassword = properties.getProperty("keyPassword") ?: storePassword,
    )
}

/**
 * Huella SHA-256 (hex) del certificado de producción: la de `-Psonora.certSha256=…` o, si no se pasa, la de la llave de
 * `keystore.properties`. Vacía si no hay ninguna (versiones de desarrollo: sin verificación de firma ni bloqueo).
 */
fun Project.sonoraCertSha256(): String {
    val given = providers.gradleProperty("sonora.certSha256").orNull?.takeIf { it.isNotBlank() }
    return given?.replace(":", "")?.lowercase() ?: releaseSigning()?.let(::fingerprintOf).orEmpty()
}

private fun fingerprintOf(signing: ReleaseSigning): String? {
    // El tipo por defecto (PKCS12) también abre almacenes JKS (compatibilidad del JDK).
    val keyStore = KeyStore.getInstance(KeyStore.getDefaultType())
    signing.storeFile.inputStream().use { keyStore.load(it, signing.storePassword.toCharArray()) }
    val certificate = keyStore.getCertificate(signing.keyAlias) ?: return null
    return MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString("") { "%02x".format(it) }
}

private const val KEYSTORE_PROPERTIES = "keystore.properties"
