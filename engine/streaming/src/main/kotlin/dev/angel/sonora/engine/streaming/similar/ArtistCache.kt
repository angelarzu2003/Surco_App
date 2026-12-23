package dev.angel.sonora.engine.streaming.similar

/** Los parecidos de los últimos artistas preguntados, en memoria mientras la app vive. */
internal class ArtistCache {
    private val entries = object : LinkedHashMap<String, List<String>>(MAX_ENTRIES, LOAD_FACTOR, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?) = size > MAX_ENTRIES
    }

    operator fun get(key: String): List<String>? = synchronized(entries) { entries[key] }

    operator fun set(key: String, names: List<String>) = synchronized(entries) { entries[key] = names }

    private companion object {
        const val MAX_ENTRIES = 64
        const val LOAD_FACTOR = 0.75f
    }
}
