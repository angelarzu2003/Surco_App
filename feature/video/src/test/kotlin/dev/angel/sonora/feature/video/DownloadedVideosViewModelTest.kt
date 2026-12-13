package dev.angel.sonora.feature.video

import dev.angel.sonora.core.domain.model.DownloadedVideo
import dev.angel.sonora.core.domain.repository.DownloadedVideos
import dev.angel.sonora.core.testing.MainDispatcherRule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DownloadedVideosViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    @Test
    fun `lists what was downloaded and drops what is deleted`() = runTest {
        val saved = MutableStateFlow(listOf("a", "b").map { DownloadedVideo("content://$it", it, 1_000, 10) })
        val viewModel = DownloadedVideosViewModel(
            object : DownloadedVideos {
                override fun observe() = saved

                override suspend fun delete(video: DownloadedVideo): Boolean {
                    saved.update { it - video }
                    return true
                }
            },
        )
        val shown = viewModel.videos.first { it != null }.orEmpty()
        assertEquals(listOf("a", "b"), shown.map { it.title })
        viewModel.delete(shown.first())
        assertEquals(listOf("b"), viewModel.videos.first { it?.size == 1 }.orEmpty().map { it.title })
    }
}
