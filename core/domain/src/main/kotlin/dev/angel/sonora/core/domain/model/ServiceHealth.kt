package dev.angel.sonora.core.domain.model

/**
 * "Estado del servicio" en Ajustes: por cada catálogo encendido (YouTube, Audius…) solo "En línea" o "Con problemas".
 * Los planes (NewPipe, Invidious, InnerTube…) no se muestran: el catálogo está bien mientras alguno de sus planes
 * funcione, como lo vive quien escucha.
 */
object ServiceHealth {
    /** Fallos seguidos sin ningún acierto en 24 h para decir "Con problemas" aunque el circuito siga cerrado. */
    const val FAILURES_FOR_PROBLEM = 3

    data class Service(val source: TrackSource, val ok: Boolean)

    fun services(statuses: List<ProviderStatus>): List<Service> = statuses
        .filter { it.enabled }
        .mapNotNull { status -> status.provider.source?.let { it to status } }
        .groupBy({ it.first }, { it.second })
        .map { (source, plans) -> Service(source, ok = plans.any(::works)) }
        .sortedBy { it.source.ordinal }

    /** Un plan funciona si no está apagado por fallos y, en las últimas 24 h, no falló varias veces sin acertar ninguna. */
    private fun works(status: ProviderStatus): Boolean = status.circuit != CircuitState.OPEN &&
        !(status.successes24h == 0 && status.failures24h >= FAILURES_FOR_PROBLEM)
}
