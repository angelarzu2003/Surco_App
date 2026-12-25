package dev.angel.sonora.feature.player

import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.testing.FakeLyricsOffsets
import dev.angel.sonora.core.testing.MainDispatcherRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LyricsOffsetViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val offsets = FakeLyricsOffsets()
    private val first = TrackId(1)
    private val second = TrackId(2)

    /** Se crea dentro de la prueba: antes todavía no hay hilo principal. */
    private val viewModel by lazy { LyricsOffsetViewModel(offsets) }

    @Test
    fun `each song remembers its own adjustment`() = runTest {
        viewModel.show(first)
        repeat(3) { viewModel.shift(LyricsOffsetViewModel.STEP_MS) }
        assertEquals(1_500L, viewModel.offset.first { it != 0L })

        viewModel.show(second)
        assertEquals(0L, viewModel.offset.first { it == 0L })
        viewModel.shift(-LyricsOffsetViewModel.STEP_MS)
        assertEquals(mapOf(first to 1_500L, second to -500L), offsets.saved.value)

        viewModel.show(first)
        assertEquals(1_500L, viewModel.offset.first { it > 0L })
        viewModel.reset()
        assertEquals(0L, offsets.saved.value[first])
    }

    @Test
    fun `it stops at half a minute and does nothing without a song`() = runTest {
        viewModel.shift(LyricsOffsetViewModel.STEP_MS)
        assertEquals(emptyMap<TrackId, Long>(), offsets.saved.value)

        viewModel.show(first)
        viewModel.shift(90_000)
        assertEquals(LyricsOffsetViewModel.MAX_MS, offsets.saved.value[first])
    }
}
