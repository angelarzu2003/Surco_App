package dev.angel.sonora.core.domain.model

/** Huella Chromaprint en el formato de la API de AcoustID y la duración de la canción en segundos. */
data class AcousticFingerprint(val fingerprint: String, val durationS: Int)

/** Lo que AcoustID/MusicBrainz dicen que es la canción; [score] de 0 a 1. */
data class TagSuggestion(val title: String, val artist: String, val album: String?, val score: Float)

/** AcoustID rechazó la clave de aplicación (código 4 de su API). */
class InvalidTagKeyException(message: String) : java.io.IOException(message)

/** Ni el motor ni el decodificador de Android pudieron leer el audio del archivo. */
class UnsupportedFormatException : java.io.IOException("formato de audio no compatible")

/** Resultado de "Corregir etiquetas". */
sealed interface TagIdentification {
    /** Falta la clave de AcoustID en Ajustes (o el dispositivo no es de confianza). */
    data object NeedsKey : TagIdentification

    /** AcoustID rechazó la clave escrita en Ajustes. */
    data object InvalidKey : TagIdentification

    data object NotFound : TagIdentification

    /** El audio del archivo no se pudo leer para sacar la huella. */
    data object UnsupportedFormat : TagIdentification

    data class Failed(val reason: String) : TagIdentification

    data class Found(val suggestions: List<TagSuggestion>) : TagIdentification
}
