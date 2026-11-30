package dev.angel.sonora.engine.recommender.ia

import android.database.sqlite.SQLiteDatabase
import dev.angel.sonora.core.domain.model.SongNames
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

    /**
     * Si la base trae un índice por título (un modelo futuro), lo que no tiene artista se busca también solo por su
     * título; sin índice sería recorrer millones de filas por canción.
     */
    private val titleIndexed: Boolean by lazy {
        db.rawQuery(TITLE_INDEX, null).use { it.moveToFirst() }
    }

    override fun row(track: Track): Int? {
        val key = track.id.value.toString() + "|" + track.uri
        if (key in rows) return rows[key]
        // Por YouTube (el del enlace o el escrito en el nombre del archivo); si no, por nombre: el original y luego limpio.
        val found = (listOfNotNull(track.youtubeId()) + SongNames.youtubeIds(track.title)).firstNotNullOfOrNull { one(BY_YOUTUBE, it) }
            ?: SongNames.variants(track.artist, track.title).firstNotNullOfOrNull { (artist, title) ->
                one(BY_NAME, IaKeys.clave(artist), IaKeys.clave(title)) ?: one(BY_BASE, IaKeys.mainArtist(artist), IaKeys.baseTitle(title))
            }
            ?: SongNames.titleOnly(track.artist, track.title)?.takeIf { titleIndexed }?.let { one(BY_TITLE, IaKeys.clave(it)) }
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
        const val BY_TITLE = "SELECT fila FROM cancion WHERE clave_titulo = ? ORDER BY escuchas DESC LIMIT 1"
        const val TITLE_INDEX = "SELECT 1 FROM sqlite_master WHERE type = 'index' AND tbl_name = 'cancion' AND sql LIKE '%(clave_titulo)%'"
        const val BY_BASE =
            "SELECT fila FROM cancion WHERE clave_artista_principal = ? AND clave_titulo_base = ? ORDER BY escuchas DESC LIMIT 1"
    }
}
