package dev.angel.sonora.core.domain.model

/**
 * Nombres de los archivos descargados. Salen de la fuente y el id (solo letras, números, - y _): el título nunca se
 * usa como ruta, así no hay escritura fuera de la carpeta (`../`). Con el mismo nombre se vuelven a encontrar las
 * descargas de `Sonora/Descargas` después de reinstalar (ADR 0029).
 */
object DownloadNames {
    private val UNSAFE = Regex("[^A-Za-z0-9_-]")

    private val FILE = Regex("(audius|jamendo|youtube|archive)_[A-Za-z0-9_-]+\\.[a-z0-9]{3,4}(\\.senc)?")

    private const val WEBM = "webm"

    /** El mismo archivo que [WEBM], con el nombre que lleva cuando solo trae sonido. */
    private const val WEBM_AUDIO = "mka"

    /** El archivo se llama como una descarga de Surco (una canción del usuario en la misma carpeta no). */
    fun isDownload(fileName: String): Boolean = FILE.matches(fileName)

    /**
     * El nombre con que se guarda [fileName]. El sonido de YouTube viene en WebM, y para Android un `.webm` siempre es un
     * video, aunque solo traiga sonido: la galería enseñaba las canciones descargadas como videos en negro. WebM es
     * Matroska: con `.mka` es el mismo archivo y cuenta como música. Lo que no es una descarga se queda como está.
     */
    fun saved(fileName: String): String =
        if (isDownload(fileName) && fileName.endsWith(".$WEBM")) fileName.removeSuffix(WEBM) + WEBM_AUDIO else fileName

    fun baseName(source: TrackSource, sourceId: String): String = "${source.key}_${sourceId.replace(UNSAFE, "_")}"

    fun extensionFor(mimeType: String?): String {
        val mime = mimeType?.lowercase().orEmpty()
        return when {
            "flac" in mime -> "flac"
            "webm" in mime -> "webm"
            "opus" in mime || "ogg" in mime -> "ogg"
            "mp4" in mime || "m4a" in mime || "aac" in mime -> "m4a"
            "wav" in mime -> "wav"
            else -> "mp3"
        }
    }

    /** El tipo de un archivo ya descargado, por su extensión. */
    fun mimeFor(extension: String): String = when (extension.lowercase()) {
        "flac" -> "audio/flac"
        WEBM, WEBM_AUDIO -> "audio/webm"
        "ogg" -> "audio/ogg"
        "m4a" -> "audio/mp4"
        "wav" -> "audio/wav"
        else -> "audio/mpeg"
    }
}
