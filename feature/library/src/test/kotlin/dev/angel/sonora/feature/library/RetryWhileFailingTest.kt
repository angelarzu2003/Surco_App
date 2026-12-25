package dev.angel.sonora.feature.library

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RetryWhileFailingTest {

    @get:Rule
    val compose = createComposeRule()

    private var reads = 0

    /** Falla enseguida las primeras veces, como la base con el teléfono lleno. */
    private inner class FailsAtFirst : PagingSource<Int, String>() {
        override fun getRefreshKey(state: PagingState<Int, String>): Int? = null

        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, String> {
            reads++
            if (reads < GOOD_READ) return LoadResult.Error(IOException("sin espacio"))
            return LoadResult.Page(listOf("Marea alta"), prevKey = null, nextKey = null)
        }
    }

    @Test
    fun `a list that could not be read keeps trying until it can, and then stops`() {
        val pages = Pager(PagingConfig(pageSize = 20)) { FailsAtFirst() }.flow
        compose.setContent {
            val songs = pages.collectAsLazyPagingItems()
            RetryWhileFailing(songs)
            Text("canciones: ${songs.itemCount}")
        }

        letPass(seconds = 15)
        compose.onNodeWithText("canciones: 1").assertExists()
        assertEquals(GOOD_READ, reads)

        letPass(seconds = 15)
        assertEquals("ya leída, no se vuelve a pedir", GOOD_READ, reads)
    }

    /** De a uno: cada lectura avisa a la pantalla antes de contar los segundos hasta la siguiente. */
    private fun letPass(seconds: Int) = repeat(seconds) {
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    private companion object {
        const val GOOD_READ = 4
    }
}
