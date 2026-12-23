package dev.angel.sonora.engine.playback.streaming

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import java.io.IOException

/** Avisa en cuanto el servidor rechaza (4xx) la dirección de una canción, aunque siga sonando lo ya cargado. */
@OptIn(UnstableApi::class)
internal class RejectedAddressWatcher(private val onRejected: (MediaItem) -> Unit) : AnalyticsListener {
    override fun onLoadError(
        eventTime: AnalyticsListener.EventTime,
        loadEventInfo: LoadEventInfo,
        mediaLoadData: MediaLoadData,
        error: IOException,
        wasCanceled: Boolean,
    ) {
        if (!RejectedAddressPolicy.isRejected(error)) return
        val timeline = eventTime.timeline
        if (eventTime.windowIndex !in 0 until timeline.windowCount) return
        onRejected(timeline.getWindow(eventTime.windowIndex, Timeline.Window()).mediaItem)
    }
}
