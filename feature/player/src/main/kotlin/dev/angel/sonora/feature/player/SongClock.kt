package dev.angel.sonora.feature.player

import kotlin.math.abs

/**
 * La posición de la canción entre dos avisos del reproductor (llegan cada medio segundo): avanza sola con el reloj y cada
 * aviso la corrige de a poco, para que el resaltado de la letra no dé tirones. Un salto (adelantar, otra canción) sí es
 * de golpe.
 */
internal class SongClock {
    private var anchorMs = 0f
    private var anchorNs = 0L
    private var rate = 0f
    private var shown = 0f

    fun run(playing: Boolean, speed: Float, nowNs: Long) {
        anchorMs = at(nowNs).toFloat()
        anchorNs = nowNs
        rate = if (playing) speed else 0f
    }

    fun sync(positionMs: Long, nowNs: Long) {
        val expected = anchorMs + elapsed(nowNs)
        val off = positionMs - expected
        if (abs(off) > JUMP_MS) {
            anchorMs = positionMs.toFloat()
            shown = anchorMs
        } else {
            anchorMs = expected + off / SMOOTHING
        }
        anchorNs = nowNs
    }

    /** Nunca retrocede por una corrección pequeña. */
    fun at(nowNs: Long): Long {
        shown = maxOf(shown, anchorMs + elapsed(nowNs))
        return shown.toLong()
    }

    private fun elapsed(nowNs: Long): Float = (nowNs - anchorNs) / NS_PER_MS * rate

    private companion object {
        const val JUMP_MS = 300f
        const val SMOOTHING = 3f
        const val NS_PER_MS = 1_000_000f
    }
}
