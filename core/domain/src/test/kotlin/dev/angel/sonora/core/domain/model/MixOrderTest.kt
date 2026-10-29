package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MixOrderTest {

    private fun f(id: Long, bpm: Float, key: Int, major: Boolean = true, energy: Float = 0.5f) = TrackFeatures(
        trackId = TrackId(id), bpm = bpm, beatStrength = 0.5f, key = key, major = major, keyConfidence = 0.8f, energy = energy,
        loudnessLufs = -10f, brightness = 0.5f, spectralCutoffHz = 20_000f, suspectedLossy = false, suspectedUpsampled = false,
        embedding = FloatArray(4), version = 3, analyzedAtMs = 0,
    )

    @Test
    fun `each next song fits the previous one by key and tempo, unanalysed ones go last`() {
        val current = f(1, 120f, key = 0) // 8B
        val upcoming = listOf(
            "lejana" to f(2, 150f, key = 6), // 2B, tempo lejano
            "sin-analisis" to null,
            "vecina" to f(3, 122f, key = 7), // 9B, ±8 %
            "relativa" to f(4, 124f, key = 4, major = false), // Mi menor = 9A, relativa de 9B
        )
        assertEquals(listOf("vecina", "relativa", "lejana", "sin-analisis"), MixOrder.order(current, upcoming))
    }

    @Test
    fun `tempo matches within eight percent or at double and half time`() {
        assertTrue(MixOrder.tempoCompatible(120f, 128f))
        assertTrue(MixOrder.tempoCompatible(140f, 70f))
        assertFalse(MixOrder.tempoCompatible(120f, 135f))
        assertFalse(MixOrder.tempoCompatible(0f, 120f))
    }
}
