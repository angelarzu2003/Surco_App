package dev.angel.sonora.engine.playback.cast

import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

/**
 * Las páginas del navegador, servidas por [CastServer]: `/<código>/` es el reproductor para la tele y
 * `/<código>/estado` lo que la página pregunta cada medio segundo. El código (4 cifras, el mismo siempre en este
 * teléfono) es para que otro de la red no abra la página por casualidad; tras [MAX_WRONG] intentos fallidos se deja de
 * contestar hasta la próxima vez que se transmita.
 */
internal class WebCastSite(private val code: String, private val page: () -> ByteArray, private val renderer: BrowserRenderer) :
    CastServer.WebRoutes {

    /** Cada conexión se atiende en su hilo: con un número suelto, intentos a la vez contaban como uno. */
    private val wrong = AtomicInteger()

    override fun handle(path: String, query: Map<String, String>): CastServer.WebPage? {
        val parts = path.trim('/').split('/')
        val first = parts.firstOrNull().orEmpty()
        if (first.isEmpty()) return CastServer.WebPage(HTML, HELP.toByteArray(Charsets.UTF_8))
        if (wrong.get() >= MAX_WRONG) return null
        if (!MessageDigest.isEqual(first.toByteArray(), code.toByteArray())) {
            if (first.all(Char::isDigit)) wrong.incrementAndGet()
            return null
        }
        return when (parts.getOrNull(1)) {
            null, "" -> CastServer.WebPage(HTML, page())
            "estado" -> CastServer.WebPage(JSON, renderer.exchange(query).toByteArray(Charsets.UTF_8))
            else -> null
        }
    }

    companion object {
        const val MAX_WRONG = 40
        private const val HTML = "text/html; charset=utf-8"
        private const val JSON = "application/json; charset=utf-8"

        /** Si se abre la dirección sin el código. */
        private const val HELP = "<!DOCTYPE html><html lang=\"es\"><meta charset=\"utf-8\"><title>Surco</title>" +
            "<body style=\"background:#111;color:#eee;font:2.4vw system-ui,sans-serif;display:grid;place-items:center;" +
            "height:100vh;margin:0;text-align:center\"><div><h1>Surco</h1><p>Escribe la dirección completa que te muestra " +
            "Surco en el teléfono, con el número del final.</p></div></body></html>"
    }
}
