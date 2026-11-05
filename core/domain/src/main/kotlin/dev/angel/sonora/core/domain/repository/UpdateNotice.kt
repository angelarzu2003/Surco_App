package dev.angel.sonora.core.domain.repository

import kotlinx.coroutines.flow.StateFlow

/**
 * Una versión de Sonora más nueva que la instalada. [url] es la página del Release; [apkUrl], el APK para descargar e
 * instalar desde la app (null si el Release no trae APK).
 */
data class AppUpdate(
    val version: String,
    val url: String,
    val notes: String,
    val apkUrl: String? = null,
    /** Parte de los teléfonos que la ven (0–100): para publicar de a poco y frenar si algo falla. */
    val rolloutPercent: Int = 100,
    /** La instalada es más vieja que la mínima del Release: el aviso no se puede cerrar. */
    val required: Boolean = false,
)

/** En qué va "Actualizar". */
sealed interface UpdateProgress {
    data object Idle : UpdateProgress

    data class Downloading(val percent: Int) : UpdateProgress

    /** Android pide permitir que Sonora instale apps: se abrió ese ajuste; al volver, tocar Actualizar otra vez. */
    data object NeedsPermission : UpdateProgress

    /** Descargada y verificada: Android la está instalando (al terminar cierra la app y la vuelve a abrir). */
    data object Installing : UpdateProgress

    data object Failed : UpdateProgress
}

/**
 * "Hay una versión nueva": se revisa al abrir la app y una vez al día (con notificación). null si no hay (o no se
 * pudo revisar).
 */
interface UpdateNotice {
    val available: StateFlow<AppUpdate?>
    val progress: StateFlow<UpdateProgress>

    fun check()

    /** Descarga el APK de [available] y abre el instalador de Android. */
    fun install()
}
