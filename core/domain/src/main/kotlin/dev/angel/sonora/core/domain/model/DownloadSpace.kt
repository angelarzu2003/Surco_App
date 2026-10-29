package dev.angel.sonora.core.domain.model

/** Por qué no se puede bajar una canción más (plan: "límite de almacenamiento… aviso cuando queda poco espacio"). */
enum class DownloadSpaceProblem {
    /** Las descargas ya ocupan el límite elegido en Ajustes. */
    LIMIT_REACHED,

    /** El teléfono se quedaría por debajo del espacio libre de reserva. */
    LOW_SPACE,
}

/** Cuánto ocupan las descargas y cuánto queda en el teléfono. */
data class DownloadStorage(val usedBytes: Long, val limitBytes: Long?, val freeBytes: Long, val reserveBytes: Long) {
    /** Aviso en Descargas: queda menos del doble de la reserva. */
    val lowSpace: Boolean get() = freeBytes < reserveBytes * 2

    /**
     * Si cabe una canción de [incomingBytes] (o de tamaño desconocido): no pasar del límite ni dejar el teléfono con
     * menos de la reserva libre ("nunca llenar el teléfono").
     */
    fun problemFor(incomingBytes: Long?): DownloadSpaceProblem? {
        val incoming = incomingBytes ?: 0
        return when {
            limitBytes != null && usedBytes + incoming > limitBytes -> DownloadSpaceProblem.LIMIT_REACHED
            freeBytes - incoming < reserveBytes -> DownloadSpaceProblem.LOW_SPACE
            else -> null
        }
    }

    companion object {
        const val BYTES_PER_MB = 1024L * 1024L

        /** 0 en Ajustes = sin límite. */
        fun limitOf(limitMb: Int): Long? = limitMb.takeIf { it > 0 }?.let { it * BYTES_PER_MB }
    }
}
