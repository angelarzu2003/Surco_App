package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.testing.FakeVectorEngine
import org.junit.Assert.assertEquals
import org.junit.Test

class SharedVectorSpaceTest {
    private val engine = FakeVectorEngine()
    private val shared = SharedVectorSpace(engine)
    private val vectors = { listOf(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)) }
    private val ids = listOf(TrackId(1), TrackId(2))

    @Test
    fun `the same analyzed songs reuse the index instead of building it again`() {
        shared.lease(ids, vectors).close()
        shared.lease(ids, vectors).close()
        assertEquals(1, engine.built)
        assertEquals(0, engine.closed)
    }

    @Test
    fun `a newer index frees the old one only when nobody is using it anymore`() {
        val homeRefresh = shared.lease(ids, vectors)
        // Mientras Inicio lo usa se analizó otra canción y la radio pide el índice nuevo.
        val radio = shared.lease(ids + TrackId(3)) { vectors() + floatArrayOf(1f, 1f) }
        assertEquals(2, engine.built)
        assertEquals(0, engine.closed)

        homeRefresh.close()
        assertEquals(1, engine.closed)
        homeRefresh.close() // cerrar dos veces no libera de más
        radio.close()
        assertEquals(1, engine.closed)
    }
}
