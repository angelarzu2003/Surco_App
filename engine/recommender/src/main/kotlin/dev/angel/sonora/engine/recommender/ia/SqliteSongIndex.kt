package dev.angel.sonora.engine.recommender.ia

import android.database.sqlite.SQLiteDatabase
import dev.angel.sonora.core.domain.model.SongNames
import dev.angel.sonora.core.domain.model.Track
import java.io.File
import java.util.BitSet

/**
 * `canciones.db` de solo lectura (no es la base cifrada de la app). Una canción se busca, en orden: por su id de YouTube,
 * por artista + título exactos y por artista principal + título base (los títulos de YouTube traen "(Official Video)",
 * "- Remastered 2007"…). Con varias filas gana la de más escuchas. Lo encontrado se recuerda mientras esté abierta.
 */
internal class SqliteSongIndex(file: File) : SongIndex {
    private val db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
    private val rows = HashMap<String, Int?>()
    private val plays = HashMap<Int, Long?>()
    private val audios = HashMap<Int, IaAudio?>()

    /** La tabla `audio` solo viene en los modelos nuevos (10/12). */
    private val hasAudio: Boolean by lazy { hasTable("audio") }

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

    override fun plays(row: Int): Long? = plays.getOrPut(row) {
        db.rawQuery(PLAYS, arrayOf(row.toString())).use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }
    }

    override fun audio(row: Int): IaAudio? {
        if (!hasAudio) return null
        return audios.getOrPut(row) {
            db.rawQuery(AUDIO, arrayOf(row.toString())).use { c ->
                if (!c.moveToFirst() || c.isNull(c.getColumnIndexOrThrow("bpm"))) return@use null
                fun int(name: String) = c.getInt(c.getColumnIndexOrThrow(name))
                IaAudio(
                    bpm = c.getFloat(c.getColumnIndexOrThrow("bpm")),
                    key = int("tono"),
                    major = int("mayor") == 1,
                    danceable = int("bailable"),
                    happy = int("feliz"),
                    sad = int("triste"),
                    relaxed = int("relajada"),
                    aggressive = int("agresiva"),
                    party = int("fiesta"),
                    acoustic = int("acustica"),
                    electronic = int("electronica"),
                    voice = int("voz"),
                    bright = int("brillante"),
                )
            }
        }
    }

    /** La tabla `idioma` solo viene en los modelos nuevos (10/12, mejora 5.4). */
    override val hasLanguages: Boolean by lazy { hasTable("idioma") }
    private val languageRowsCache = HashMap<String, BitSet>()
    private val playableRowsCache = HashMap<String, BitSet>()
    private var languageCodes: List<String>? = null

    override fun artistTop(mainArtist: String, limit: Int): List<Int> {
        if (mainArtist.isBlank()) return emptyList()
        // El índice `i_base` empieza por clave_artista_principal: es rápida aunque sean 4 millones de filas.
        return db.rawQuery(ARTIST_TOP, arrayOf(mainArtist, limit.toString())).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getInt(0)) }
        }
    }

    override fun language(row: Int): String? {
        if (!hasLanguages) return null
        return db.rawQuery(LANGUAGE, arrayOf(row.toString())).use { if (it.moveToFirst()) it.getString(0) else null }
    }

    /** Se lee una vez por idioma (con el índice `i_idioma`) y se guarda mientras el modelo esté abierto. */
    override fun languageRows(code: String): BitSet? {
        if (!hasLanguages) return null
        return languageRowsCache.getOrPut(code) {
            db.rawQuery(LANGUAGE_ROWS, arrayOf(code)).use { cursor ->
                BitSet().apply { while (cursor.moveToNext()) set(cursor.getInt(0)) }
            }
        }
    }

    /**
     * En la ligera solo 1 de cada 5 canciones en japonés tiene video: si la estación las tomara de todas, casi todas se
     * caerían después (no suenan) y la mezcla quedaba con 2 o 3. Se lee una vez por idioma, como [languageRows].
     */
    override fun playableLanguageRows(code: String): BitSet? {
        if (!hasLanguages) return null
        return playableRowsCache.getOrPut(code) {
            db.rawQuery(PLAYABLE_LANGUAGE_ROWS, arrayOf(code)).use { cursor ->
                BitSet().apply { while (cursor.moveToNext()) set(cursor.getInt(0)) }
            }
        }
    }

    override fun languages(): List<String>? {
        if (!hasLanguages) return null
        languageCodes?.let { return it }
        return db.rawQuery(LANGUAGE_CODES, null).use { cursor ->
            buildList { while (cursor.moveToNext()) cursor.getString(0)?.takeIf { it.isNotBlank() }?.let(::add) }
        }.also { languageCodes = it }
    }

    private fun hasTable(name: String): Boolean =
        db.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf(name)).use { it.moveToFirst() }

    override fun aiMade(row: Int): Boolean =
        db.rawQuery("SELECT es_ia FROM cancion WHERE fila = ?", arrayOf(row.toString())).use { it.moveToFirst() && it.getInt(0) == 1 }

    private fun one(sql: String, vararg args: String): Int? {
        if (args.any { it.isBlank() }) return null
        return db.rawQuery(sql, args).use { if (it.moveToFirst()) it.getInt(0) else null }
    }

    override fun close() = db.close()

    private companion object {
        const val ARTIST_TOP = "SELECT fila FROM cancion WHERE clave_artista_principal = ? AND es_ia = 0 ORDER BY escuchas DESC LIMIT ?"
        const val LANGUAGE = "SELECT idioma FROM idioma WHERE fila = ?"
        const val LANGUAGE_ROWS = "SELECT fila FROM idioma WHERE idioma = ?"
        const val PLAYABLE_LANGUAGE_ROWS = "SELECT i.fila FROM idioma i JOIN cancion c ON c.fila = i.fila " +
            "WHERE i.idioma = ? AND c.youtube_id IS NOT NULL AND c.youtube_id <> ''"
        const val LANGUAGE_CODES = "SELECT DISTINCT idioma FROM idioma"
        const val PLAYS = "SELECT escuchas FROM cancion WHERE fila = ?"
        const val AUDIO = "SELECT bpm, tono, mayor, bailable, feliz, triste, relajada, agresiva, fiesta, acustica, electronica, voz, " +
            "brillante FROM audio WHERE fila = ?"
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
