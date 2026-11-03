package dev.angel.sonora.update

/**
 * Las notas del Release como se leen en el cuadro: solo las mejoras. Lo que va después de [PAGE_ONLY] (el enlace de
 * descarga y los pasos para quien viene de 1.7.1) es para la página de GitHub; los enlaces y el formato se quitan.
 */
internal object UpdateNotes {
    /** Comentario de HTML: GitHub no lo muestra en la página. */
    const val PAGE_ONLY = "<!-- solo-pagina -->"

    private val LINK = Regex("""\[([^\]]+)]\([^)]*\)""")
    private val INSTRUCTIONS = listOf("Descargar", "Si todavía tienes", "Si tienes la 1.8")

    fun forDialog(notes: String): String = notes.substringBefore(PAGE_ONLY)
        .lines()
        .map { it.replace(LINK, "$1").replace("**", "").trim() }
        // Notas de antes de esta marca: se quitan igual las líneas con enlaces o con pasos de instalación.
        .filterNot { line -> "http" in line || "github.com" in line || INSTRUCTIONS.any(line::startsWith) }
        .map { line ->
            when {
                line.startsWith("- ") || line.startsWith("* ") -> "• " + line.drop(2)
                line.startsWith("#") -> line.trimStart('#').trim()
                else -> line
            }
        }
        .joinToString("\n")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()
}
