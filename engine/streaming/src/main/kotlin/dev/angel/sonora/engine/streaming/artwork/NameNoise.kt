package dev.angel.sonora.engine.streaming.artwork

/**
 * Lo que algunos archivos llevan pegado a su nombre y ningún catálogo entiende: la afinación ("432Hzあっちゅうま ACCHUMA - 7co")
 * y la página de donde salieron ("[sitio.ru] Where Them Girls At"). Con eso en la búsqueda, ninguno encuentra nada.
 */
internal object NameNoise {
    private val TUNING = Regex("(?<![0-9])[0-9]{3}\\s?hz(?![a-z])", RegexOption.IGNORE_CASE)

    /** Solo terminaciones de páginas: "J.Balvin", "will.i.am" y "Dr.Dre" son artistas. */
    private const val NAME = "[a-z0-9-]+(?:\\.[a-z0-9-]+)*"
    private const val COMMON = "(?:com|net|org|info|ru|su|ua|cc|ws|xyz|biz|mobi)(?:\\.[a-z]{2})?"

    /** Estas son también palabras: solo valen si la página es lo único que hay entre los corchetes. */
    private const val WORDS = "by|kz|club|site|online|top|pro|me|to|fm|io|mx|es"
    private val SITE = Regex(
        "[\\[(【]\\s*$NAME\\.(?:$COMMON|$WORDS)\\s*[\\])】]|(?<![a-z0-9.@-])$NAME\\.$COMMON(?![a-z0-9.])",
        RegexOption.IGNORE_CASE,
    )
    private val EMPTY_BRACKETS = Regex("[\\[(【]\\s*[\\])】]")
    private val SPACES = Regex("\\s+")

    /** ¿El nombre dice de qué página salió? */
    fun namesSite(name: String): Boolean = SITE.containsMatchIn(name)

    /** [name] sin eso; null si no trae nada de eso o si no queda nada. */
    fun without(name: String): String? {
        val clean = name.replace(TUNING, " ").replace(SITE, " ").takeIf { it != name } ?: return null
        val rest = clean.replace(EMPTY_BRACKETS, " ").replace(SPACES, " ").trim { it in EDGES }
        return rest.takeIf { it.any(Char::isLetterOrDigit) }
    }

    private const val EDGES = " -–—|_~"
}
