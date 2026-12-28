package dev.angel.sonora.engine.youtube

/**
 * YouTube Music deja de contestar las búsquedas de una red que pregunta mucho (403 con su página "Sorry…", o 429), y seguir
 * preguntando lo alarga. Desde el primer rechazo se le deja en paz [REST_MS]: mientras tanto contestan enseguida las fuentes de
 * reserva, sin esperar otro rechazo. En otra red ([network]) se pregunta como siempre.
 */
internal class SearchRest(private val network: () -> Long?, private val nowMs: () -> Long = { System.nanoTime() / NANOS_PER_MS }) {
    private var refused: Refusal? = null

    private data class Refusal(val network: Long?, val untilMs: Long)

    @get:Synchronized
    val isResting: Boolean get() = refused?.let { nowMs() < it.untilMs && network() == it.network } == true

    @Synchronized
    fun onAnswer(code: Int) {
        refused = if (code in REFUSALS) Refusal(network(), nowMs() + REST_MS) else null
    }

    companion object {
        const val REST_MS = 5 * 60_000L
        private const val NANOS_PER_MS = 1_000_000L
        private val REFUSALS = setOf(403, 429)
    }
}
