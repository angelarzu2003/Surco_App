package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.recommendation.VectorEngine
import dev.angel.sonora.core.domain.recommendation.VectorSpace

/**
 * El índice de vectores de la última carga del gusto, reusado mientras lo analizado sea lo mismo: antes se rehacía en
 * cada actualización de Inicio (cada 10 canciones), lo que cuesta con bibliotecas grandes. Inicio, la radio y los mixes
 * de ánimo pueden estar usándolo a la vez, así que cada uno recibe un préstamo ([lease]) y el índice nativo solo se
 * libera cuando ya hay uno más nuevo y nadie usa el viejo.
 */
internal class SharedVectorSpace(private val engine: VectorEngine) {

    private class Entry(val key: List<TrackId>, val space: VectorSpace) {
        var users = 0
        var retired = false
    }

    private var current: Entry? = null

    /** Un préstamo del índice de [ids] (en ese orden) con sus [vectors]; hay que cerrarlo al terminar. */
    @Synchronized
    fun lease(ids: List<TrackId>, vectors: () -> List<FloatArray>): VectorSpace {
        val entry = current?.takeIf { it.key == ids } ?: Entry(ids, engine.index(vectors())).also { fresh ->
            current?.let(::retire)
            current = fresh
        }
        entry.users++
        return Lease(entry)
    }

    @Synchronized
    private fun release(entry: Entry) {
        entry.users--
        if (entry.retired && entry.users == 0) entry.space.close()
    }

    @Synchronized
    private fun retire(entry: Entry) {
        entry.retired = true
        if (entry.users == 0) entry.space.close()
    }

    private inner class Lease(private val entry: Entry) : VectorSpace by entry.space {
        private var closed = false

        override fun close() = synchronized(this@SharedVectorSpace) {
            if (!closed) {
                closed = true
                release(entry)
            }
        }
    }
}
