package dev.angel.sonora.feature.tidal

/** Una canción del catálogo de TIDAL. */
data class TidalTrack(val id: String, val title: String, val artist: String, val durationMs: Long, val artworkUrl: String?)

/** Lo que de verdad está sonando, según TIDAL: nunca se anuncia una calidad que no llegó. */
data class TidalQuality(val codec: String?, val bitDepth: Int?, val sampleRate: Int?, val preview: Boolean) {
    val isLossless: Boolean get() = codec.orEmpty().startsWith("flac", ignoreCase = true)
}

data class TidalPlayback(
    val trackId: String? = null,
    val playing: Boolean = false,
    val loading: Boolean = false,
    val quality: TidalQuality? = null,
    val problem: TidalProblem? = null,
)

enum class TidalProblem { SUBSCRIPTION, REGION, NETWORK, OTHER_DEVICE, OTHER }
