package dev.angel.sonora.update

import dev.angel.sonora.core.domain.recommendation.IaRelease
import dev.angel.sonora.core.domain.recommendation.IaVariant
import org.json.JSONObject

/**
 * Los modelos de IA publicados en `sonora-releases` (ADR 0035): cada uno es un pre-release `ia-ligero-v<N>` o
 * `ia-completo-v<N>` con sus archivos adjuntos. Son pre-release para que el aviso de versiones de la app no los vea.
 */
internal object IaReleases {

    /**
     * Un archivo adjunto del Release. [mirror] es la misma copia en Cloudflare R2 ([MIRROR]): se prueba primero porque
     * GitHub da ~100 KB/s por conexión. Da igual de dónde llegue: la firma y las sumas del manifiesto deciden.
     */
    data class Asset(val name: String, val url: String, val bytes: Long, val mirror: String? = null)

    /** Un modelo publicado con lo que hay que bajar y la firma de su manifiesto ([IaSignature]). */
    data class Published(val release: IaRelease, val tag: String, val assets: List<Asset>, val signature: Asset)

    /** Lo que forma un modelo; lo demás adjunto (si hubiera) no se baja. */
    val FILES = listOf("manifiesto.json", "usuario.tflite", "cancion.tflite", "mapa.bin", "canciones.db", "prueba.json")

    /** Los archivos sin los que no se usa: `prueba.json` es opcional (solo para la comprobación interna). */
    val REQUIRED = FILES - "prueba.json"

    private val TAG = Regex("""^ia-(ligero|completo)-v(\d+)$""")

    /** El más nuevo de cada modelo en la lista de Releases (los que no son de IA se ignoran). */
    fun parse(json: String): Map<IaVariant, Published> = parse(listOf(json))

    /**
     * Lo mismo juntando varias páginas de la lista: GitHub da como mucho 100 por página y en un orden que no sirve
     * (todas las publicaciones tienen la misma fecha de etiqueta). Con 56 publicaciones y una sola página de 50, la
     * IA completa v3 quedaba en la segunda y los teléfonos no la veían.
     */
    fun parse(pages: List<String>): Map<IaVariant, Published> = ReleasePages.releases(pages)
        .mapNotNull(::parseOne)
        .groupBy { it.release.variant }
        .mapValues { (_, list) -> list.maxBy { it.release.version } }

    private fun parseOne(release: JSONObject): Published? {
        if (release.optBoolean("draft")) return null
        val tag = release.optString("tag_name")
        val match = TAG.find(tag) ?: return null
        val variant = IaVariant.entries.firstOrNull { it.key == match.groupValues[1] } ?: return null
        val attached = release.optJSONArray("assets")?.let { list ->
            (0 until list.length()).map { list.getJSONObject(it) }.mapNotNull { asset ->
                val name = asset.optString("name")
                val url = asset.optString("browser_download_url")
                if ((name in FILES || name == IaSignature.FILE) && isOfficial(url)) {
                    Asset(name, url, asset.optLong("size"), "$MIRROR/$tag/$name")
                } else {
                    null
                }
            }
        }.orEmpty()
        val assets = attached.filter { it.name in FILES }
        if (!assets.map { it.name }.containsAll(REQUIRED)) return null
        // Sin manifiesto firmado no se ofrece: sus sumas son las que deciden qué archivos se usan.
        val signature = attached.firstOrNull { it.name == IaSignature.FILE } ?: return null
        return Published(
            IaRelease(variant, match.groupValues[2].toInt(), assets.sumOf { it.bytes }, release.optString("body").trim()),
            tag,
            assets,
            signature,
        )
    }

    /**
     * Los modelos que se actualizan solos: los que están en el teléfono, bajados desde Surco (versión 1 o más; uno
     * copiado a mano, versión 0, no se toca) y con una versión publicada más nueva. En el orden de [IaVariant].
     */
    fun updatesFor(installed: Map<IaVariant, Int>, published: Map<IaVariant, Int>): List<IaVariant> = IaVariant.entries.filter { variant ->
        val have = installed[variant] ?: return@filter false
        have > 0 && (published[variant] ?: 0) > have
    }

    /** El espejo de los modelos en Cloudflare R2 (Worker `surco-modelos`, F:\IA\modelos): `<espejo>/<tag>/<archivo>`. */
    const val MIRROR = "https://surco-modelos.surco-angel.workers.dev"

    /** Solo se baja lo adjunto a un Release del repositorio público de la app. */
    fun isOfficial(url: String): Boolean = url.startsWith("https://github.com/${GitHubUpdateNotice.REPOSITORY}/releases/download/")

    /** Las sumas del manifiesto (`"archivos": {"mapa.bin": {"sha256": …}}`); vacío si no se entiende. */
    fun checksums(manifest: String): Map<String, String> {
        val files = runCatching { JSONObject(manifest).optJSONObject("archivos") }.getOrNull() ?: return emptyMap()
        return files.keys().asSequence().mapNotNull { name ->
            files.optJSONObject(name)?.optString("sha256")?.takeIf { it.isNotBlank() }?.let { name to it.lowercase() }
        }.toMap()
    }

    /** La lista publicada de artistas de música hecha con IA (`ia-artistas/artistas-ia.txt`). */
    const val AI_LIST_URL = "https://github.com/${GitHubUpdateNotice.REPOSITORY}/releases/download/ia-artistas/artistas-ia.txt"

    /**
     * Artistas confirmados como hechos con IA (prensa, 2025): nunca se recomiendan, aunque no se haya bajado nada.
     * Lo dudoso no va aquí sino en la lista publicada, que se puede corregir sin sacar otra versión.
     */
    val BUILT_IN_AI_ARTISTS = setOf("The Velvet Sundown", "Breaking Rust", "Xania Monet")

    /** Un artista por línea; las vacías y las que empiezan con "#" (comentarios) no cuentan. */
    fun parseAiList(text: String): Set<String> =
        text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toSet()

    /** La versión que escribe la PC en el manifiesto ("2026-11-29-paso596k"). */
    fun manifestVersion(manifest: String): String? = runCatching { JSONObject(manifest).optString("version") }.getOrNull()?.takeIf {
        it.isNotBlank()
    }
}
