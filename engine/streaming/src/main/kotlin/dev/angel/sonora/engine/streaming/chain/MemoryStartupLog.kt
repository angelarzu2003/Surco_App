package dev.angel.sonora.engine.streaming.chain

import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.StartupEntry
import dev.angel.sonora.core.domain.streaming.StartupLog
import dev.angel.sonora.core.domain.streaming.StartupResolution
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [StartupLog] en memoria: las últimas [MAX_ENTRIES] canciones que sonaron. La resolución espera (por canción) a que la
 * canción suene para unirse a su tiempo; si nunca suena (se saltó) esa espera se olvida sola al llenarse [MAX_PENDING].
 */
@Singleton
class MemoryStartupLog @Inject constructor() : StartupLog {

    private val lock = Any()

    private val pending = object : LinkedHashMap<String, StartupResolution>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, StartupResolution>?): Boolean = size > MAX_PENDING
    }
    private val audio = object : LinkedHashMap<String, Boolean>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean = size > MAX_PENDING
    }
    private val entries = ArrayDeque<StartupEntry>()

    override fun resolved(source: TrackSource, sourceId: String, resolution: StartupResolution) {
        synchronized(lock) { pending[key(source, sourceId)] = resolution }
    }

    override fun audioCached(source: TrackSource, sourceId: String, cached: Boolean) {
        synchronized(lock) { audio[key(source, sourceId)] = cached }
    }

    override fun playing(source: TrackSource, sourceId: String, soundMs: Long) {
        synchronized(lock) {
            val key = key(source, sourceId)
            val cached = audio.remove(key) ?: false
            val resolution = pending.remove(key) ?: return
            entries.addFirst(
                StartupEntry(source.key, resolution.plan.key, resolution.ms, resolution.fromCache, resolution.cold, soundMs, cached),
            )
            while (entries.size > MAX_ENTRIES) entries.removeLast()
        }
    }

    override suspend fun recent(): List<StartupEntry> = synchronized(lock) { entries.toList() }

    private fun key(source: TrackSource, sourceId: String) = "${source.key}:$sourceId"

    companion object {
        const val MAX_ENTRIES = 20
        private const val MAX_PENDING = 40
    }
}
