package dev.angel.sonora.core.data.problems

/**
 * Quita lo personal de un texto técnico antes de guardarlo: el registro, los fallos y los cierres se mandan por correo.
 * De cada dirección web quedan el esquema y el servidor (la del audio lleva firmas); se ocultan las `content://` y las
 * rutas del almacenamiento, que traen nombres de canciones y carpetas, y las direcciones IP (Android escribe la del
 * teléfono en "failed to connect to … from /192.168.1.20"). Las líneas `at paquete.Clase(...)` no se tocan:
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
                .replace(IP_V4, "<ip>")
                .replace(IP_V6, "<ip>")
        }
    }

    private val STACK_FRAME = Regex("""^\s*at [\w$.<>/]+\(.*\)\s*$""")
    private val CONTENT_URI = Regex("""content://\S+""")
    private val URL = Regex("""\b(https?)://([^/\s?#:]+(?::\d+)?)\S*""")

    private val IP_V4 = Regex("""(?<![\w.])/?(?:\d{1,3}\.){3}\d{1,3}(?![\w.]*\d)""")

    /** Con "::" o las 8 partes: así no se confunde con una hora ("12:34:56"). */
    private val IP_V6 = Regex(
        """(?<![\w:.])/?(?:(?:[0-9a-fA-F]{1,4}:){7}[0-9a-fA-F]{1,4}|""" +
            """(?:[0-9a-fA-F]{1,4}:){1,6}(?::[0-9a-fA-F]{1,4}){1,6}|::1)(?:%\w+)?(?![\w:])""",
    )

    /**
     * Hasta donde Android empieza a contar qué pasó, no hasta el primer espacio: de "/storage/…/Mi canción.mp3: open
     * failed" quedaba "canción.mp3" a la vista.
     */
    private val STORAGE_PATH = Regex(
        """/(?:storage|sdcard|mnt/media_rw|data/user|data/data)/.*?""" +
            """(?=: open failed|: E[A-Z]+ \(| \((?:No such file|Permission denied|Is a directory|Read-only|No space)|"|$)""",
    )
}
