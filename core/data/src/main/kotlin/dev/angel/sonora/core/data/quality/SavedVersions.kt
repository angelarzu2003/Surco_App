package dev.angel.sonora.core.data.quality

import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.QualityOption
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Las versiones encontradas como se guardan: de quién son, cuáles y en qué formato. Sin la dirección del audio, que caduca
 * en unas horas; al bajarla se pide otra.
 */
internal object SavedVersions {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    /** null si no hay ninguna. */
    fun encode(options: List<QualityOption>): String? =
        options.mapNotNull(::saved).takeIf { it.isNotEmpty() }?.let { json.encodeToString(it) }

    /** Vacía si no hay o si no se entiende. */
    fun decode(text: String?): List<QualityOption> =
        text?.let { runCatching { json.decodeFromString<List<Saved>>(it) }.getOrNull() }.orEmpty().mapNotNull(::option)

    private fun saved(option: QualityOption): Saved? = option.remote?.let { remote ->
        val format = option.candidate
        Saved(
            source = remote.source.key,
            id = remote.sourceId,
            title = remote.title,
            artist = remote.artist,
            album = remote.album,
            ms = remote.durationMs,
            artwork = remote.artworkUrl,
            genre = remote.genre,
            provider = format.provider.key,
            mime = format.mimeType,
            kbps = format.bitrateKbps,
            hz = format.sampleRateHz,
            bits = format.bitDepth,
            bytes = option.sizeBytes,
            estimated = option.sizeEstimated,
        )
    }

    private fun option(saved: Saved): QualityOption? {
        val source = TrackSource.entries.firstOrNull { it.key == saved.source && it.isRemote } ?: return null
        val provider = ProviderId.fromKey(saved.provider) ?: return null
        val remote = RemoteTrack(source, saved.id, saved.title, saved.artist, saved.album, saved.ms, saved.artwork, saved.genre)
        val format = StreamCandidate(provider, url = "", saved.mime, saved.kbps, saved.hz, saved.bits, saved.bytes)
        return QualityOption(remote, saved.title, saved.artist, format, saved.bytes, saved.estimated)
    }

    @Serializable
    private data class Saved(
        val source: String,
        val id: String,
        val title: String,
        val artist: String,
        val album: String = "",
        val ms: Long,
        val artwork: String? = null,
        val genre: String? = null,
        val provider: String,
        val mime: String? = null,
        val kbps: Int? = null,
        val hz: Int? = null,
        val bits: Int? = null,
        val bytes: Long? = null,
        val estimated: Boolean = false,
    )
}
