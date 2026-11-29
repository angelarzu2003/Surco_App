package dev.angel.sonora.engine.recommender.ia

import java.text.Normalizer
import kotlin.math.floor
import kotlin.math.ln

/**
 * Las mismas claves y escalones que usa la PC al armar el mapa (ADR 0035): si algo cambia aquí, deja de coincidir con
 * `canciones.db` y con `prueba.json`.
 */
internal object IaKeys {
    private val MARKS = Regex("\\p{Mn}+")
    private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

    /** Lo que separa al artista principal de los demás: `,`, `&`, `feat`, `ft`, ` x `, `with`, ` y `. */
    private val MAIN_ARTIST_END = Regex("\\s*,|\\s*&|\\s+feat\\b|\\s+ft\\b|\\s+x\\s|\\s+with\\s|\\s+y\\s", RegexOption.IGNORE_CASE)

    /** Lo que va entre paréntesis o corchetes. */
    private val BRACKETS = Regex("\\([^)]*\\)|\\[[^]]*]")
    private const val SUFFIX_DASH = " - "

    /** Minúsculas, NFKD, sin marcas, todo lo que no es letra o número a un espacio, sin espacios a los lados. */
    fun clave(text: String): String {
        val decomposed = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFKD)
        return NOT_WORD.replace(MARKS.replace(decomposed, ""), " ").trim()
    }

    /** La clave de lo que va antes del primer separador de artistas ("Bad Bunny, Jhay Cortez" → "bad bunny"). */
    fun mainArtist(artist: String): String {
        val cut = MAIN_ARTIST_END.find(artist)?.range?.first ?: artist.length
        return clave(artist.substring(0, cut))
    }

    /** La clave del título sin paréntesis, corchetes ni lo que sigue a " - " ("De Música Ligera - Remasterizado 2007"). */
    fun baseTitle(title: String): String = clave(BRACKETS.replace(title.substringBefore(SUFFIX_DASH), " "))

    /** Dos versiones de la misma canción (remaster, radio edit, en vivo) tienen la misma. */
    fun version(artist: String, title: String): String = mainArtist(artist) + "|" + baseTitle(title)

    private const val QUICK_SECONDS = 30.0
    private const val SKIP_STEP = 1
    private const val FIRST_STEP = 2
    private const val MAX_STEP = 63
    private const val GROWTH = 1.25

    /** Escalón cuando no se sabe cuánto duró. */
    const val UNKNOWN_STEP = 10

    /** Escalón del tiempo entre el inicio de una escucha y el de la siguiente (en segundos). */
    fun timeStep(seconds: Double): Int = if (seconds < QUICK_SECONDS) {
        SKIP_STEP
    } else {
        minOf(MAX_STEP, FIRST_STEP + floor(ln(seconds / QUICK_SECONDS) / ln(GROWTH)).toInt())
    }
}
