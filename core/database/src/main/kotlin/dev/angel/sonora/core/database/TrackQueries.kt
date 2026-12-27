package dev.angel.sonora.core.database

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery

/**
 * Arma la consulta de canciones filtradas. Los valores del usuario siempre van como parámetros (?);
 * solo se concatenan fragmentos fijos de este archivo.
 */
object TrackQueries {

    /** Para "más escuchadas" solo cuentan escuchas de al menos la mitad de la canción (los saltos no). */
    const val MOST_PLAYED_MIN_FRACTION = 0.5f

    /**
     * La biblioteca son los archivos del teléfono y las descargas; lo escuchado en línea queda fuera
     * (aparece en historial, "Me gusta" y listas), igual que lo de una tarjeta SD que ahora no está puesta. Requiere el
     * alias `t` para la tabla de canciones.
     */
    const val IN_LIBRARY = "((t.source = 'local' AND t.away = 0) OR t.id IN (SELECT trackId FROM downloads WHERE state = 'DONE'))"

    /**
     * Así empieza la portada de un álbum según Android, todavía sin revisar. No es de fiar: si el archivo no trae imagen, Android
     * pone cualquier .jpg de su carpeta, también una foto personal (ver PhoneCoverCheck en :core:data).
     */
    const val UNCHECKED_COVERS = "content://media/external/audio/albumart/"

    /** Canción que se escuchó al menos una vez (también en línea). Requiere el alias `t`. */
    const val HEARD = "EXISTS(SELECT 1 FROM play_events e WHERE e.trackId = t.id)"

    /** El archivo descargado de la canción, como `d`; sin descargar no hay ninguno. Requiere el alias `t`. */
    const val JOIN_FILE = "LEFT JOIN downloads d ON d.trackId = t.id AND d.state = 'DONE'"

    /**
     * Las columnas de una canción: si te gusta (alias `f`, la tabla feedback), si está descargada (se puede escuchar sin red)
     * y cómo es ese archivo, porque su formato está en la descarga y no en la canción. Requiere [JOIN_FILE].
     */
    const val ROW = "t.*, COALESCE(f.type = 'LIKE', 0) AS liked, d.trackId IS NOT NULL AS downloaded, " +
        "d.mimeType AS file_mimeType, d.bitrateKbps AS file_bitrateKbps, d.sampleRateHz AS file_sampleRateHz, " +
        "d.bitDepth AS file_bitDepth, d.downloadedBytes AS file_sizeBytes"

    /** Sin pérdida y con más detalle que un CD, como QualityClassifier en el dominio; [table], la que dice el formato. */
    private fun isHiRes(table: String): String {
        val lossless = listOf("flac", "alac", "wav", "pcm").joinToString(" OR ") { "$table.mimeType LIKE '%$it%'" }
        return "(($lossless) AND ($table.bitDepth >= 24 OR $table.sampleRateHz > 48000))"
    }

    enum class Filter(internal val where: String) {
        ALL(IN_LIBRARY),
        LIKED("f.type = 'LIKE'"),
        HI_RES("$IN_LIBRARY AND (${isHiRes("t")} OR ${isHiRes("d")})"),
        ALBUM("t.albumId = ? AND $IN_LIBRARY"),

        // Del artista también lo que se escuchó en línea: "Acceso rápido" lo propone por lo escuchado (casi todo en
        // línea) y su página salía con 0 canciones.
        ARTIST("t.artist = ? AND ($IN_LIBRARY OR $HEARD)"),
        GENRE("t.genre = ? AND $IN_LIBRARY"),
        FOLDER("t.folder = ? AND $IN_LIBRARY"),
    }

    enum class Order(internal val orderBy: String) {
        TITLE("t.title COLLATE NOCASE"),
        RECENTLY_ADDED("t.dateAdded DESC, t.title COLLATE NOCASE"),
        MOST_PLAYED("plays DESC, t.title COLLATE NOCASE"),
        ALBUM_TRACK("COALESCE(t.trackNumber, 0), t.title COLLATE NOCASE"),

        /** "Me gusta": las recién marcadas arriba (más nuevas primero) y después el orden que eligió el usuario. */
        LIKED(LIKED_ORDER),
    }

    /** Orden de "Me gusta"; requiere el alias `f` para la tabla feedback. */
    const val LIKED_ORDER = "f.position IS NOT NULL, f.position, f.at DESC"

    fun tracks(filter: Filter, arg: Any?, order: Order): SupportSQLiteQuery {
        val sql = buildString {
            append("SELECT ").append(ROW)
            if (order == Order.MOST_PLAYED) {
                append(", (SELECT COUNT(*) FROM play_events e WHERE e.trackId = t.id AND e.fraction >= ")
                append(MOST_PLAYED_MIN_FRACTION)
                append(") AS plays")
            }
            append(" FROM tracks t LEFT JOIN feedback f ON f.trackId = t.id ").append(JOIN_FILE)
            append(" WHERE ").append(filter.where)
            append(" ORDER BY ").append(order.orderBy)
        }
        val args = if (filter.where.contains('?')) arrayOf(arg) else emptyArray()
        return SimpleSQLiteQuery(sql, args)
    }
}
