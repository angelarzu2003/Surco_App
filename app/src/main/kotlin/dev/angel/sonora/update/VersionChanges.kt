package dev.angel.sonora.update

import java.text.Normalizer

/** Un cambio de las notas. [title] sale de lo que va antes de los dos puntos ("Widget más grande: con portada…"). */
internal data class Change(val title: String?, val text: String)

/** Un apartado que no es lo nuevo, ni mejoras, ni correcciones: "¿Encontraste un fallo?", "Xbox y TV"… */
internal data class ExtraChanges(val title: String, val items: List<String>)

/** Las notas de una versión (o de varias juntas, si se saltó alguna) separadas para el mosaico. */
internal data class VersionChanges(
    val news: List<Change>,
    val improvements: List<String>,
    val fixes: List<String>,
    val extras: List<ExtraChanges>,
) {
    companion object {
        private const val BULLET = "• "

        /** Más largo que esto ya no es un título, es una frase con dos puntos. */
        private const val MAX_TITLE = 34
        private val VERSION = Regex("""(Surco|Sonora) \d.*""")
        private val QUOTES = charArrayOf('«', '»', '"', '“', '”')
        private val NEWS = setOf("implementaciones nuevas", "novedades", "lo nuevo", "nuevo")
        private val IMPROVEMENTS = setOf("mejoras")
        private val FIXES = setOf("correcciones", "errores solucionados", "errores corregidos", "arreglos")

        fun of(notes: String): VersionChanges {
            val lines = UpdateNotes.forDialog(notes).lines().filter(String::isNotBlank)
            // Lo que no está bajo ningún título (las notas viejas eran una sola lista) es lo nuevo.
            val sections = linkedMapOf("" to linkedSetOf<String>())
            var current = ""
            lines.forEachIndexed { index, line ->
                val isTitle = !line.startsWith(BULLET) && lines.getOrNull(index + 1)?.startsWith(BULLET) == true
                when {
                    // Varias versiones juntas: cada una empieza sin apartado.
                    VERSION.matches(line) -> current = ""

                    isTitle -> current = line

                    else -> sections.getOrPut(current, ::linkedSetOf).add(line.removePrefix(BULLET))
                }
            }
            val news = mutableListOf<String>()
            val improvements = mutableListOf<String>()
            val fixes = mutableListOf<String>()
            val extras = mutableListOf<ExtraChanges>()
            sections.forEach { (title, items) ->
                when (plain(title)) {
                    "", in NEWS -> news += items
                    in IMPROVEMENTS -> improvements += items
                    in FIXES -> fixes += items
                    else -> extras += ExtraChanges(title, items.toList())
                }
            }
            return VersionChanges(news.map(::change), improvements, fixes, extras)
        }

        private fun change(line: String): Change {
            val title = line.substringBefore(": ", "").trim(*QUOTES)
            if (title.isEmpty() || title.length > MAX_TITLE) return Change(null, line)
            return Change(title, line.substringAfter(": ").replaceFirstChar(Char::uppercase))
        }

        /** En minúsculas y sin acentos, para comparar. */
        fun plain(text: String): String = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").trim()
    }
}
