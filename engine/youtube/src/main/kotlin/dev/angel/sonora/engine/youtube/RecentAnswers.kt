package dev.angel.sonora.engine.youtube

/**
 * Lo que contestó hace poco cada búsqueda. Volver atrás, "Reintentar" o abrir al artista repetían las mismas preguntas, y
 * YouTube Music deja de contestar a quien pregunta mucho. Un fallo no se recuerda, y una respuesta vacía tampoco: al abrir la app
 * a veces la primera llega así.
 */
internal class RecentAnswers<T>(private val nowMs: () -> Long = System::currentTimeMillis) {
    private val answers = object : LinkedHashMap<String, Pair<Long, List<T>>>(SIZE, LOAD_FACTOR, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, List<T>>>?) = size > SIZE
    }

    suspend fun getOrAsk(query: String, ask: suspend () -> List<T>): List<T> {
        val key = query.trim().lowercase()
        synchronized(answers) { answers[key] }?.let { (askedAt, answer) -> if (nowMs() - askedAt in 0 until TTL_MS) return answer }
        return ask().also { found -> if (found.isNotEmpty()) synchronized(answers) { answers[key] = nowMs() to found } }
    }

    private companion object {
        const val SIZE = 40
        const val TTL_MS = 10 * 60_000L
        const val LOAD_FACTOR = 0.75f
    }
}
