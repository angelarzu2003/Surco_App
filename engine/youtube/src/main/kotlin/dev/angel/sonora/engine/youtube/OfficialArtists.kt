package dev.angel.sonora.engine.youtube

import java.text.Normalizer

/**
 * Deja un solo resultado por artista y el oficial primero. YouTube Music devuelve varios canales con el mismo nombre:
 * el perfil del artista (foto del cantante, la mayoría de los suscriptores), el canal automático "- Topic" o VEVO (con
 * la portada de un álbum) y canales de fans. Antes se mostraban todos en el orden de YouTube y el oficial quedaba abajo.
 *
 * Por cada nombre se queda el verificado o, si ninguno lo está, el de más suscriptores (lo automático y lo de fans
 * pierden los empates). Los grupos se ordenan: primero el que se llama como lo buscado, luego verificados, luego por
 * suscriptores y al final el orden de YouTube.
 */
internal object OfficialArtists {

    /** Lo que trae NewPipe de cada canal. [subscribers] < 0 = YouTube no lo dio. */
    data class Candidate(
        val url: String,
        val name: String,
        val artworkUrl: String?,
        val verified: Boolean,
        val subscribers: Long,
        val position: Int,
    )

    private val MARKS = Regex("\\p{Mn}+")
    private val AUTO_SUFFIX = Regex("""\s*(-\s*topic|vevo|official|oficial)\s*$""", RegexOption.IGNORE_CASE)
    private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

    /** Canales que no son el artista: de fans, tributos, karaoke, letras, "lo mejor de". */
    private val FAN = Regex(
        """\b(fan ?page|fan ?club|fans|tribute|tributo|karaoke|lyrics|letras|cover band|best of|lo mejor de|archive)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** "Panic! At The Disco - Topic", "panicatthediscoVEVO" y "Panic! at the Disco" quedan iguales. */
    fun key(name: String): String {
        var text = name.trim()
        while (true) {
            val stripped = text.replace(AUTO_SUFFIX, "")
            if (stripped == text) break
            text = stripped
        }
        val plain = MARKS.replace(Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD), "")
        return NOT_WORD.replace(plain, "")
    }

    private fun isAutomatic(name: String): Boolean = AUTO_SUFFIX.containsMatchIn(name.trim())

    fun rank(query: String, candidates: List<Candidate>): List<Candidate> {
        val wanted = key(query)
        val real = candidates.filterNot { FAN.containsMatchIn(it.name) }.ifEmpty { candidates }
        val best = real.groupBy { key(it.name).ifEmpty { it.url } }.values.map { group ->
            group.sortedWith(
                compareByDescending<Candidate> { it.verified }
                    .thenByDescending { it.subscribers }
                    .thenBy { isAutomatic(it.name) }
                    .thenBy { it.position },
            ).first()
        }
        return best.sortedWith(
            compareByDescending<Candidate> { key(it.name) == wanted }
                .thenByDescending { it.verified }
                .thenByDescending { it.subscribers }
                .thenBy { it.position },
        )
    }
}
