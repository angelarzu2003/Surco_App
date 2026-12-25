package dev.angel.sonora.feature.player

import dev.angel.sonora.core.domain.model.Lyrics
import dev.angel.sonora.core.domain.model.TranslationResult
import dev.angel.sonora.core.domain.repository.LyricsRomanizer
import dev.angel.sonora.core.testing.MainDispatcherRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LyricsRomanizationViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val asked = mutableListOf<List<String>>()

    /** Se crea dentro de la prueba: antes todavía no hay hilo principal. */
    private val viewModel by lazy {
        LyricsRomanizationViewModel(
            object : LyricsRomanizer {
                override suspend fun romanize(lines: List<String>): TranslationResult {
                    asked += lines
                    return TranslationResult.Done("ja", lines.map { "r:$it" })
                }
            },
        )
    }

    @Test
    fun `asks for nothing until it is turned on`() = runTest {
        viewModel.show(Lyrics(emptyList(), plain = "夜に"))
        assertEquals(true, viewModel.available.first { it })
        assertEquals(emptyList<List<String>>(), asked)
        viewModel.toggle()
        assertEquals(TranslationUi.Ready(listOf("r:夜に")), viewModel.state.first { it is TranslationUi.Ready })
        viewModel.toggle()
        assertEquals(TranslationUi.Off, viewModel.state.first { it is TranslationUi.Off })
    }
}
