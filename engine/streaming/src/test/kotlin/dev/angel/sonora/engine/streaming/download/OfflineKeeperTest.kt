package dev.angel.sonora.engine.streaming.download

import dev.angel.sonora.core.domain.model.Download
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineKeeperTest {

    @Test
    fun `failed downloads wait for the daily check`() {
        val tracks = listOf(track(1), track(2), track(3), track(4, downloaded = true), track(5, source = TrackSource.LOCAL))
        val known = listOf(download(1, DownloadState.FAILED), download(2, DownloadState.QUEUED))

        // Al momento: ni la fallida (evita un ciclo de reintentos) ni la que ya está en cola.
        assertEquals(listOf(3L), OfflineKeeper.missingFrom(tracks, known, retryFailed = false).map { it.id.value })
        // En el repaso diario la fallida vuelve a intentarse; las del teléfono y las ya bajadas nunca.
        assertEquals(listOf(1L, 3L), OfflineKeeper.missingFrom(tracks, known, retryFailed = true).map { it.id.value })
    }

    @Test
    fun `nothing to keep means no daily check`() {
        assertNull(OfflineRefreshPlan.of(StreamingSettings()))
        val plan = OfflineRefreshPlan.of(StreamingSettings(keepLiked = true, keepWhileCharging = true))
        assertEquals(OfflineRefreshPlan(wifiOnly = true, whileCharging = true), plan)
    }

    @Test
    fun `a deleted download does not come back on its own`() {
        val keeping = StreamingSettings(keepTopPlayed = true).notKeeping(setOf(1, 2))

        assertEquals(setOf(1L, 2L), keeping.keepExcept)
        // La vuelve a descargar a mano: se mantiene como las demás.
        assertEquals(setOf(2L), keeping.keepingAgain(setOf(1)).keepExcept)
        // Sin nada que mantener no hay nada que recordar.
        assertEquals(emptySet<Long>(), StreamingSettings().notKeeping(setOf(1)).keepExcept)
    }

    private fun download(id: Long, state: DownloadState) =
        Download(track(id), state, downloadedBytes = 0, totalBytes = null, provider = null, createdAtMs = 0)

    private fun track(id: Long, downloaded: Boolean = false, source: TrackSource = TrackSource.YOUTUBE) = Track(
        id = TrackId(id), source = source, uri = "x://$id", title = "t$id", artist = "a", album = "", albumId = null,
        durationMs = 1, trackNumber = null, year = null, genre = null, folder = null, mimeType = null, bitrateKbps = null,
        sampleRateHz = null, bitDepth = null, sizeBytes = null, artworkUri = null, dateAddedEpochSec = 0, liked = false,
        downloaded = downloaded,
    )
}
