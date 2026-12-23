package dev.angel.sonora.core.data.problems

/**
 * Quita lo personal de un texto técnico antes de guardarlo: el registro, los fallos y los cierres se mandan por correo.
 * De cada dirección web quedan el esquema y el servidor (la del audio lleva firmas); se ocultan las `content://` y las
 * rutas del almacenamiento, que traen nombres de canciones y carpetas. Las líneas `at paquete.Clase(...)` no se tocan:
 * son lo que sirve para encontrar el fallo.
 */
object Redaction {
    fun clean(text: String): String = text.lines().joinToString("\n") { line ->
        if (STACK_FRAME.matches(line)) {
            line
        } else {
            line.replace(CONTENT_URI, "content://<oculto>")
                .replace(URL) { "${it.groupValues[1]}://${it.groupValues[2]}/…" }
                .replace(STORAGE_PATH, "<ruta>")
        }
    }

    private val STACK_FRAME = Regex("""^\s*at [\w$.<>/]+\(.*\)\s*$""")
    private val CONTENT_URI = Regex("""content://\S+""")
    private val URL = Regex("""\b(https?)://([^/\s?#:]+(?::\d+)?)\S*""")

    /**
     * Hasta donde Android empieza a contar qué pasó, no hasta el primer espacio: de "/storage/…/Mi canción.mp3: open
     * failed" quedaba "canción.mp3" a la vista.
     */
    private val STORAGE_PATH = Regex(
        """/(?:storage|sdcard|mnt/media_rw|data/user|data/data)/.*?""" +
            """(?=: open failed|: E[A-Z]+ \(| \((?:No such file|Permission denied|Is a directory|Read-only|No space)|"|$)""",
    )
}
