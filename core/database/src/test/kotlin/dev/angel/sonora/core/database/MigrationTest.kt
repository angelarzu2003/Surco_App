package dev.angel.sonora.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Actualizar la app no debe perder la biblioteca, las listas ni el historial. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        SonoraDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    /** La ruta completa: con solo el nombre, Room no reconoce la base que crea el ayudante en Robolectric. */
    private val path: String
        get() = InstrumentationRegistry.getInstrumentation().targetContext.getDatabasePath(DB).absolutePath

    @Test
    fun `v1 to latest keeps every row and adds the streaming, lyrics and recommender tables`() {
        helper.createDatabase(path, 1).use { db ->
            db.execSQL(
                """
                INSERT INTO tracks (id, source, sourceId, uri, title, artist, album, albumId, durationMs, trackNumber, year,
                    genre, folder, mimeType, bitrateKbps, sampleRateHz, bitDepth, sizeBytes, artworkUri, dateAdded)
                VALUES (1, 'local', '42', 'content://media/external/audio/media/42', 'Luz de neón', 'Faros', 'Faros', 7,
                    200000, 1, 2024, 'Rock', 'Music/', 'audio/flac', 900, 96000, 24, 1000, NULL, 0)
                """.trimIndent(),
            )
            db.execSQL(
                "INSERT INTO playlists (id, name, description, coverUri, createdAt, updatedAt) VALUES (1, 'Favoritas', '', NULL, 0, 0)",
            )
            db.execSQL("INSERT INTO playlist_tracks (entryId, playlistId, trackId, position, addedAt) VALUES (1, 1, 1, 1.0, 0)")
            db.execSQL("INSERT INTO feedback (trackId, type, at) VALUES (1, 'LIKE', 0)")
        }

        helper.runMigrationsAndValidate(path, LATEST, true).use { db ->
            fun count(table: String) = db.query("SELECT COUNT(*) FROM $table").use {
                it.moveToFirst()
                it.getInt(0)
            }
            assertEquals(1, count("tracks"))
            assertEquals(1, count("playlist_tracks"))
            assertEquals(1, count("feedback"))
            assertEquals(0, count("downloads"))
            assertEquals(0, count("provider_events"))
            assertEquals(0, count("lyrics"))
            for (table in listOf(
                "track_features",
                "analysis_failures",
                "taste_clusters",
                "taste_seeds",
                "bandit_arms",
                "served_recommendations",
            )) {
                assertEquals(0, count(table))
            }
            // El índice de búsqueda sigue funcionando sin acentos.
            db.query("SELECT rowid FROM tracks_fts WHERE tracks_fts MATCH 'neon'").use { assertEquals(1, it.count) }
        }
    }

    @Test
    fun `v10 to latest keeps the library untouched`() {
        helper.createDatabase(path, 10).use { db -> insertLibrary(db) }

        helper.runMigrationsAndValidate(path, SonoraDatabase.VERSION, true, *sonoraMigrations(context)).use { db ->
            assertEquals(1, db.count("tracks"))
            assertEquals(1, db.count("playlist_tracks"))
            assertEquals(1, db.count("feedback"))
        }
    }

    /**
     * La 1.9.1 de otra rama dejó la base en la versión 11 con otro esquema y la app se cerraba al abrir. Aquí la 11
     * trae una columna que esta línea no tiene, le falta una que sí tiene y una tabla propia: la base se acomoda,
     * conserva canciones, listas, "Me gusta" y la búsqueda, y la tabla de la otra rama sigue ahí.
     */
    @Test
    fun `a version 11 from another branch opens keeping what both have in common`() {
        helper.createDatabase(path, 10).use { db ->
            insertLibrary(db)
            db.execSQL("ALTER TABLE tracks ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE playlists DROP COLUMN sourceUrl")
            db.execSQL("CREATE TABLE quick_access_pins (id TEXT NOT NULL PRIMARY KEY, position INTEGER NOT NULL)")
            db.execSQL("INSERT INTO quick_access_pins VALUES ('UC123', 0)")
            db.execSQL("UPDATE room_master_table SET identity_hash = 'otra-rama'")
            db.execSQL("PRAGMA user_version = 11")
        }

        // Sin revisar tablas sobrantes: la de la otra rama se conserva a propósito.
        helper.runMigrationsAndValidate(path, SonoraDatabase.VERSION, false, *sonoraMigrations(context)).use { db ->
            assertEquals(1, db.count("tracks"))
            assertEquals(1, db.count("playlist_tracks"))
            assertEquals(1, db.count("feedback"))
            assertEquals(1, db.count("quick_access_pins"))
            db.query("SELECT name, sourceUrl FROM playlists").use {
                it.moveToFirst()
                assertEquals("Favoritas", it.getString(0))
                assertTrue(it.isNull(1))
            }
            db.query("SELECT rowid FROM tracks_fts WHERE tracks_fts MATCH 'neon'").use { assertEquals(1, it.count) }
        }
    }

    @Test
    fun `v13 to latest keeps every row and the history gets its combined index`() {
        helper.createDatabase(path, 13).use { db ->
            insertLibrary(db)
            db.execSQL(
                "INSERT INTO play_events (id, trackId, startedAt, listenedMs, fraction, endReason, origin, output) " +
                    "VALUES (1, 1, 1000, 180000, 0.9, 'ended', 'list', 'speaker'), (2, 1, 2000, 5000, 0.1, 'skipped', 'list', 'speaker')",
            )
            db.execSQL("INSERT INTO quick_access_pins (`key`, pinnedAt) VALUES ('playlist:1', 0)")
        }

        helper.runMigrationsAndValidate(path, SonoraDatabase.VERSION, true, *sonoraMigrations(context)).use { db ->
            assertEquals(1, db.count("tracks"))
            assertEquals(1, db.count("playlist_tracks"))
            assertEquals(1, db.count("feedback"))
            assertEquals(2, db.count("play_events"))
            assertEquals(1, db.count("quick_access_pins"))
            assertEquals("la de \"Mejorar calidad\" empieza vacía", 0, db.count("quality_checks"))
            val indices = db.query("PRAGMA index_list(play_events)").use { c ->
                buildList { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
            }
            assertTrue(indices.toString(), "index_play_events_trackId_startedAt" in indices)
        }
    }

    @Test
    fun `v16 to latest does not delete on its own what was replaced when the app still kept it`() {
        helper.createDatabase(path, 16).use { db ->
            insertLibrary(db)
            db.execSQL(
                "INSERT INTO quality_checks (trackId, level, checkedAt, versions, silent, newTrackId, moved) " +
                    "VALUES (1, 'LOW', 0, NULL, 0, 2, 1)",
            )
        }

        helper.runMigrationsAndValidate(path, SonoraDatabase.VERSION, true, *sonoraMigrations(context)).use { db ->
            db.query("SELECT moved, autoDelete FROM quality_checks").use {
                it.moveToFirst()
                assertEquals(listOf(1, 0), listOf(it.getInt(0), it.getInt(1)))
            }
        }
    }

    @Test
    fun `v17 to latest adds the recommendations of the videos, empty`() {
        helper.createDatabase(path, 17).use { db -> insertLibrary(db) }

        helper.runMigrationsAndValidate(path, SonoraDatabase.VERSION, true, *sonoraMigrations(context)).use { db ->
            assertEquals(1, db.count("tracks"))
            assertEquals(0, db.count("video_topics"))
            assertEquals(0, db.count("video_topic_videos"))
        }
    }

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun insertLibrary(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            INSERT INTO tracks (id, source, sourceId, uri, title, artist, album, albumId, durationMs, trackNumber, year,
                genre, folder, mimeType, bitrateKbps, sampleRateHz, bitDepth, sizeBytes, artworkUri, dateAdded)
            VALUES (1, 'local', '42', 'content://media/external/audio/media/42', 'Luz de neón', 'Faros', 'Faros', 7,
                200000, 1, 2024, 'Rock', 'Music/', 'audio/flac', 900, 96000, 24, 1000, NULL, 0)
            """.trimIndent(),
        )
        db.execSQL(
            "INSERT INTO playlists (id, name, description, coverUri, createdAt, updatedAt) VALUES (1, 'Favoritas', '', NULL, 0, 0)",
        )
        db.execSQL("INSERT INTO playlist_tracks (entryId, playlistId, trackId, position, addedAt) VALUES (1, 1, 1, 1.0, 0)")
        db.execSQL("INSERT INTO feedback (trackId, type, at) VALUES (1, 'LIKE', 0)")
    }

    private fun SupportSQLiteDatabase.count(table: String) = query("SELECT COUNT(*) FROM $table").use {
        it.moveToFirst()
        it.getInt(0)
    }

    private companion object {
        const val DB = "migration-test.db"
        const val LATEST = 5
    }
}
