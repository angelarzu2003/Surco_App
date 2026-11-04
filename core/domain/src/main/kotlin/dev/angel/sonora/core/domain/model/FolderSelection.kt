package dev.angel.sonora.core.domain.model

/**
 * Inclusión y exclusión de carpetas en bloque (Ajustes → Carpetas). Una carpeta excluida excluye también todo lo
 * que cuelga de ella (se compara por prefijo de la ruta), así que excluir "WhatsApp/" quita cientos de subcarpetas
 * de un solo toque.
 */
object FolderSelection {

    /** Carpetas que casi nunca son música: notas de voz, llamadas, tonos, WhatsApp/Telegram, podcasts. */
    private val NOT_MUSIC = Regex(
        "(whatsapp|telegram|signal|recordings?|grabaciones|voice|voz|call|llamadas|notifications?|notificaciones|" +
            "ringtones?|tonos|alarms?|alarmas|podcasts?|audiobooks?|audiolibros|android/media|android/data)",
        RegexOption.IGNORE_CASE,
    )

    fun isIncluded(path: String, excluded: Set<String>): Boolean = excluded.none { path.startsWith(it) }

    /** Primer nivel de la ruta ("Music/", "Download/", "WhatsApp/") para agrupar cientos de carpetas. */
    fun groupOf(path: String): String = path.trimStart('/').substringBefore('/') + "/"

    fun looksLikeNonMusic(path: String): Boolean = NOT_MUSIC.containsMatchIn(path)

    /**
     * Nuevo conjunto de exclusiones tras incluir o excluir [targets]. Al incluir una carpeta tapada por la exclusión
     * de una carpeta padre, esa exclusión se reemplaza por las hermanas (que siguen fuera) para no meter de más.
     */
    fun update(all: Collection<String>, excluded: Set<String>, targets: Collection<String>, include: Boolean): Set<String> {
        val targetSet = targets.toSet()
        if (targetSet.isEmpty()) return excluded
        if (!include) {
            // Lo que ya tapa una exclusión de un padre no hace falta guardarlo aparte.
            val compact = targetSet.filterNot { target -> targetSet.any { it != target && target.startsWith(it) } }
            return excluded.filterNot { e -> compact.any { e != it && e.startsWith(it) } }.toSet() + compact
        }
        val covering = excluded.filter { e -> targetSet.any { it.startsWith(e) } }.toSet()
        val kept = excluded - covering
        val stillOut = all.filter { path ->
            // Una carpeta padre de lo que se incluye no se puede excluir (taparía también a su hija).
            path !in targetSet && covering.any { path.startsWith(it) } && targetSet.none { path.startsWith(it) || it.startsWith(path) } &&
                isIncluded(path, kept)
        }
        return kept + stillOut
    }
}
