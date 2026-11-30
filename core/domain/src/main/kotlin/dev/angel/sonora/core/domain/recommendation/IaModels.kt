package dev.angel.sonora.core.domain.recommendation

import java.io.File
import kotlinx.coroutines.flow.StateFlow

/** Con qué se arman las recomendaciones (Ajustes → Algoritmo de recomendación). */
enum class RecommendationAlgorithm {
    /** El de siempre: cómo suena, tus artistas y lo que sugiere YouTube. No baja nada. */
    CURRENT,

    /** IA ligera (~600 MB): aprende de lo que la gente escucha junto. */
    IA_LIGHT,

    /** IA completa (~1.2 GB): igual, con un mapa de canciones más grande. */
    IA_FULL,
}

/** Las dos IA que se pueden bajar; [key] es como se llaman en los Releases (`ia-ligero-v3`). */
enum class IaVariant(val key: String) {
    LIGHT("ligero"),
    FULL("completo"),
    ;

    val algorithm: RecommendationAlgorithm get() = if (this == LIGHT) RecommendationAlgorithm.IA_LIGHT else RecommendationAlgorithm.IA_FULL
}

/** Un modelo publicado: su versión, cuánto pesa y qué mejora (las notas del Release). */
data class IaRelease(val variant: IaVariant, val version: Int, val bytes: Long, val notes: String)

/** La descarga de un modelo. */
sealed interface IaDownload {
    data object Idle : IaDownload

    /** Esperando Wi-Fi (o red) para empezar o seguir; [retrying]: falló un intento y vuelve a probar en un momento. */
    data class Waiting(val variant: IaVariant, val retrying: Boolean = false) : IaDownload

    data class Running(val variant: IaVariant, val doneBytes: Long, val totalBytes: Long) : IaDownload

    data class Failed(val variant: IaVariant) : IaDownload
}

/**
 * Un modelo en el teléfono: su versión, cuánto ocupa y en qué carpeta ([folder], como "Surco/ia"; null = la carpeta
 * propia de la app, que Android sí cuenta en el peso de la app).
 */
data class IaInstalled(val version: Int, val bytes: Long, val folder: String?)

data class IaModelsState(
    val algorithm: RecommendationAlgorithm = RecommendationAlgorithm.CURRENT,
    /** Los modelos que están en el teléfono. */
    val installedInfo: Map<IaVariant, IaInstalled> = emptyMap(),
    /** Lo publicado más nuevo de cada modelo (vacío hasta consultar, o sin red). */
    val available: Map<IaVariant, IaRelease> = emptyMap(),
    val download: IaDownload = IaDownload.Idle,
    /** Bajar solo con Wi-Fi (de fábrica sí: pesan cientos de MB). */
    val wifiOnly: Boolean = true,
) {
    /** Versión instalada de cada modelo (si está). */
    val installed: Map<IaVariant, Int> get() = installedInfo.mapValues { it.value.version }

    /** Hay una versión nueva de un modelo que ya tienes (actualizarlo es opcional). */
    val updates: List<IaRelease>
        get() = available.values.filter { release -> installed[release.variant]?.let { release.version > it } == true }
}

/**
 * Los modelos de IA de recomendaciones (ADR 0035): elegir el algoritmo, bajar o borrar un modelo y saber cuál usar.
 * Bajarlos y actualizarlos lo decide el usuario; sin modelo todo funciona con el algoritmo de siempre.
 */
interface IaModels {
    val state: StateFlow<IaModelsState>

    /** Pregunta qué modelos hay publicados (para "Más información" y las actualizaciones). */
    fun refresh()

    /** Elige el algoritmo; si es una IA que no está, la empieza a bajar (y hasta entonces sigue el de siempre). */
    fun choose(algorithm: RecommendationAlgorithm)

    /** Baja (o actualiza) un modelo. */
    fun download(variant: IaVariant)

    fun cancelDownload()

    fun setWifiOnly(wifiOnly: Boolean)

    /** Borra un modelo del teléfono; si era el elegido, vuelve el algoritmo de siempre. */
    fun remove(variant: IaVariant)

    /** La carpeta del modelo a usar ahora; null = el algoritmo de siempre. */
    fun activeDir(): File?

    /**
     * Artistas de música hecha con IA que nunca se recomiendan, con o sin modelo: los confirmados que trae la app y la
     * lista publicada (se actualiza sola, sin sacar otra versión). Nombres tal cual; quien los usa los normaliza.
     */
    fun aiArtists(): Set<String> = emptySet()
}
