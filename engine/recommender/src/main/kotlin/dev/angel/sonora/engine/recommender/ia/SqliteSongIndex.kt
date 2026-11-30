package dev.angel.sonora.engine.recommender.ia

import android.database.sqlite.SQLiteDatabase
import dev.angel.sonora.core.domain.model.Track
import java.io.File

/**
 * `canciones.db` de solo lectura (no es la base cifrada de la app). Una canción se busca, en orden: por su id de YouTube,
 * por artista + título exactos y por artista principal + título base (los títulos de YouTube traen "(Official Video)",
 * "- Remastered 2007"…). Con varias filas gana la de más escuchas. Lo encontrado se recuerda mientras esté abierta.
 */
internal class SqliteSongIndex(file: File) : SongIndex {
    private val db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
    private val rows = HashMap<String, Int?>()

    override val aiArtists: Set<String> by lazy {
        db.rawQuery("SELECT clave_artista FROM artista_ia", null).use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
    }

    override fun row(track: Track): Int? {
        val key = track.id.value.toString() + "|" + track.uri
        if (key in rows) return rows[key]
        // Por YouTube; si no, por nombre: el original y luego limpio (número de pista, páginas web, "Artista - Canción").
        val found = track.youtubeId()?.let { one(BY_YOUTUBE, it) }
            ?: IaNames.variants(track.artist, track.title).firstNotNullOfOrNull { (artist, title) ->
                one(BY_NAME, IaKeys.clave(artist), IaKeys.clave(title)) ?: one(BY_BASE, IaKeys.mainArtist(artist), IaKeys.baseTitle(title))
            }
        rows[key] = found
        return found
    }

    override fun song(row: Int): IaSong? = db.rawQuery(BY_ROW, arrayOf(row.toString())).use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        IaSong(row, cursor.getString(0), cursor.getString(1), cursor.getString(2)?.takeIf { it.isNotBlank() }, cursor.getInt(SONG_AI) == 1)
    }

    override fun aiMade(row: Int): Boolean =
        db.rawQuery("SELECT es_ia FROM cancion WHERE fila = ?", arrayOf(row.toString())).use { it.moveToFirst() && it.getInt(0) == 1 }

    private fun one(sql: String, vararg args: String): Int? {
        if (args.any { it.isBlank() }) return null
        return db.rawQuery(sql, args).use { if (it.moveToFirst()) it.getInt(0) else null }
    }

    override fun close() = db.close()

    private companion object {
        const val BY_ROW = "SELECT artista, titulo, youtube_id, es_ia FROM cancion WHERE fila = ?"
        const val SONG_AI = 3
        const val BY_YOUTUBE = "SELECT fila FROM cancion WHERE youtube_id = ? ORDER BY escuchas DESC LIMIT 1"
        const val BY_NAME = "SELECT fila FROM cancion WHERE clave_artista = ? AND clave_titulo = ? ORDER BY escuchas DESC LIMIT 1"
        const val BY_BASE =
            "SELECT fila FROM cancion WHERE clave_artista_principal = ? AND clave_titulo_base = ? ORDER BY escuchas DESC LIMIT 1"
    }
}
