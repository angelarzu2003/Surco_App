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
