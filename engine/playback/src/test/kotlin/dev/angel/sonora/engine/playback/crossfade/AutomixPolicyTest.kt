package dev.angel.sonora.engine.playback.crossfade

import dev.angel.sonora.core.domain.model.TrackFeatures
import dev.angel.sonora.core.domain.model.TrackId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutomixPolicyTest {

    private fun features(bpm: Float, mixIn: Long? = null, mixOut: Long? = null, fade: Long? = null) = TrackFeatures(
        trackId = TrackId(1), bpm = bpm, beatStrength = 0.5f, key = 0, major = true, keyConfidence = 0.5f, energy = 0.5f,
        loudnessLufs = -10f, brightness = 0.5f, spectralCutoffHz = 20_000f, suspectedLossy = false, suspectedUpsampled = false,
        embedding = FloatArray(4), version = 3, analyzedAtMs = 0, mixInMs = mixIn, mixOutMs = mixOut, mixFadeMs = fade,
    )

    @Test
    fun `mixes from the outgoing beat into the incoming first beat with the suggested fade`() {
        val plan = AutomixPolicy.plan(features(120f, mixOut = 180_000, fade = 8_000), features(124f, mixIn = 1_250), 200_000)!!
        assertEquals(180_000L, plan.startAtMs)
        assertEquals(1_250L, plan.incomingStartMs)
        assertEquals(8_000L, plan.fadeMs)
        assertEquals(120f / 124f, plan.incomingSpeed, 1e-4f)
    }

    @Test
    fun `tempo is only matched within eight percent, also at double or half time`() {
        assertEquals(128f / 126f, AutomixPolicy.tempoRatio(128f, 126f), 1e-4f)
        assertEquals(140f / 140f, AutomixPolicy.tempoRatio(140f, 70f), 1e-4f)
        assertEquals(1f, AutomixPolicy.tempoRatio(120f, 100f))
        assertEquals(1f, AutomixPolicy.tempoRatio(null, 120f))
    }

    @Test
    fun `without analysis it fades at the end, and short songs are not mixed`() {
        val plan = AutomixPolicy.plan(null, features(120f, mixIn = 900), 200_000)!!
        assertEquals(200_000L - AutomixPolicy.FALLBACK_FADE_MS, plan.startAtMs)
        assertEquals(900L, plan.incomingStartMs)
        assertEquals(1f, plan.incomingSpeed)
        assertNull(AutomixPolicy.plan(null, null, 8_000))
    }

    @Test
    fun `the fade never runs past the end of the outgoing song`() {
        val plan = AutomixPolicy.plan(features(120f, mixOut = 195_000, fade = 16_000), null, 200_000)!!
        assertEquals(5_000L, plan.fadeMs)
        assertEquals(0L, plan.incomingStartMs)
    }

    @Test
    fun `speed ramps linearly back to normal`() {
        assertEquals(1.04f, AutomixPolicy.rampSpeed(0f, 1.04f, 1f), 1e-6f)
        assertEquals(1.02f, AutomixPolicy.rampSpeed(0.5f, 1.04f, 1f), 1e-6f)
        assertEquals(1f, AutomixPolicy.rampSpeed(2f, 1.04f, 1f), 1e-6f)
    }
}
