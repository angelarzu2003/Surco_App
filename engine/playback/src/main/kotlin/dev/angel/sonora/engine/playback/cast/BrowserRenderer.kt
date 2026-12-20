package dev.angel.sonora.engine.playback.cast

import java.io.IOException

/**
 * La página de Surco abierta en un navegador (Edge de la Xbox, una tele, una PC) como aparato que reproduce. No hay a
 * quién mandarle órdenes: la página pregunta cada medio segundo ([exchange]), dice cómo va (canción, estado, posición) y
 * recibe lo que debe hacer (qué canción, sonar o pausar, adelantar, volumen). [CastPlayer] la maneja igual que a la Xbox.
 *
 * Solo una página manda a la vez: la primera en la que se presionó "Escuchar aquí". Si deja de preguntar unos segundos
 * (se cerró, se apagó la Xbox), otra puede tomar su lugar.
 */
internal class BrowserRenderer(private val now: () -> Long) : CastRenderer {

    /** Lo que sigue en la cola, en JSON (lo pone el teléfono; la página lo muestra en "A continuación"). */
    @Volatile
    var upcoming: String = "[]"

    /** La primera vez que una página presiona "Escuchar aquí": entonces la música pasa a ella. */
    @Volatile
    var onReady: (() -> Unit)? = null

    private val lock = Any()

    /**
     * Distinto en cada transmisión: una página que se quedó abierta en la Xbox lo ve cambiar y empieza de cero (las
     * canciones se vuelven a contar desde 1 y, sin esto, podría creer que ya tiene la primera).
     */
    private val session = kotlin.random.Random.nextLong().toULong().toString(SESSION_RADIX)

    // Lo que el teléfono quiere.
    private var track = 0
    private var url: String? = null
    private var meta = "{}"
    private var wantPlay = false
    private var stopped = true
    private var seekRev = 0
    private var seekMs = 0L
    private var volume = MAX_VOLUME

    // Lo último que dijo la página que manda.
    private var owner: String? = null
    private var lastReportAt = 0L
    private var reportedTrack = -1
    private var reportedState = NO_MEDIA
    private var reportedPositionMs = 0L
    private var reportedDurationMs = 0L
    private var announced = false

    override val hasVolume: Boolean = true

    override fun setUri(url: String, metadata: String) = synchronized(lock) {
        track++
        this.url = url
        meta = metadata
        wantPlay = false
        stopped = false
    }

    override fun currentUri(): String = synchronized(lock) { url.orEmpty() }

    override fun play() = synchronized(lock) {
        wantPlay = true
        stopped = false
    }

    override fun pause() = synchronized(lock) { wantPlay = false }

    override fun stop() = synchronized(lock) {
        wantPlay = false
        stopped = true
    }

    override fun seek(positionMs: Long) = synchronized(lock) {
        seekRev++
        seekMs = positionMs.coerceAtLeast(0)
    }

    /** Mientras la página no tome la canción nueva, está cargando (TRANSITIONING), como un aparato DLNA. */
    override fun transportState(): String = synchronized(lock) {
        checkAlive()
        when {
            url == null -> NO_MEDIA
            reportedTrack != track -> TRANSITIONING
            else -> reportedState
        }
    }

    override fun position(): DlnaRenderer.Position = synchronized(lock) {
        checkAlive()
        if (reportedTrack != track) DlnaRenderer.Position(0, 0) else DlnaRenderer.Position(reportedPositionMs, reportedDurationMs)
    }

    override fun volume(): Int = synchronized(lock) { volume }

    override fun setVolume(value: Int) = synchronized(lock) { volume = value.coerceIn(0, MAX_VOLUME) }

    private fun checkAlive() {
        if (owner == null || now() - lastReportAt > ALIVE_MS) throw IOException("La página del navegador no responde")
    }

    /**
     * Lo que manda la página: `c` (quién es), `r=1` (ya presionó "Escuchar aquí"), `t` (la canción que tiene), `s`
     * (estado), `p` y `d` (posición y duración en ms). Devuelve, en JSON, lo que debe hacer.
     */
    fun exchange(query: Map<String, String>): String {
        val client = query["c"]?.take(MAX_CLIENT_ID).orEmpty()
        val ready = query["r"] == "1"
        var firstReady = false
        val answer = synchronized(lock) {
            val time = now()
            val ownerGone = owner == null || time - lastReportAt > ALIVE_MS
            val canOwn = client == owner || ownerGone
            if (ready && client.isNotEmpty() && canOwn) {
                owner = client
                firstReady = !announced
                announced = true
            }
            if (client.isEmpty() || client != owner) return@synchronized waitingJson(busy = owner != null && !ownerGone)
            lastReportAt = time
            query["t"]?.toIntOrNull()?.let { reportedTrack = it }
            query["s"]?.takeIf { it in STATES }?.let { reportedState = it }
            query["p"]?.toLongOrNull()?.let { reportedPositionMs = it.coerceAtLeast(0) }
            query["d"]?.toLongOrNull()?.let { reportedDurationMs = it.coerceAtLeast(0) }
            stateJson()
        }
        if (firstReady) onReady?.invoke()
        return answer
    }

    private fun stateJson(): String = buildString {
        append("{\"owner\":true,\"session\":\"").append(session).append('"')
        append(",\"track\":").append(track)
        append(",\"url\":").append(WebJson.string(url))
        append(",\"meta\":").append(meta)
        append(",\"play\":").append(wantPlay)
        append(",\"stopped\":").append(stopped)
        append(",\"seek\":").append(seekRev)
        append(",\"seekMs\":").append(seekMs)
        append(",\"volume\":").append(volume)
        append(",\"upcoming\":").append(upcoming)
        append('}')
    }

    /** Para una página que todavía no presiona "Escuchar aquí" (o que llegó cuando otra ya sonaba). */
    private fun waitingJson(busy: Boolean): String = "{\"owner\":false,\"busy\":$busy,\"meta\":$meta}"

    companion object {
        /** Sin noticias de la página en este tiempo, se cuenta como que no responde (pregunta cada medio segundo). */
        const val ALIVE_MS = 4_000L
        const val MAX_VOLUME = 100
        private const val MAX_CLIENT_ID = 32
        private const val SESSION_RADIX = 36
        const val TRANSITIONING = "TRANSITIONING"
        const val NO_MEDIA = "NO_MEDIA_PRESENT"
        private val STATES = setOf(TrackEnd.PLAYING, TrackEnd.PAUSED, "STOPPED", TRANSITIONING)
    }
}

/** JSON a mano: la página solo necesita textos, números y listas sencillas. */
internal object WebJson {
    fun string(text: String?): String {
        if (text == null) return "null"
        val out = StringBuilder(text.length + 2).append('"')
        text.forEach { c ->
            val short = SHORT[c]
            when {
                short != null -> out.append(short)

                // Los menores que espacio y los que cierran un <script> o rompen JavaScript, escapados.
                c < ' ' || c in UNICODE -> out.append("\\u%04x".format(c.code))

                else -> out.append(c)
            }
        }
        return out.append('"').toString()
    }

    private val SHORT = mapOf('"' to "\\\"", '\\' to "\\\\", '\n' to "\\n", '\r' to "\\r", '\t' to "\\t")
    private val UNICODE = setOf('<', '>', '&', ' ', ' ')

    /** Los datos de una canción para la pantalla. */
    fun song(title: String, artist: String, album: String?, cover: String?, durationMs: Long?): String =
        "{\"title\":${string(title)},\"artist\":${string(artist)},\"album\":${string(album)}," +
            "\"cover\":${string(cover)},\"durationMs\":${durationMs?.takeIf { it > 0 } ?: 0}}"

    /** "a=1&b=x%20y" → mapa; lo que no se entiende se ignora. */
    fun query(text: String): Map<String, String> = text.split('&').mapNotNull { pair ->
        val key = pair.substringBefore('=').takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val value = try {
            java.net.URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8")
        } catch (_: IllegalArgumentException) {
            return@mapNotNull null
        }
        key to value
    }.toMap()
}
